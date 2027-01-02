/*
 *     Copyright (C) 2020  Filippo Scognamiglio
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

#ifndef LIBRETRODROID_ENVIRONMENT_H
#define LIBRETRODROID_ENVIRONMENT_H

#define MODULE_NAME_CORE "Libretro Core"

#include <vector>
#include <string>
#include <cstring>
#include <cmath>
#include <EGL/egl.h>
#include <unordered_map>
#include <array>
#include <mutex>

#include "../../libretro-common/include/libretro.h"
#include "log.h"
#include "rumblestate.h"

class Environment {
public:
    static Environment& getInstance()
    {
        static Environment instance;
        return instance;
    }
    Environment(Environment const&) = delete;
    void operator=(Environment const&) = delete;

    static void callback_retro_log(enum retro_log_level level, const char *fmt, ...);

    static bool callback_set_rumble_state(
        unsigned port,
        enum retro_rumble_effect effect,
        uint16_t strength
    );

    static bool callback_environment(unsigned cmd, void *data);

    void setEnableVirtualFileSystem(bool value);
    void setEnableMicrophone(bool value);

private:
    Environment() {}

public:
    void initialize(
        const std::string &requiredSystemDirectory,
        const std::string &requiredSavesDirectory,
        retro_hw_get_current_framebuffer_t required_callback_get_current_framebuffer
    );

    void deinitialize();

    void updateVariable(const std::string &key, const std::string &value);

    void setLanguage(const std::string &androidLanguage);

    float retrieveGameSpecificAspectRatio();

    bool handle_callback_set_rumble_state(
        unsigned port,
        enum retro_rumble_effect effect,
        uint16_t strength
    );

    bool handle_callback_environment(unsigned cmd, void *data);

    retro_hw_context_reset_t getHwContextReset() const;
    retro_hw_context_reset_t getHwContextDestroy() const;

    struct retro_disk_control_callback* getRetroDiskControlCallback() const;

    int getPixelFormat() const;
    bool isUseHwAcceleration() const;
    bool isUseDepth() const;
    bool isUseStencil() const;
    bool isBottomLeftOrigin() const;

    float getScreenRotation() const;
    bool isScreenRotationUpdated() const;
    void clearScreenRotationUpdated();

    unsigned int getGameGeometryWidth() const;
    unsigned int getGameGeometryHeight() const;
    float getGameGeometryAspectRatio() const;
    bool isGameGeometryUpdated() const;
    void clearGameGeometryUpdated();

    std::array<libretrodroid::RumbleState, 4> & getLastRumbleStates();

    std::vector<struct Variable> getVariables() const;

    // Aow Monika: trả bản sao (không trả tham chiếu) vì lõi có thể ghi đè danh sách trên GLThread.
    std::vector<std::vector<struct Controller>> getControllers() const;

    // Aow Monika: bản đồ bộ nhớ do lõi khai báo (RETRO_ENVIRONMENT_SET_MEMORY_MAPS), dùng cho RetroAchievements. nullptr nếu lõi không khai.
    const struct retro_memory_map* getMemoryMap() const;

    // Aow Monika: gọi ngay trước và ngay sau mỗi retro_run(). EasyRPG (RPG Maker 2000/2003) lấy giờ và tiếng qua hai hàm này;
    // không gọi thì đồng hồ của game đứng yên, màn hình đen và không có tiếng.
    void beforeCoreFrame();
    void afterCoreFrame();

    // Aow Monika: khung sắp chạy có lên màn hình không. Tua nhanh và đuổi kịp giờ thật thì chỉ khung cuối lên màn; lõi hỏi
    // RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE sẽ khỏi vẽ các khung bị bỏ.
    void setVideoEnabled(bool enabled) { videoEnabled = enabled; }

    // Aow Monika: lõi tự bỏ khung khi bộ đệm âm thanh sắp cạn (frameskip "auto" của pcsx_rearmed, mGBA, Genesis Plus GX…).
    // Không nhận callback này thì tùy chọn đó không có tác dụng gì.
    bool wantsAudioBufferStatus() const { return audioBufferStatusCallback.callback != nullptr; }
    void reportAudioBufferStatus(bool active, unsigned occupancy);

    // Aow Monika: lõi đổi tốc độ khung hoặc tần số âm thanh giữa game (RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO).
    bool takeTimingUpdate(struct retro_system_timing& timing);
    // Aow Monika: 0 = lõi không xin gì.
    bool takeMinimumAudioLatency(unsigned& milliseconds);

private:
    bool environment_handle_set_memory_maps(const struct retro_memory_map* received);
    bool environment_handle_set_variables(const struct retro_variable* received);
    bool environment_handle_get_variable(struct retro_variable* requested);
    bool environment_handle_set_controller_info(const struct retro_controller_info* received);
    bool environment_handle_set_hw_render(struct retro_hw_render_callback* hw_render_callback);
    bool environment_handle_get_vfs_interface(struct retro_vfs_interface_info* vfs_interface_info);
    bool environment_handle_get_microphone_interface(struct retro_microphone_interface* microphone_interface);

private:
    retro_hw_context_reset_t hw_context_reset = nullptr;
    retro_hw_context_reset_t hw_context_destroy = nullptr;
    struct retro_disk_control_callback *retro_disk_control_callback = nullptr;
    struct retro_frame_time_callback frameTimeCallback {};
    struct retro_audio_callback audioCallback {};
    bool audioCallbackEnabled = false;
    struct retro_audio_buffer_status_callback audioBufferStatusCallback {};
    bool videoEnabled = true;
    bool timingUpdated = false;
    struct retro_system_timing timing {};
    bool minimumAudioLatencyUpdated = false;
    unsigned minimumAudioLatency = 0;

    std::string savesDirectory;
    std::string systemDirectory;
    retro_hw_get_current_framebuffer_t callback_get_current_framebuffer = nullptr;
    unsigned language = RETRO_LANGUAGE_ENGLISH;
    bool useVirtualFileSystem = false;
    bool enableMicrophone = false;

    int pixelFormat = RETRO_PIXEL_FORMAT_RGB565;
    bool useHWAcceleration = false;
    bool useDepth = false;
    bool useStencil = false;
    bool bottomLeftOrigin = false;

    float screenRotation = 0;
    bool screenRotationUpdated = false;

    bool gameGeometryUpdated = false;
    unsigned gameGeometryWidth = 0;
    unsigned gameGeometryHeight = 0;
    float gameGeometryAspectRatio = -1.0f;

    std::array<libretrodroid::RumbleState, 4> rumbleStates;

    // Aow Monika: khoá bảo vệ `variables`/`controllers`. UI Thread ghi (updateVariable) trong khi
    // GLThread đọc (RETRO_ENVIRONMENT_GET_VARIABLE) — không khoá thì đọc phải chuỗi đã bị ghi đè/giải phóng.
    // Thứ tự khoá trong dự án: coreLock (LibretroDroid) → variablesLock (Environment), không bao giờ ngược lại.
    mutable std::mutex variablesLock;

    std::unordered_map<std::string, struct Variable> variables;
    bool dirtyVariables = false;

    // Aow Monika: vùng đệm cho con trỏ trả về RETRO_ENVIRONMENT_GET_VARIABLE. Lõi có thể gọi callback này từ
    // nhiều luồng nền (ppsspp: luồng audio + luồng GPU) và còn giữ con trỏ sau khi ta nhả variablesLock — mỗi
    // luồng phải có vùng đệm riêng, nếu không luồng sau ghi đè/giải phóng chuỗi mà luồng trước đang đọc.
    static thread_local std::string variableValueBuffer;

    std::vector<std::vector<struct Controller>> controllers;

    // Aow Monika: bản sao sâu của retro_memory_map (con trỏ addrspace trỏ vào memoryAddrspaces).
    std::vector<struct retro_memory_descriptor> memoryDescriptors;
    std::vector<std::string> memoryAddrspaces;
    struct retro_memory_map memoryMap {};
    bool memoryMapValid = false;
};

struct Variable {
public:
    std::string key;
    std::string value;
    std::string description;
};

struct Controller {
public:
    unsigned id;
    std::string description;
};

#endif //LIBRETRODROID_ENVIRONMENT_H

