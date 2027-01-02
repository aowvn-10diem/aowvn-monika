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

#include <jni.h>

#include <EGL/egl.h>

#include <string>
#include <utility>
#include <vector>
#include <memory>
#include <unordered_set>

#include "libretrodroid.h"
#include "utils/libretrodroidexception.h"
#include "log.h"
#include "core.h"
#include "audio.h"
#include "video.h"
#include "renderers/renderer.h"
#include <android/input.h>

#include "fpssync.h"
#include "input.h"
#include "rumble.h"
#include "shadermanager.h"
#include "utils/javautils.h"
#include "environment.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es2/imagerendereres2.h"
#include "renderers/es3/imagerendereres3.h"
#include "utils/utils.h"
#include "romshare.h"
#include "utils/rect.h"
#include "errorcodes.h"
#include "vfs/vfs.h"
#include "diag.h"

namespace libretrodroid {

uintptr_t LibretroDroid::callback_get_current_framebuffer() {
    return LibretroDroid::getInstance().handleGetCurrentFrameBuffer();
}

void LibretroDroid::callback_hw_video_refresh(
    const void *data,
    unsigned width,
    unsigned height,
    size_t pitch
) {
    LOGD("hw video refresh callback called %i %i", width, height);
    LibretroDroid::getInstance().handleVideoRefresh(data, width, height, pitch);
}

void LibretroDroid::callback_audio_sample(int16_t left, int16_t right) {
    LibretroDroid::getInstance().handleAudioSample(left, right);
}

size_t LibretroDroid::callback_set_audio_sample_batch(const int16_t *data, size_t frames) {
    return LibretroDroid::getInstance().handleAudioCallback(data, frames);
}

void LibretroDroid::callback_retro_set_input_poll() {
    // Do nothing in here...
}

int16_t LibretroDroid::callback_set_input_state(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    return LibretroDroid::getInstance().handleSetInputState(port, device, index, id);
}

void LibretroDroid::updateAudioSampleRateMultiplier() {
    if (audio) {
        audio->setPlaybackSpeed(frameSpeed);
    }
}

// TODO... Do we really need this?
void LibretroDroid::resetGlobalVariables() {
    core = nullptr;
    audio = nullptr;
    video = nullptr;
    fpsSync = nullptr;
    input = nullptr;
    rumble = nullptr;
}

int LibretroDroid::availableDisks() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_num_images()
           : 0;
}

int LibretroDroid::currentDisk() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_image_index()
           : 0;
}

void LibretroDroid::changeDisk(unsigned int index) {
    if (Environment::getInstance().getRetroDiskControlCallback() == nullptr) {
        LOGE("Cannot swap disk. This platform does not support it.");
        return;
    }

    if (index < 0 || index >= Environment::getInstance().getRetroDiskControlCallback()->get_num_images()) {
        LOGE("Requested image index is not valid.");
        return;
    }

    if (Environment::getInstance().getRetroDiskControlCallback()->get_image_index() != index) {
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(true);
        Environment::getInstance().getRetroDiskControlCallback()->set_image_index((unsigned) index);
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(false);
    }
}

void LibretroDroid::updateVariable(const Variable& variable) {
    // V202 PR3: biến lõi đọc/ghi từ UI thread phải cùng khoá với vòng retro_run của GLThread.
    std::lock_guard<std::mutex> lock(coreLock);
    Environment::getInstance().updateVariable(variable.key, variable.value);
}

std::vector<Variable> LibretroDroid::getVariables() {
    std::lock_guard<std::mutex> lock(coreLock);
    return Environment::getInstance().getVariables();
}

std::vector<std::vector<struct Controller>> LibretroDroid::getControllers() {
    return Environment::getInstance().getControllers();
}

void LibretroDroid::setControllerType(unsigned int port, unsigned int type) {
    std::lock_guard<std::mutex> lock(coreLock);

    if (!core) {
        LOGE("Cannot set controller type without a core");
        return;
    }

    core->retro_set_controller_port_device(port, type);
}

bool LibretroDroid::unserializeState(int8_t *data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: UI còn nạp slot khi lõi đã destroy()/create() lỗi (core rỗng) hoặc file slot 0 byte — không gọi vào lõi.
    if (!core || data == nullptr || size == 0) {
        LOGE("Cannot unserialize state: core is empty or state data is empty");
        return false;
    }

    return core->retro_unserialize(data, size);
}

