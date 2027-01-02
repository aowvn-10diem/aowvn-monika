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

#ifndef LIBRETRODROID_LIBRETRODROID_H
#define LIBRETRODROID_LIBRETRODROID_H

#include <jni.h>

#include <EGL/egl.h>

#include <string>
#include <functional>
#include <vector>
#include <unordered_set>
#include <mutex>
#include <memory>
#include <optional>

#include "log.h"
#include "core.h"
#include "audio.h"
#include "video.h"
#include "renderers/renderer.h"
#include "fpssync.h"
#include "input.h"
#include "rumble.h"
#include "shadermanager.h"
#include "utils/javautils.h"
#include "environment.h"
#include "vfs/vfsfile.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es2/imagerendereres2.h"
#include "renderers/es3/imagerendereres3.h"
#include "utils/rect.h"
#include "achievements.h"
#include "perfstats.h"
#include "presenttracker.h"
#include "inputqueue.h"
#include "vsyncgate.h"

namespace libretrodroid {

class LibretroDroid {
public:
    static LibretroDroid& getInstance()
    {
        static LibretroDroid instance;
        return instance;
    }
    LibretroDroid(LibretroDroid const&) = delete;
    void operator=(LibretroDroid const&) = delete;

    void setViewport(Rect viewportRect);

private:
    LibretroDroid() {}

public:
    void setCheat(unsigned index, bool enabled, const std::string& code);
    void resetCheat();

    std::pair<int8_t*, size_t> serializeState();
    bool unserializeState(int8_t *data, size_t size);

    std::pair<int8_t *, size_t> serializeSRAM();
    jboolean unserializeSRAM(int8_t *data, size_t size);

    void onSurfaceCreated();
    void onSurfaceChanged(unsigned int width, unsigned int height);

    void create(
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
    );
    void resume();
    /** Aow Monika: chạy một khung của game. Trả đúng khi có hình mới để đưa lên màn. */
    bool step();
    /**
     * Aow Monika: chạy tới khi có hình mới rồi về, để luồng vẽ chỉ đưa lên màn những hình thật sự đổi. Sau MAX_QUIET_STEPS khung không đổi
     * thì vẽ lại hình cũ và về, cho luồng vẽ kịp làm việc khác.
     */
    void stepUntilPicture();
    void pause();
    void destroy();

    void reset();

    // Aow Monika: cấu hình RetroAchievements (gọi trước khi nạp game); Achievements dựng sau retro_load_game.
    void configureAchievements(const Achievements::Config& config);

    void loadGameFromPath(const std::string &gamePath, const std::function<void(const char*)>& progress = {});
    void loadGameFromBytes(const int8_t *data, size_t size);
    void loadGameFromVirtualFiles(std::vector<VFSFile> virtualFiles);

    // Aow Monika: ba hàm này gọi từ luồng nào cũng được và không bao giờ chờ lõi (xem inputqueue.h).
    void onKeyEvent(unsigned int port, int action, int keyCode);
    void onMotionEvent(unsigned int port, unsigned int source, float xAxis, float yAxis);
    /** Ngoài khoảng -1..1 nghĩa là đã nhấc tay. */
    void onTouchEvent(float xAxis, float yAxis);

    void refreshAspectRatio();
    float getAspectRatio();

    bool requiresVideoRefresh() const;
    void clearRequiresVideoRefresh();

    std::vector<Variable> getVariables();
    void updateVariable(const Variable& variable);

    std::vector<std::vector<struct Controller>> getControllers();
    void setControllerType(unsigned int port, unsigned int type);

    int availableDisks();
    int currentDisk();
    void changeDisk(unsigned int index);

    void setRumbleEnabled(bool enabled);
    bool isRumbleEnabled() const;
    void handleRumbleUpdates(const std::function<void(int, float, float)> &handler);

    void setFrameSpeed(unsigned int speed);

    // Aow Monika: màn hình đổi tần số quét lúc đang chơi (tiết kiệm pin, tự tăng khi chạm).
    void setRefreshRate(float refreshRate);

