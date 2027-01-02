/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include "log.h"

#include "audio.h"
#include <algorithm>
#include <cmath>
#include <memory>

namespace libretrodroid {

Audio::Audio(int32_t sampleRate, double refreshRate, bool preferLowLatencyAudio) {
    LOGI("Audio initialization has been called with input sample rate %d", sampleRate);

    contentRefreshRate = refreshRate;
    inputSampleRate = sampleRate;
    audioLatencySettings = findBestLatencySettings(preferLowLatencyAudio);
    initializeStream();
}

// Aow Monika: dựng bộ đệm trước khi mở loa, để loa không mở được thì game vẫn chạy (không tiếng) thay vì ghi vào con trỏ rỗng.
// Cỡ không đổi thì giữ nguyên bộ đệm và tiếng đang có. Bộ đệm mới đổ sẵn nửa bình im lặng: đúng mức giữ bình thường, nên lúc đầu
// không rè và lõi không tưởng nhầm là máy đang hụt tiếng.
void Audio::prepareFifo() {
    uint32_t size = computeAudioBufferSize();
    if (fifoBuffer && fifoBuffer->getBufferCapacityInFrames() == size) return;

    fifoBuffer = std::make_unique<oboe::FifoBuffer>(2, size);
    std::vector<int16_t> silence(roundToEven(size / 2), 0);
    fifoBuffer->write(silence.data(), silence.size());
    errorIntegral = 0.0;
    framesToSubmit = 0.0;
}

bool Audio::initializeStream() {
    LOGI("Using low latency stream: %d", audioLatencySettings->useLowLatencyStream);

    prepareFifo();
    int32_t audioBufferSize = computeAudioBufferSize();

    oboe::AudioStreamBuilder builder;
    builder.setChannelCount(2);
    builder.setDirection(oboe::Direction::Output);
    builder.setFormat(oboe::AudioFormat::I16);
    builder.setDataCallback(this);
    builder.setErrorCallback(this);

    if (audioLatencySettings->useLowLatencyStream) {
        builder.setPerformanceMode(oboe::PerformanceMode::LowLatency);
    } else {
        builder.setFramesPerCallback(audioBufferSize / 10);
    }

    oboe::Result result = builder.openManagedStream(stream);
    if (result == oboe::Result::OK) {
        baseConversionFactor = (double) inputSampleRate / stream->getSampleRate();
        latencyTuner = std::make_unique<oboe::LatencyTuner>(*stream);
        return true;
    } else {
        LOGE("Failed to create stream. Error: %s", oboe::convertToText(result));
        stream = nullptr;
        latencyTuner = nullptr;
        return false;
    }
}

std::unique_ptr<Audio::AudioLatencySettings> Audio::findBestLatencySettings(bool preferLowLatencyAudio) {
    if (oboe::AudioStreamBuilder::isAAudioRecommended() && preferLowLatencyAudio) {
        return std::make_unique<AudioLatencySettings>(LOW_LATENCY_SETTINGS);
    } else {
        return std::make_unique<AudioLatencySettings>(DEFAULT_LATENCY_SETTINGS);
    }
}

int32_t Audio::computeAudioBufferSize() {
    double maxLatency = computeMaximumLatency();
    LOGI("Average audio latency set to: %f ms", maxLatency * 0.5);
    double sampleRateDivisor = 500.0 / maxLatency;
    return roundToEven(inputSampleRate / sampleRateDivisor);
}

double Audio::computeMaximumLatency() const {
    double maxLatency = (audioLatencySettings->bufferSizeInVideoFrames / contentRefreshRate) * 1000;
    return std::max({ maxLatency, 32.0, minimumLatency * 2.0 }); // Bộ đệm giữ trung bình một nửa.
}

void Audio::start() {
    std::unique_lock<std::shared_mutex> lock(configLock);
    startRequested = true;
    // Aow Monika: lần trước loa không mở được (máy đang đổi thiết bị phát, app khác giữ) thì thử lại khi người chơi quay vào game.
    if (stream == nullptr) initializeStream();
    if (stream != nullptr)
        stream->requestStart();
}

void Audio::stop() {
    std::unique_lock<std::shared_mutex> lock(configLock);
    startRequested = false;
    if (stream != nullptr)
        stream->requestStop();
}

void Audio::write(const int16_t *data, size_t frames) {
    std::shared_lock<std::shared_mutex> lock(configLock);
    fifoBuffer->write(data, frames * 2);
}

void Audio::setInput(int32_t sampleRate, double refreshRate) {
    std::unique_lock<std::shared_mutex> lock(configLock);
    if (sampleRate == inputSampleRate && refreshRate == contentRefreshRate) return;

    LOGI("Audio input changed to sample rate %d, refresh rate %f", sampleRate, refreshRate);
    inputSampleRate = sampleRate;
    contentRefreshRate = refreshRate;
    if (stream != nullptr) {
        baseConversionFactor = (double) inputSampleRate / stream->getSampleRate();
    }
    prepareFifo();
}

void Audio::setMinimumLatency(unsigned milliseconds) {
    std::unique_lock<std::shared_mutex> lock(configLock);
    minimumLatency = std::min(milliseconds, 512u); // Trần của libretro.h.
    prepareFifo();
}

bool Audio::isPlaying() const {
    std::shared_lock<std::shared_mutex> lock(configLock);
    return startRequested && stream != nullptr;
}

unsigned Audio::getOccupancy() const {
    std::shared_lock<std::shared_mutex> lock(configLock);
    return fifoBuffer->getFullFramesAvailable() * 100 / std::max(fifoBuffer->getBufferCapacityInFrames(), 1u);
}

void Audio::setPlaybackSpeed(const double newPlaybackSpeed) {
    playbackSpeed = newPlaybackSpeed;
}

oboe::DataCallbackResult Audio::onAudioReady(oboe::AudioStream *oboeStream, void *audioData, int32_t numFrames) {
    auto outputArray = reinterpret_cast<int16_t *>(audioData);

    // Aow Monika: luồng loa không được chờ. Đang dựng lại bộ đệm thì phát im lặng một nhịp.
    std::shared_lock<std::shared_mutex> lock(configLock, std::try_to_lock);
    if (!lock.owns_lock()) {
        std::fill_n(outputArray, numFrames * 2, 0);
        return oboe::DataCallbackResult::Continue;
    }

    double dynamicBufferFactor = computeDynamicBufferConversionFactor(0.001 * numFrames);
    double finalConversionFactor = baseConversionFactor * dynamicBufferFactor * playbackSpeed;

    // When using low-latency stream, numFrames is very low (~100) and the dynamic buffer scaling doesn't work with rounding.
    // By keeping track of the "fractional" frames we can keep the error smaller.
    framesToSubmit += numFrames * finalConversionFactor;
    int32_t currentFramesToSubmit = std::round(framesToSubmit);
    framesToSubmit -= currentFramesToSubmit;

    if (currentFramesToSubmit <= 0) {
        std::fill_n(outputArray, numFrames * 2, 0);
        return oboe::DataCallbackResult::Continue;
    }

    // Aow Monika: tua nhanh, tần số lõi cao hay loa bluetooth xin cụm lớn đều có thể cần nhiều hơn cỡ bộ đệm.
    size_t samplesToSubmit = (size_t) currentFramesToSubmit * 2;
    if (temporaryAudioBuffer.size() < samplesToSubmit) temporaryAudioBuffer.resize(samplesToSubmit);

    int32_t samplesRead = fifoBuffer->readNow(temporaryAudioBuffer.data(), currentFramesToSubmit * 2);
    if (samplesRead < currentFramesToSubmit * 2) missingSamples += currentFramesToSubmit * 2 - samplesRead;

    resampler.resample(temporaryAudioBuffer.data(), currentFramesToSubmit, outputArray, numFrames);

    if (latencyTuner) latencyTuner->tune();

    return oboe::DataCallbackResult::Continue;
}

// To prevent audio buffer overruns or underruns we set up a PI controller. The idea is to run the
// audio slower when the buffer is empty and faster when it's full.
double Audio::computeDynamicBufferConversionFactor(double dt) {
    double framesCapacityInBuffer = fifoBuffer->getBufferCapacityInFrames();
    double framesAvailableInBuffer = fifoBuffer->getFullFramesAvailable();

    // Error is represented by normalized distance to half buffer utilization. Range [-1.0, 1.0]
    double errorMeasure = (framesCapacityInBuffer - 2.0f * framesAvailableInBuffer) / framesCapacityInBuffer;

    errorIntegral += errorMeasure * dt;

    // Wikipedia states that human ear resolution is around 3.6 Hz within the octave of 1000–2000 Hz.
    // This changes continuously, so we should try to keep it a very low value.
    double proportionalAdjustment = std::clamp(kp * errorMeasure, -maxp, maxp);

    // Ki is a lot lower, so it's safe if it exceeds the ear threshold. Hopefully convergence will
    // be slow enough to be not perceptible. We need to battle test this value.
    double integralAdjustment = std::clamp(ki * errorIntegral, -maxi, maxi);

    double finalAdjustment = proportionalAdjustment + integralAdjustment;

    LOGD("Audio speed adjustments (p: %f) (i: %f)", proportionalAdjustment, integralAdjustment);

    return 1.0 - (finalAdjustment);
}

int32_t Audio::roundToEven(int32_t x) {
    return (x / 2) * 2;
}

void Audio::onErrorAfterClose(oboe::AudioStream* oldStream, oboe::Result result) {
    AudioStreamErrorCallback::onErrorAfterClose(oldStream, result);
    LOGI("Stream error in oboe::onErrorAfterClose %s", oboe::convertToText(result));

    if (result != oboe::Result::ErrorDisconnected)
        return;

    std::unique_lock<std::shared_mutex> lock(configLock);
    if (initializeStream() && startRequested) {
        stream->requestStart();
    }
}

} //namespace libretrodroid