JNIEXPORT jboolean JNICALL LibretroDroid::unserializeSRAM(int8_t* data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: nạp SRAM có thể tới sau destroy() hoặc sau create() lỗi — cùng lớp lỗi đã vá ở #644.
    if (!core || data == nullptr || size == 0) {
        LOGE("Cannot load SRAM: core is empty or the SRAM file is empty");
        return false;
    }

    size_t sramSize = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void *sramState = core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);

    if (sramState == nullptr) {
        LOGE("Cannot load SRAM: nullptr in retro_get_memory_data");
        return false;
    }

    if (size > sramSize) {
        LOGE("Cannot load SRAM: size mismatch");
        return false;
    }

    memcpy(sramState, data, size);

    return true;
}

std::pair<int8_t*, size_t> LibretroDroid::serializeSRAM() {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: lượt chụp SRAM lúc rời game (onPause) có thể tới khi lõi đã destroy() hoặc create() lỗi — core rỗng.
    if (!core) {
        LOGE("Cannot serialize SRAM: the core is not loaded");
        return {nullptr, 0};
    }

    size_t size = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    auto* sramState = (int8_t*) core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);

    // Aow Monika: lõi không dùng SAVE_RAM (hoặc đã unload) trả 0 byte / con trỏ rỗng — memcpy từ nullptr là lỗi.
    if (size == 0 || sramState == nullptr) {
        LOGE("Cannot serialize SRAM: the core exposes no save RAM");
        return {nullptr, 0};
    }

    auto* data = new int8_t[size];
    memcpy(data, sramState, size);

    return std::pair(data, size);
}

void LibretroDroid::onSurfaceChanged(unsigned int width, unsigned int height) {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid onSurfaceChanged");
    if (video) {
        video->updateScreenSize(width, height);
    }
}

void LibretroDroid::onSurfaceCreated() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid onSurfaceCreated");

    if (!core) {
        LOGE("Cannot create the video surface without a core");
        return;
    }

    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    // Aow Monika: EGL context mới thì phải huỷ context HW của lõi trước khi dựng Video mới,
    // nếu không lõi giữ FBO/texture của context đã chết sau khi xoay màn hình hoặc khóa/mở máy.
    if (video != nullptr && Environment::getInstance().getHwContextDestroy() != nullptr) {
        Environment::getInstance().getHwContextDestroy()();
    }

    video = nullptr;

    Video::RenderingOptions renderingOptions {
        Environment::getInstance().isUseHwAcceleration(),
        system_av_info.geometry.base_width,
        system_av_info.geometry.base_height,
        Environment::getInstance().isUseDepth(),
        Environment::getInstance().isUseStencil(),
        openglESVersion,
        Environment::getInstance().getPixelFormat()
    };

    auto newVideo = new Video(
        renderingOptions,
        fragmentShaderConfig,
        Environment::getInstance().isBottomLeftOrigin(),
        Environment::getInstance().getScreenRotation(),
        skipDuplicateFrames,
        immersiveModeEnabled,
        viewportRect,
        immersiveModeConfig,
        viewportAlignment
    );

    video = std::unique_ptr<Video>(newVideo);

    if (Environment::getInstance().getHwContextReset() != nullptr) {
        Environment::getInstance().getHwContextReset()();
    }
}

void LibretroDroid::onMotionEvent(
    unsigned int port,
    unsigned int source,
    float xAxis,
    float yAxis
) {
    LOGD("Received motion event: %d %.2f, %.2f", source, xAxis, yAxis);
    inputQueue.push({ InputEvent::Kind::MOTION, (int) port, (int) source, true, xAxis, yAxis, PresentTracker::Clock::now() });
}

void LibretroDroid::onTouchEvent(float xAxis, float yAxis) {
    LOGD("Received touch event: %.2f, %.2f", xAxis, yAxis);
    bool pressed = std::abs(xAxis) <= 1 && std::abs(yAxis) <= 1;
    inputQueue.push({ InputEvent::Kind::TOUCH, 0, 0, pressed, xAxis, yAxis, PresentTracker::Clock::now() });
}

