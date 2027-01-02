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

#ifndef LIBRETRODROID_AUDIO_H
#define LIBRETRODROID_AUDIO_H

#include <array>
#include <atomic>
#include <shared_mutex>
#include <unistd.h>
#include <vector>
#include <oboe/Oboe.h>
#include <oboe/FifoBuffer.h>

#include "resamplers/linearresampler.h"

namespace libretrodroid {

class Audio: public oboe::AudioStreamDataCallback, oboe::AudioStreamErrorCallback {
private:
    struct AudioLatencySettings {
        unsigned bufferSizeInVideoFrames;
        bool useLowLatencyStream;
    };

    const AudioLatencySettings DEFAULT_LATENCY_SETTINGS { 8, false };
    const AudioLatencySettings LOW_LATENCY_SETTINGS { 4, true };

public:
    Audio(int32_t sampleRate, double refreshRate, bool preferLowLatencyAudio);
    ~Audio() override = default;

    void start();
    void stop();

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream *oboeStream,
        void *audioData,
        int32_t numFrames
    ) override;

    void onErrorAfterClose(oboe::AudioStream *oldStream, oboe::Result result) override;

public:
    void write(const int16_t *data, size_t frames);
    void setPlaybackSpeed(const double newPlaybackSpeed);

    // Aow Monika: lõi đổi tần số âm thanh hoặc tốc độ khung giữa game, hoặc màn hình đổi tần số quét.
    void setInput(int32_t sampleRate, double refreshRate);
    // Aow Monika: lõi xin bộ đệm dài hơn (RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY).
    void setMinimumLatency(unsigned milliseconds);

    // Aow Monika: bộ đệm đầy bao nhiêu phần trăm; mức giữ bình thường là khoảng 50.
    unsigned getOccupancy() const;
    bool isPlaying() const;
    unsigned long long getMissingSamples() const { return missingSamples; }

private:
    static int32_t roundToEven(int32_t x);
    double computeDynamicBufferConversionFactor(double dt);
    int32_t computeAudioBufferSize();
    bool initializeStream();
    void prepareFifo();
    std::unique_ptr<Audio::AudioLatencySettings> findBestLatencySettings(bool preferLowLatencyAudio);
    double computeMaximumLatency() const;

private:
    const double kp = 0.006;
    const double ki = 0.00002;
    const double maxp = 0.003;
    const double maxi = 0.02;

    // Aow Monika: ba luồng cùng đụng bộ đệm: GLThread ghi, luồng loa đọc, và luồng báo lỗi của Android dựng lại loa khi rút
    // tai nghe. Ghi và đọc giữ khoá chung (không chặn nhau), chỉ lúc dựng lại mới giữ khoá riêng.
    mutable std::shared_mutex configLock;

    LinearResampler resampler;
    std::unique_ptr<oboe::FifoBuffer> fifoBuffer = nullptr;
    std::vector<int16_t> temporaryAudioBuffer;

    oboe::ManagedStream stream = nullptr;
    std::unique_ptr<oboe::LatencyTuner> latencyTuner = nullptr;

    std::atomic<bool> startRequested { false };
    unsigned minimumLatency = 0;
    std::atomic<unsigned long long> missingSamples { 0 }; // Aow Monika: mẫu âm thanh thiếu lúc loa cần (tiếng rè).
    int32_t inputSampleRate;
    double contentRefreshRate = 60.0;

    double baseConversionFactor = 1.0;

    double framesToSubmit = 0.0;
    double errorIntegral = 0.0;

    std::atomic<double> playbackSpeed { 1.0 };

    std::unique_ptr<AudioLatencySettings> audioLatencySettings;
};

} // namespace libretrodroid

#endif //LIBRETRODROID_AUDIO_H
