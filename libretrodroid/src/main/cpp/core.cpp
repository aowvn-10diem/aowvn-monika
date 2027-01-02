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

#include <dlfcn.h>
#include <mutex>
#include "core.h"

#include "log.h"
#include "diag.h"

namespace libretrodroid {

Core::Core(const std::string& soCorePath) {
    open(soCorePath);
}

void* get_symbol(void* handle, const char* symbol) {
    void* result = dlsym(handle, symbol);
    if (!result) {
        LOGE("Cannot get symbol %s... Quitting", symbol);
        throw std::runtime_error("Missing libretro core symbol");
    }
    return result;
}

// Aow Monika: nạp file lõi vào bộ nhớ từ luồng khác trong lúc màn chơi còn đang dựng khung hình.
// Khóa giữ suốt lúc nạp, nên open() tới sớm thì chờ nốt phần còn lại chứ không nạp lần hai.
static std::mutex preloadLock;
static void* preloaded = nullptr;
static std::string preloadedPath;

void Core::preload(const std::string& soCorePath) {
    std::lock_guard<std::mutex> lock(preloadLock);
    if (preloaded && preloadedPath == soCorePath) return;
    if (preloaded) dlclose(preloaded); // đoán nhầm lõi lúc chờ: bỏ lõi cũ, nạp lõi sắp chơi
    preloaded = nullptr;
    if (void* inUse = dlopen(soCorePath.c_str(), RTLD_NOLOAD | RTLD_LAZY)) { // tới muộn: open() đã nạp xong
        dlclose(inUse);
        return;
    }
    preloaded = dlopen(soCorePath.c_str(), RTLD_LOCAL | RTLD_LAZY);
    preloadedPath = soCorePath;
}

void Core::open(const std::string& soCorePath) {
    {
        std::lock_guard<std::mutex> lock(preloadLock);
        libHandle = dlopen(soCorePath.c_str(), RTLD_LOCAL | RTLD_LAZY);
        // Trả lại lượt giữ của preload(): lúc đóng lõi, dlclose() phải gỡ hẳn lõi như trước.
        if (preloaded) dlclose(preloaded);
        preloaded = nullptr;
    }
    if (!libHandle) {
        LOGE("Cannot dlopen library, closing");
        throw std::runtime_error("Cannot dlopen library");
    }
    // Aow Monika: mốc "dlopen-done" = danh sách thread TRƯỚC khi lõi tạo thread nào.
    // Dùng làm mốc gốc để so với danh sách thread lúc dlclose (xem diag.h).
    diag::setCore(soCorePath, libHandle);
    diag::mark("dlopen-done");
    retro_cheat_reset = (void (*)()) get_symbol(libHandle, "retro_cheat_reset");
    retro_cheat_set = (void (*)(unsigned, bool, const char*)) get_symbol(libHandle, "retro_cheat_set");
    retro_init = (void (*)()) get_symbol(libHandle, "retro_init");
    retro_deinit = (void (*)()) get_symbol(libHandle, "retro_deinit");
    retro_api_version = (unsigned (*)()) get_symbol(libHandle, "retro_api_version");
    retro_get_system_info = (void (*)(struct retro_system_info*)) get_symbol(libHandle, "retro_get_system_info");
    retro_get_system_av_info = (void (*)(struct retro_system_av_info*)) get_symbol(libHandle, "retro_get_system_av_info");
    retro_set_controller_port_device = (void (*)(unsigned, unsigned)) get_symbol(libHandle, "retro_set_controller_port_device");
    retro_reset = (void (*)()) get_symbol(libHandle, "retro_reset");
    retro_run = (void (*)()) get_symbol(libHandle, "retro_run");
    retro_serialize_size = (size_t (*)()) get_symbol(libHandle, "retro_serialize_size");
    retro_serialize = (bool (*)(void*, size_t)) get_symbol(libHandle, "retro_serialize");
    retro_unserialize = (bool (*)(const void*, size_t)) get_symbol(libHandle, "retro_unserialize");
    retro_get_memory_size = (size_t (*)(unsigned)) get_symbol(libHandle, "retro_get_memory_size");
    retro_get_memory_data = (void* (*)(unsigned)) get_symbol(libHandle, "retro_get_memory_data");
    retro_load_game = (bool (*)(const struct retro_game_info*)) get_symbol(libHandle, "retro_load_game");
    retro_unload_game = (void (*)()) get_symbol(libHandle, "retro_unload_game");
    retro_set_video_refresh = (void (*)(retro_video_refresh_t)) get_symbol(libHandle, "retro_set_video_refresh");
    retro_set_environment = (void (*)(retro_environment_t)) get_symbol(libHandle, "retro_set_environment");
    retro_set_audio_sample = (void (*)(retro_audio_sample_t)) get_symbol(libHandle, "retro_set_audio_sample");
    retro_set_audio_sample_batch = (void (*)(retro_audio_sample_batch_t)) get_symbol(libHandle, "retro_set_audio_sample_batch");
    retro_set_input_poll = (void (*)(retro_input_poll_t)) get_symbol(libHandle, "retro_set_input_poll");
    retro_set_input_state = (void (*)(retro_input_state_t)) get_symbol(libHandle, "retro_set_input_state");
}

void Core::close() {
    if (libHandle) {
        // Aow Monika: đo cửa sổ unload. Nếu thread nền của lõi còn sống ở đây,
        // dlclose() munmap segment ⇒ thread đó nhảy vào mã đã unmap (xem diag.h).
        diag::mark("dlclose-before");
        dlclose(libHandle);
        diag::mark("dlclose-done");
        libHandle = nullptr;
    }
}

Core::~Core() {
    close();
}

} //namespace libretrodroid