void LibretroDroid::onKeyEvent(unsigned int port, int action, int keyCode) {
    LOGD("Received key event with action (%d) and keycode (%d)", action, keyCode);
    inputQueue.push({ InputEvent::Kind::KEY, (int) port, keyCode, action == AKEY_EVENT_ACTION_DOWN, 0, 0, PresentTracker::Clock::now() });
}

void LibretroDroid::applyInput() {
    for (const InputEvent& event : inputQueue.takeForFrame()) {
        if (!input || event.port < 0 || event.port >= Input::MAX_PORTS) continue;
        switch (event.kind) {
            case InputEvent::Kind::KEY:
                input->onKeyEvent(event.port, event.pressed ? AKEY_EVENT_ACTION_DOWN : AKEY_EVENT_ACTION_UP, event.code);
                if (event.pressed) presentTracker.onInputApplied(event.at);
                break;
            case InputEvent::Kind::MOTION:
                input->onMotionEvent(event.port, event.code, event.x, event.y);
                break;
            case InputEvent::Kind::TOUCH:
                if (video) {
                    auto [x, y] = video->getLayout().getRelativePosition(event.x, event.y);
                    input->onMotionEvent(0, Input::MOTION_SOURCE_POINTER, x, y);
                }
                break;
        }
    }
}

void LibretroDroid::create(
    unsigned int GLESVersion,
    const std::string& soFilePath,
    const std::string& systemDir,
    const std::string& savesDir,
    std::vector<Variable> variables,
    const ShaderManager::Config& shaderConfig,
    float refreshRate,
    bool lowLatencyAudio,
    bool enableVirtualFileSystem,
    bool enableMicrophone,
    bool duplicateFrames,
    std::optional<ImmersiveMode::Config> immersiveModeConfig,
    const std::string& language
) {
    LOGD("Performing libretrodroid create");

    resetGlobalVariables();

    Environment::getInstance().initialize(systemDir, savesDir, &callback_get_current_framebuffer);
    Environment::getInstance().setLanguage(language);
    Environment::getInstance().setEnableVirtualFileSystem(enableVirtualFileSystem);
    Environment::getInstance().setEnableMicrophone(enableMicrophone);

    openglESVersion = GLESVersion;
    screenRefreshRate = refreshRate;
    skipDuplicateFrames = duplicateFrames;
    immersiveModeEnabled = GLESVersion >= 3 && immersiveModeConfig.has_value();
    this->immersiveModeConfig = immersiveModeConfig.value_or(ImmersiveMode::Config{});
    audioEnabled = true;
    frameSpeed = 1;
    hasSkippedFrame = false;
    singleSamples.clear();

    core = std::make_unique<Core>(soFilePath);

    core->retro_set_video_refresh(&callback_hw_video_refresh);
    core->retro_set_environment(&Environment::callback_environment);
    core->retro_set_audio_sample(&callback_audio_sample);
    core->retro_set_audio_sample_batch(&callback_set_audio_sample_batch);
    core->retro_set_input_poll(&callback_retro_set_input_poll);
    core->retro_set_input_state(&callback_set_input_state);

    std::for_each(variables.begin(), variables.end(), [&](const Variable& v) {
        updateVariable(v);
    });

    core->retro_init();

    preferLowLatencyAudio = lowLatencyAudio;

    // HW accelerated cores are only supported on opengles 3.
    if (Environment::getInstance().isUseHwAcceleration() && openglESVersion < 3) {
        throw LibretroDroidError("OpenGL ES 3 is required for this Core", ERROR_GL_NOT_COMPATIBLE);
    }

    fragmentShaderConfig = shaderConfig;

    rumble = std::make_unique<Rumble>();
}