    void setAudioEnabled(bool enabled);

    void setShaderConfig(ShaderManager::Config shaderConfig);

    void setViewportAlignment(unsigned int viewportAlignment);

    void resetGlobalVariables();

    // Handle callbacks
    void handleVideoRefresh(const void *data, unsigned width, unsigned height, size_t pitch);
    size_t handleAudioCallback(const int16_t* data, size_t frames);
    void handleAudioSample(int16_t left, int16_t right);
    int16_t handleSetInputState(unsigned port, unsigned device, unsigned index, unsigned id);
    uintptr_t handleGetCurrentFrameBuffer();

private:
    void updateAudioSampleRateMultiplier();
    void refreshAspectRatioLocked();
    float findDefaultAspectRatio(const retro_system_av_info &system_av_info);
    void afterGameLoad();
    void flushAudioSamples();
    void applyTimingUpdates();
    void waitForFrameStart();
    void applyInput();
    bool isPictureQueueFull();
    void rebuildClock();

protected:
    static void callback_hw_video_refresh(const void *data, unsigned width, unsigned height, size_t pitch);
    static size_t callback_set_audio_sample_batch(const int16_t* data, size_t frames);
    static void callback_audio_sample(int16_t left, int16_t right);
    static int16_t callback_set_input_state(unsigned port, unsigned device, unsigned index, unsigned id);
    static uintptr_t callback_get_current_framebuffer();
    static void callback_retro_set_input_poll();

private:
    unsigned int frameSpeed = 1;
    bool audioEnabled = true;
    bool preferLowLatencyAudio = false;
    bool rumbleEnabled = false;

    ShaderManager::Config fragmentShaderConfig = ShaderManager::Config {
        ShaderManager::Type::SHADER_DEFAULT, { }
    };

    Rect viewportRect = Rect(0.0F, 0.0F, 1.0F, 1.0F);
    unsigned int viewportAlignment = V_ALIGN_CENTER;
    float screenRefreshRate = 60.0;
    int openglESVersion = 2;
    bool skipDuplicateFrames = false;
    bool immersiveModeEnabled = false;
    ImmersiveMode::Config immersiveModeConfig {};

    float defaultAspectRatio = 1.0;
    bool dirtyVideo = false;

    std::mutex coreLock;

    std::unique_ptr<Core> core;
    std::unique_ptr<Audio> audio;
    std::unique_ptr<Video> video;
    std::unique_ptr<FPSSync> fpsSync;
    std::unique_ptr<Input> input;
    std::unique_ptr<Rumble> rumble;

    // Aow Monika: RetroAchievements.
    std::optional<Achievements::Config> achievementsConfig;
    std::unique_ptr<Achievements> achievements;
    std::string currentGamePath;
    /** Aow Monika: lõi giữ bản sao ROM dùng chung được với tệp (xem romshare.h). */
    bool romShared = false;
    void shareRom();

    // Aow Monika: tua nhanh và đuổi kịp giờ thật chạy nhiều khung trong một lượt vẽ.
    bool drawCurrentFrame = true;
    bool hasSkippedFrame = false;
    std::vector<int16_t> singleSamples;
    struct retro_system_timing coreTiming {};

    static constexpr int MAX_QUIET_STEPS = 3;
    InputQueue inputQueue;
    VsyncGate vsyncGate;
    bool pictureQueued = true;  // lượt trước có đưa hình lên màn
    bool paintedInCallback = false;
    int bootFrames = 0;         // số khung còn được chạy không chờ nhịp lúc mới nạp game, tới khi có hình đầu
    unsigned queueDrains = 0;
    PresentTracker presentTracker; // Aow Monika: chỉ GLThread đụng tới.
    PerfStats perfStats; // Aow Monika: số đo lúc chơi, chỉ GLThread đụng tới.
};

} //namespace libretrodroid

#endif //LIBRETRODROID_LIBRETRODROID_H
