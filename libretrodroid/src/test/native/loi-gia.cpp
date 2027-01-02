// Lõi libretro giả: làm đúng những gì CoreControl bảo, ghi lại những gì frontend trả lời.
#include <chrono>
#include <cstring>
#include <fstream>
#include <sys/mman.h>
#include <string>
#include <vector>

#include "gia.h"
#include "libretro.h"

using gia::CoreControl;
static CoreControl& c() { return *gia::monika_core_control(); }

static retro_environment_t env;
static retro_video_refresh_t video;
static retro_audio_sample_t audioOne;
static retro_audio_sample_batch_t audioBatch;
static std::vector<uint16_t> frame;
static std::vector<uint8_t> rom;
static uint8_t sram[64];

static void onBufferStatus(bool active, unsigned occupancy, bool underrun) {
    c().statusCalls++;
    c().lastActive = active;
    c().lastOccupancy = occupancy;
    c().lastUnderrun = underrun;
}

static long anonKb() {
    std::ifstream f("/proc/self/status");
    for (std::string line; std::getline(f, line);) if (line.rfind("RssAnon:", 0) == 0) return std::stol(line.substr(8));
    return 0;
}

extern "C" {
void retro_set_environment(retro_environment_t cb) { env = cb; }
void retro_set_video_refresh(retro_video_refresh_t cb) { video = cb; }
void retro_set_audio_sample(retro_audio_sample_t cb) { audioOne = cb; }
void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb) { audioBatch = cb; }
void retro_set_input_poll(retro_input_poll_t) {}
void retro_set_input_state(retro_input_state_t) {}
void retro_init() {}
void retro_deinit() {}
unsigned retro_api_version() { return RETRO_API_VERSION; }
void retro_get_system_info(retro_system_info* info) { *info = {}; info->library_name = "gia"; info->library_version = "1"; info->need_fullpath = c().needFullpath; }
void retro_get_system_av_info(retro_system_av_info* info) {
    *info = {};
    info->geometry = { c().width, c().height, 1024, 1024, 0 };
    info->timing = { c().fps, c().sampleRate };
}
void retro_set_controller_port_device(unsigned, unsigned) {}
static void keepCopies(const uint8_t* data, size_t size) {
    for (int i = 0; i < 2; i++) {
        uint8_t* fresh = (uint8_t*) mmap(nullptr, size * (i + 1), PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        memcpy(fresh, data, size);
        if (i == 1) memset(fresh + 0x4000, 0xAB, 0x800); // vùng bảo mật giải mã tại chỗ
        if (c().kept[i]) munmap(c().kept[i], size * (i + 1));
        c().kept[i] = fresh;
    }
}
void retro_reset() { if (c().keepRomCopies) keepCopies(std::vector<uint8_t>(c().kept[0], c().kept[0] + c().loadedSize).data(), c().loadedSize); }
bool retro_load_game(const retro_game_info* game) {
    if (c().hw) {
        static retro_hw_render_callback hw;
        hw = {};
        hw.context_type = RETRO_HW_CONTEXT_OPENGLES3;
        hw.context_reset = [] {};
        hw.context_destroy = [] {};
        hw.depth = true;
        env(RETRO_ENVIRONMENT_SET_HW_RENDER, &hw);
    }
    if (c().wantBufferStatus) {
        retro_audio_buffer_status_callback cb { onBufferStatus };
        c().bufferStatusAccepted = env(RETRO_ENVIRONMENT_SET_AUDIO_BUFFER_STATUS_CALLBACK, &cb);
    }
    c().loadedSize = game->size;
    if (game->data && c().keepRomCopies) {
        keepCopies((const uint8_t*) game->data, game->size);
    } else if (game->data) {
        // Như melonDS DS, mGBA…: lõi giữ bản sao riêng.
        rom.assign((const uint8_t*) game->data, (const uint8_t*) game->data + game->size);
        uint64_t sum = 0;
        for (uint8_t b : rom) sum = sum * 31 + b;
        c().loadedSum = sum;
        c().loadAnonKb = anonKb();
    }
    return true;
}
bool retro_load_game_special(unsigned, const retro_game_info*, size_t) { return false; }
void retro_unload_game() {
    rom.clear(); rom.shrink_to_fit();
    for (int i = 0; i < 2; i++) if (c().kept[i]) { munmap(c().kept[i], c().loadedSize * (i + 1)); c().kept[i] = nullptr; }
}
void retro_run() {
    auto& k = c();
    k.runs++;
    if (k.newSampleRate || k.newFps) {
        if (k.newSampleRate) k.sampleRate = k.newSampleRate;
        if (k.newFps) k.fps = k.newFps;
        k.newSampleRate = k.newFps = 0;
        retro_system_av_info info;
        retro_get_system_av_info(&info);
        env(RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO, &info);
    }
    if (k.geometryEvery && k.runs % k.geometryEvery == 0) {
        k.width = k.width == 256 ? 320 : 256;
        retro_game_geometry g { k.width, k.height, 1024, 1024, 0 };
        env(RETRO_ENVIRONMENT_SET_GEOMETRY, &g);
    }
    if (k.minimumLatencyMs) {
        k.latencyAccepted = env(RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY, &k.minimumLatencyMs);
        k.minimumLatencyMs = 0;
    }
    int enable = 3;
    env(RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE, &enable);
    if (k.ignoreVideoEnable) enable = 3;
    if (k.dupeEvery && k.runs % k.dupeEvery) {
        video(nullptr, k.width, k.height, k.width * 2);
    } else if (enable & 1) {
        if (k.workUs) { auto end = std::chrono::steady_clock::now() + std::chrono::microseconds(k.workUs); while (std::chrono::steady_clock::now() < end) {} }
        k.rendered++;
        frame.assign(k.width * k.height, (uint16_t) (k.runs / k.samePictureEvery));
        video(k.hw ? RETRO_HW_FRAME_BUFFER_VALID : frame.data(), k.width, k.height, k.hw ? 0 : k.width * 2);
    } else {
        k.hiddenRuns++;
        video(nullptr, k.width, k.height, k.width * 2);
    }
    int samples = (int) (k.sampleRate / k.fps);
    std::vector<int16_t> sound(samples * 2, 1000);
    if (k.singleSamples) for (int i = 0; i < samples; i++) audioOne(1000, 1000);
    else audioBatch(sound.data(), samples);
}
size_t retro_serialize_size() { return 16; }
bool retro_serialize(void* d, size_t n) { memset(d, 1, n); return true; }
bool retro_unserialize(const void*, size_t) { return true; }
void retro_cheat_reset() {}
void retro_cheat_set(unsigned, bool, const char*) {}
unsigned retro_get_region() { return 0; }
void* retro_get_memory_data(unsigned id) { return id == RETRO_MEMORY_SAVE_RAM ? sram : nullptr; }
size_t retro_get_memory_size(unsigned id) { return id == RETRO_MEMORY_SAVE_RAM ? sizeof(sram) : 0; }
}