void LibretroDroid::loadGameFromPath(const std::string& gamePath, const std::function<void(const char*)>& progress) {
    if (progress) progress("rom-read");
    LOGD("Performing libretrodroid loadGameFromPath");

    // Aow Monika: nạp game có thể tới khi create() đã lỗi hoặc sau destroy() — không deref con trỏ rỗng.
    if (!core) {
        LOGE("Cannot load game from path: the core is not loaded");
        throw std::runtime_error("Cannot load game: the core is not loaded");
    }

    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    // V202: chuỗi đường dẫn do cloneToCString cấp bằng new[] — phải có chủ sở hữu để giải phóng.
    std::unique_ptr<const char[]> pathHolder(Utils::cloneToCString(gamePath));
    game_info.path = pathHolder.get();
    game_info.meta = nullptr;

    std::unique_ptr<Utils::GameData> dataHolder;
    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        // V202: lõi need_fullpath=false tự sao chép dữ liệu trong retro_load_game, nên vùng ROM này chỉ sống tới hết lời gọi.
        dataHolder = std::make_unique<Utils::GameData>(gamePath);
        game_info.data = dataHolder->data();
        game_info.size = dataHolder->size();
    }

    if (progress) progress("core-load-game");
    bool result = core->retro_load_game(&game_info);
    dataHolder.reset();
    pathHolder.reset();
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    currentGamePath = gamePath; // Aow Monika: RetroAchievements cần đường dẫn để băm game
    romShared = !system_info.need_fullpath;
    shareRom();
    if (progress) progress("core-after-load");
    afterGameLoad();
}

void LibretroDroid::loadGameFromBytes(const int8_t *data, size_t size) {
    LOGD("Performing libretrodroid loadGameFromBytes");

    if (!core) {
        LOGE("Cannot load game from bytes: the core is not loaded");
        throw std::runtime_error("Cannot load game: the core is not loaded");
    }

    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    game_info.path = nullptr;
    game_info.meta = nullptr;

    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        game_info.data = data;
        game_info.size = size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::loadGameFromVirtualFiles(std::vector<VFSFile> virtualFiles) {
    LOGD("Performing libretrodroid loadGameFromVirtualFiles");

    if (!core) {
        LOGE("Cannot load game from virtual files: the core is not loaded");
        throw std::runtime_error("Cannot load game: the core is not loaded");
    }

    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    if (virtualFiles.empty()) {
        LOGE("Calling loadGameFromVirtualFiles without any file.");
        throw std::runtime_error("Calling loadGameFromVirtualFiles without any file.");
    }

    std::string firstFilePath = virtualFiles[0].getFileName();
    int firstFileFD = virtualFiles[0].getFD();

    bool loadUsingVFS = system_info.need_fullpath || virtualFiles.size() > 1;

    struct retro_game_info game_info {};
    std::unique_ptr<const char[]> pathHolder(Utils::cloneToCString(firstFilePath));
    game_info.path = pathHolder.get();
    game_info.meta = nullptr;

    std::unique_ptr<char[]> dataHolder;

    if (loadUsingVFS) {
        VFS::getInstance().initialize(std::move(virtualFiles));
    }

    if (loadUsingVFS) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        struct Utils::ReadResult file = Utils::readFileAsBytes(firstFileFD);
        dataHolder.reset(file.data);
        game_info.data = dataHolder.get();
        game_info.size = file.size;
    }

    bool result = core->retro_load_game(&game_info);
    dataHolder.reset();
    pathHolder.reset();
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::destroy() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid destroy");

    // Aow Monika: vệt đo cửa sổ unload (không đổi thứ tự gọi của lõi).
    diag::mark("destroy-enter");

    if (Environment::getInstance().getHwContextDestroy() != nullptr) {
        Environment::getInstance().getHwContextDestroy()();
    }

    // Aow Monika: hủy Achievements TRƯỚC khi gỡ game (còn đọc bộ nhớ lõi lúc gửi tiến độ).
    achievements = nullptr;
    achievementsConfig.reset();
    currentGamePath.clear();
    romShared = false;

    // Aow Monika: destroy() có thể tới sau khi lõi đã lỗi/đã gỡ — không được gọi vào con trỏ rỗng.
    if (core) {
        core->retro_unload_game();
        // Aow Monika: mốc ngay trước/sau retro_deinit() — nếu thread của lõi còn sống
        // ở "deinit-done" thì dlclose ngay sau đó là vùng nguy hiểm (xem diag.h).
        diag::mark("deinit-before");
        core->retro_deinit();
        diag::mark("deinit-done");
    } else {
        diag::mark("core-null");
    }

    video = nullptr;
    core = nullptr;
    rumble = nullptr;
    fpsSync = nullptr;
    audio = nullptr;
    input = nullptr;

    Environment::getInstance().deinitialize();
    VFS::getInstance().deinitialize();
}

void LibretroDroid::resume() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid resume");

    if (!core) {
        LOGE("Cannot resume: the core is not loaded");
        return;
    }

    input = std::make_unique<Input>();
    inputQueue.clear(); // Aow Monika: phím bấm lúc game còn ẩn không được tới game.
    pictureQueued = true;
    perfStats.reset();
    presentTracker.reset();

    if (fpsSync) {
        fpsSync->reset();
    }
    if (audio) {
        audio->start();
    }

    refreshAspectRatioLocked();
}

void LibretroDroid::pause() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid pause");

    // Aow Monika: pause() có thể tới sau destroy() hoặc trước afterGameLoad() — audio/fpsSync có thể rỗng.
    if (audio) {
        audio->stop();
    }

    input = nullptr;
}

// Aow Monika: hàng đợi hình của Android đầy thêm một nấc mỗi lần hệ thống khựng, và không tự vơi khi ta đưa đều một hình mỗi nhịp.
bool LibretroDroid::isPictureQueueFull() {
    long long shortest = presentTracker.takeShortestQueueUs();
    if (shortest < 2.4 * fpsSync->getScreenInterval().count()) {
        if (shortest > 0) queueDrains = 0;
        return false;
    }
    // Bỏ nhịp hai lần mà không vơi thì đó là độ trễ sẵn có của máy, không phải hàng đợi của ta.
    return ++queueDrains <= 2;
}

// Aow Monika: không giữ coreLock lúc chờ, để lưu game hay đổi tùy chọn từ luồng khác khỏi đợi theo.
void LibretroDroid::waitForFrameStart() {
    FPSSync::Start start { FPSSync::Start::Kind::NOW, {} };
    Duration interval {};
    int ticks = 1;
    {
        std::lock_guard<std::mutex> lock(coreLock);
        if (!core || !fpsSync) return;
        if (bootFrames > 0) { bootFrames--; return; } // chưa có hình đầu: cho lõi khởi động hết sức
        start = fpsSync->nextStart(pictureQueued);
        interval = fpsSync->getScreenInterval();
        if (start.kind == FPSSync::Start::Kind::AT_VSYNC) {
            if (fpsSync->takeQueueDrain()) ticks += 2;
            else if (isPictureQueueFull()) ticks += 1;
        }
    }
    if (start.kind == FPSSync::Start::Kind::AT_TIME) std::this_thread::sleep_until(start.at);
    if (start.kind == FPSSync::Start::Kind::AT_VSYNC) {
        for (int i = 0; i < ticks; i++) {
            if (!vsyncGate.waitNext(interval * 2) && !pictureQueued) std::this_thread::sleep_for(interval);
        }
    }
}

void LibretroDroid::stepUntilPicture() {
    for (int i = 0; i < MAX_QUIET_STEPS; i++) {
        if (step()) return;
        std::lock_guard<std::mutex> lock(coreLock);
        if (!core || !input) break; // vừa thoát game hoặc ra nền
    }
    std::lock_guard<std::mutex> lock(coreLock);
    if (video) video->renderFrame(true);
    pictureQueued = true;
}

bool LibretroDroid::step() {
    waitForFrameStart();
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: GLThread có thể chạy thêm một khung sau destroy() (đóng game, mất surface) — không deref con trỏ rỗng.
    if (!core) {
        LOGE("Cannot step: the core is not loaded");
        return false;
    }

    LOGD("Stepping into retro_run()");

    auto stepBegin = PerfStats::Clock::now();
    applyInput();
    paintedInCallback = false;

    unsigned frames = 1;
    if (fpsSync) {
        unsigned requestedFrames = fpsSync->advanceFrames();

        // If the application runs too slow it's better to just skip those frames.
        // Aow Monika: đang tua nhanh thì không có giờ thật để đuổi.
        frames = frameSpeed > 1 ? 1 : std::min(requestedFrames, 2u);
    }

    unsigned coreFrames = frames * frameSpeed;
    for (unsigned i = 0; i < coreFrames; i++) {
        // Aow Monika: chỉ khung cuối lên màn hình; các khung trước lõi khỏi vẽ (nếu biết hỏi) và ta khỏi vẽ.
        drawCurrentFrame = i + 1 == coreFrames;
        Environment::getInstance().setVideoEnabled(drawCurrentFrame);
        if (Environment::getInstance().wantsAudioBufferStatus()) {
            // Tua nhanh thì bộ đệm lúc nào cũng thất thường, không nói lên máy nhanh hay chậm.
            bool active = audio && audio->isPlaying() && audioEnabled && frameSpeed == 1;
            Environment::getInstance().reportAudioBufferStatus(active, active ? audio->getOccupancy() : 0);
        }
        Environment::getInstance().beforeCoreFrame();
        core->retro_run();
        Environment::getInstance().afterCoreFrame();
        flushAudioSamples();
        if (achievements) achievements->doFrame(); // Aow Monika: mỗi khung hình lõi
    }

    applyTimingUpdates();

    // Aow Monika: hasSkippedFrame = hình mới nằm ở khung bị bỏ, còn khung cuối lõi báo "giống khung trước": vẫn phải đưa hình đó lên màn.
    bool painted = paintedInCallback;
    if (video && (!video->rendersInVideoCallback() || hasSkippedFrame)) painted |= video->renderFrame();
    hasSkippedFrame = false;

    // Aow Monika: đo trước khi chờ nhịp, để biết lõi cần bao lâu cho một lượt.
    auto stepEnd = PerfStats::Clock::now();
    if (fpsSync) {
        fpsSync->reportFrameCost(std::chrono::duration_cast<Duration>(stepEnd - stepBegin) / coreFrames, !video || video->rendersInVideoCallback());
    }
    auto perfLine = perfStats.onStep(
        stepBegin,
        stepEnd,
        coreFrames,
        fpsSync ? fpsSync->getFrameMicros() : 16667,
        audio ? audio->getMissingSamples() : 0,
        presentTracker
    );
    if (!perfLine.empty()) LOGI("%s", perfLine.c_str());

    pictureQueued = painted;
    if (painted) bootFrames = 0;
    if (painted) presentTracker.beforeSwap(stepBegin);

    if (rumble && rumbleEnabled) {
        rumble->fetchFromEnvironment();
    }

    // Some games override the core geometry at runtime. These fields get updated in retro_run().
    if (video && Environment::getInstance().isGameGeometryUpdated()) {
        Environment::getInstance().clearGameGeometryUpdated();

        video->updateRendererSize(
            Environment::getInstance().getGameGeometryWidth(),
            Environment::getInstance().getGameGeometryHeight()
        );

        dirtyVideo = true;
    }

    if (video && Environment::getInstance().isScreenRotationUpdated()) {
        Environment::getInstance().clearScreenRotationUpdated();

        video->updateRotation(Environment::getInstance().getScreenRotation());
    }

    return painted;
}

float LibretroDroid::getAspectRatio() {
    float gameAspectRatio = Environment::getInstance().retrieveGameSpecificAspectRatio();
    return gameAspectRatio > 0 ? gameAspectRatio : defaultAspectRatio;
}

void LibretroDroid::refreshAspectRatio() {
    std::lock_guard<std::mutex> lock(coreLock);

    refreshAspectRatioLocked();
}

void LibretroDroid::refreshAspectRatioLocked() {
    // Aow Monika: gọi từ resume()/UI khi video chưa dựng xong là bình thường — bỏ qua, không deref rỗng.
    if (video) {
        video->updateAspectRatio(getAspectRatio());
    }
}

void LibretroDroid::setRumbleEnabled(bool enabled) {
    rumbleEnabled = enabled;
}

bool LibretroDroid::isRumbleEnabled() const {
    return rumbleEnabled;
}

void LibretroDroid::setFrameSpeed(unsigned int speed) {
    std::lock_guard<std::mutex> lock(coreLock);

    frameSpeed = speed;
    updateAudioSampleRateMultiplier();
}

void LibretroDroid::setAudioEnabled(bool enabled) {
    audioEnabled = enabled;
}

void LibretroDroid::setShaderConfig(ShaderManager::Config shaderConfig) {
    std::lock_guard<std::mutex> lock(coreLock);

    fragmentShaderConfig = std::move(shaderConfig);
    if (video) {
        video->updateShaderType(fragmentShaderConfig);
    }
}

void LibretroDroid::handleVideoRefresh(
    const void *data,
    unsigned int width,
    unsigned int height,
    size_t pitch
) {
    if (video) {
        video->onNewFrame(data, width, height, pitch);

        if (video->rendersInVideoCallback()) {
            if (drawCurrentFrame && data != nullptr) {
                paintedInCallback |= video->renderFrame();
                hasSkippedFrame = false;
            } else if (data != nullptr) {
                hasSkippedFrame = true;
            }
        }
    }
}

size_t LibretroDroid::handleAudioCallback(const int16_t *data, size_t frames) {
    if (audio && audioEnabled) {
        audio->write(data, frames);
    }
    return frames;
}

// Aow Monika: libretro cho lõi gửi tiếng từng mẫu một. Gom lại rồi ghi một lần sau mỗi khung.
void LibretroDroid::handleAudioSample(int16_t left, int16_t right) {
    singleSamples.push_back(left);
    singleSamples.push_back(right);
}

void LibretroDroid::flushAudioSamples() {
    if (singleSamples.empty()) return;
    handleAudioCallback(singleSamples.data(), singleSamples.size() / 2);
    singleSamples.clear();
}

// Aow Monika: PS1 đổi NTSC/PAL, mGBA đổi tần số tiếng giữa game. Trước đây bỏ qua nên tiếng sai cao độ, game sai tốc độ.
void LibretroDroid::applyTimingUpdates() {
    unsigned latency = 0;
    if (audio && Environment::getInstance().takeMinimumAudioLatency(latency)) {
        audio->setMinimumLatency(latency);
    }

    if (fpsSync && fpsSync->isScreenFasterThanDeclared()) {
        LOGI("Screen is faster than the declared %f Hz, following the clock instead of vsync", screenRefreshRate);
        screenRefreshRate = 120; // Chỉ cần khác tốc độ game để FPSSync theo đồng hồ; số thật tới sau qua setRefreshRate().
        rebuildClock();
    }

    struct retro_system_timing timing {};
    if (!Environment::getInstance().takeTimingUpdate(timing) || timing.fps <= 0 || timing.sample_rate <= 0) return;
    if (timing.fps == coreTiming.fps && timing.sample_rate == coreTiming.sample_rate) return;
    coreTiming = timing;
    rebuildClock();
}

void LibretroDroid::setRefreshRate(float refreshRate) {
    std::lock_guard<std::mutex> lock(coreLock);

    if (refreshRate < 20 || std::abs(refreshRate - screenRefreshRate) < 0.5) return;
    LOGI("Screen refresh rate changed from %f to %f", screenRefreshRate, refreshRate);
    screenRefreshRate = refreshRate;
    if (fpsSync) rebuildClock();
}

void LibretroDroid::rebuildClock() {
    fpsSync = std::make_unique<FPSSync>(coreTiming.fps, screenRefreshRate);
    if (audio) {
        audio->setInput((int32_t) std::lround(coreTiming.sample_rate * fpsSync->getTimeStretchFactor()), coreTiming.fps);
    }
}

int16_t LibretroDroid::handleSetInputState(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    if (input) {
        return input->getInputState(port, device, index, id);
    }
    return 0;
}

uintptr_t LibretroDroid::handleGetCurrentFrameBuffer() {
    if (video) {
        return video->getCurrentFramebuffer();
    }
    return 0;
}

void LibretroDroid::reset() {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: "chơi lại" có thể tới sau destroy() — cùng lớp lỗi đã vá ở #644.
    if (!core) {
        LOGE("Cannot reset: the core is not loaded");
        return;
    }

    core->retro_reset();
    shareRom(); // melonDS DS chép lại ROM mỗi lần chơi lại
}

void LibretroDroid::shareRom() {
    if (!romShared) return;
    auto begin = std::chrono::steady_clock::now();
    size_t freed = RomShare::share(currentGamePath);
    romShared = freed > 0;
    if (!romShared) return;
    auto took = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - begin).count();
    LOGI("rom-share freed_mb=%zu took_ms=%lld", freed >> 20, (long long) took);
}

std::pair<int8_t*, size_t> LibretroDroid::serializeState() {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: lưu slot có thể tới khi lõi đã destroy()/create() lỗi — không deref con trỏ rỗng.
    if (!core) {
        LOGE("Cannot serialize state: the core is not loaded");
        return {nullptr, 0};
    }

    size_t size = core->retro_serialize_size();

    // Aow Monika: lõi báo state 0 byte (chưa nạp game hoặc sau unload) — gọi retro_serialize với size 0 là vô nghĩa.
    if (size == 0) {
        LOGE("Cannot serialize state: the core reports a zero-size state");
        return {nullptr, 0};
    }

    auto data = new int8_t[size];

    // Aow Monika: lõi từ chối chụp (trả false) thì bộ đệm là rác chưa khởi tạo — trả rỗng, không để ghi đè ô lưu cũ.
    if (!core->retro_serialize(data, size)) {
        LOGE("Cannot serialize state: the core refused to serialize");
        delete[] data;
        return {nullptr, 0};
    }

    return std::pair(data, size);
}

void LibretroDroid::resetCheat() {
    std::lock_guard<std::mutex> lock(coreLock);

    // Aow Monika: danh sách cheat có thể được dọn lúc Activity đã destroy() lõi.
    if (!core) {
        LOGE("Cannot reset cheats: the core is not loaded");
        return;
    }

    core->retro_cheat_reset();
}

void LibretroDroid::setCheat(unsigned index, bool enabled, const std::string& code) {
    std::lock_guard<std::mutex> lock(coreLock);

    if (!core) {
        LOGE("Cannot set a cheat: the core is not loaded");
        return;
    }

    // V202: cùng kiểu rò rỉ new[] như đường nạp game — giữ chủ sở hữu và giải phóng sau lời gọi.
    std::unique_ptr<const char[]> codeHolder(Utils::cloneToCString(code));
    core->retro_cheat_set(index, enabled, codeHolder.get());
}

bool LibretroDroid::requiresVideoRefresh() const {
    return dirtyVideo;
}

void LibretroDroid::clearRequiresVideoRefresh() {
    dirtyVideo = false;
}

void LibretroDroid::afterGameLoad() {
    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    coreTiming = system_av_info.timing;
    bootFrames = 20;
    fpsSync = std::make_unique<FPSSync>(system_av_info.timing.fps, screenRefreshRate);

    double inputSampleRate = system_av_info.timing.sample_rate * fpsSync->getTimeStretchFactor();

    audio = std::make_unique<Audio>(
        (int32_t) std::lround(inputSampleRate),
        system_av_info.timing.fps,
        preferLowLatencyAudio
    );

    updateAudioSampleRateMultiplier();

    defaultAspectRatio = findDefaultAspectRatio(system_av_info);

    // Aow Monika: bật RetroAchievements nếu app đã cấu hình (đăng nhập + hệ máy hỗ trợ) và game nạp từ đường dẫn.
    if (achievementsConfig.has_value() && !currentGamePath.empty()) {
        try {
            achievements = std::make_unique<Achievements>(core.get(), *achievementsConfig);
            achievements->start(currentGamePath, Environment::getInstance().getMemoryMap());
        } catch (const std::exception& e) {
            LOGE("RetroAchievements lỗi khi khởi tạo: %s", e.what());
            achievements = nullptr; // thành tựu hỏng không được làm hỏng việc chơi game
        }
    }
}

void LibretroDroid::configureAchievements(const Achievements::Config& config) {
    achievementsConfig = config;
}

float LibretroDroid::findDefaultAspectRatio(const retro_system_av_info& system_av_info) {
    float result = system_av_info.geometry.aspect_ratio;
    // Aow Monika: theo libretro.h, <= 0 nghĩa là lấy tỉ lệ từ kích thước khung. EasyRPG trả đúng 0, trước đây thành khung rộng 0 (màn đen).
    if (result <= 0) {
        result =
            (float) system_av_info.geometry.base_width / (float) system_av_info.geometry.base_height;
    }
    return result;
}

void LibretroDroid::handleRumbleUpdates(const std::function<void(int, float, float)> &handler) {
    if (rumble && rumbleEnabled) {
        rumble->handleRumbleUpdates(handler);
    }
}

void LibretroDroid::setViewport(Rect viewportRect) {
    std::lock_guard<std::mutex> lock(coreLock);

    this->viewportRect = viewportRect;

    if (video != nullptr) {
        video->updateViewportSize(viewportRect);
    }
}

void LibretroDroid::setViewportAlignment(unsigned int viewportAlignment) {
    std::lock_guard<std::mutex> lock(coreLock);

    this-> viewportAlignment = viewportAlignment;

    if (video) {
        this->video->updateViewportAlignment(viewportAlignment);
    }
}

} //namespace libretrodroid
