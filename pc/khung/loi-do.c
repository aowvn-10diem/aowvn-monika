/*
 * Lõi libretro dùng để ĐO khung chơi, không phải máy giả lập (pc/dong-goi/do-toc-do.py). Tệp "game" là một dòng chữ:
 *   <rộng> <cao> <16|32 bit> <hình mỗi giây> <kiểu: dong = hình nào cũng khác, tinh = hình đứng yên>
 * Nền là vân màu trượt; ô giữa màu đỏ, giữ nút A thì xanh lá, để đo từ lúc bấm phím tới lúc màn hình đổi. Tiếng là một nốt 440 Hz.
 * GPLv3, AowVN.
 */
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "libretro.h"

static retro_environment_t env;
static retro_video_refresh_t video;
static retro_audio_sample_batch_t audio;
static retro_input_poll_t poll_keys;
static retro_input_state_t state;
static unsigned w = 240, h = 160, bits = 16;
static double fps = 60;
static int still;
static uint8_t *pattern, *frame;
static uint32_t turn;
static double phase, owed;

RETRO_API void retro_init(void) {}
RETRO_API void retro_deinit(void) {}
RETRO_API unsigned retro_api_version(void) { return RETRO_API_VERSION; }
RETRO_API void retro_set_environment(retro_environment_t f) { env = f; }
RETRO_API void retro_set_video_refresh(retro_video_refresh_t f) { video = f; }
RETRO_API void retro_set_audio_sample(retro_audio_sample_t f) { (void)f; }
RETRO_API void retro_set_audio_sample_batch(retro_audio_sample_batch_t f) { audio = f; }
RETRO_API void retro_set_input_poll(retro_input_poll_t f) { poll_keys = f; }
RETRO_API void retro_set_input_state(retro_input_state_t f) { state = f; }
RETRO_API void retro_set_controller_port_device(unsigned p, unsigned d) { (void)p; (void)d; }
RETRO_API void retro_get_system_info(struct retro_system_info *i) { *i = (struct retro_system_info){"Loi do", "1", "gba", false, false}; }
RETRO_API void retro_get_system_av_info(struct retro_system_av_info *a) {
  *a = (struct retro_system_av_info){{w, h, w, h, (float)w / h}, {fps, 32768}};
}

RETRO_API bool retro_load_game(const struct retro_game_info *g) {
  char kind[16] = "";
  if (!g || !g->data || sscanf(g->data, "%u %u %u %lf %15s", &w, &h, &bits, &fps, kind) < 4 || w > 4096 || h > 4096) return false;
  still = !strcmp(kind, "tinh");
  enum retro_pixel_format f = bits == 32 ? RETRO_PIXEL_FORMAT_XRGB8888 : RETRO_PIXEL_FORMAT_RGB565;
  env(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &f);
  size_t line = (size_t)w * bits / 8;
  pattern = malloc(line * (h + 256));
  frame = malloc(line * h);
  for (unsigned y = 0; y < h + 256; y++) for (unsigned x = 0; x < w; x++) {
    uint32_t v = (x * 3 ^ y * 5) & 255;
    if (bits == 32) ((uint32_t *)pattern)[(size_t)y * w + x] = v << 16 | (x + y & 255) << 8 | (y & 255);
    else ((uint16_t *)pattern)[(size_t)y * w + x] = v >> 3 << 11 | (x + y & 255) >> 2 << 5 | (y & 255) >> 3;
  }
  return true;
}
RETRO_API void retro_unload_game(void) { free(pattern); free(frame); }

RETRO_API void retro_run(void) {
  poll_keys();
  int down = state(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_A);
  size_t line = (size_t)w * bits / 8;
  if (!still) turn++;
  memcpy(frame, pattern + (turn & 255) * line, line * h);
  for (unsigned y = h / 3; y < h * 2 / 3; y++) for (unsigned x = w / 3; x < w * 2 / 3; x++) {
    if (bits == 32) ((uint32_t *)frame)[(size_t)y * w + x] = down ? 0x00FF00 : 0xFF0000;
    else ((uint16_t *)frame)[(size_t)y * w + x] = down ? 0x07E0 : 0xF800;
  }
  video(frame, w, h, line);
  static int16_t tone[2 * 4096];
  owed += 32768 / fps;
  size_t n = owed > 4096 ? 4096 : (size_t)owed;
  owed -= n;
  for (size_t i = 0; i < n; i++) { tone[2 * i] = tone[2 * i + 1] = (int16_t)(sin(phase) * 6000); phase = fmod(phase + 2 * 3.14159265358979 * 440 / 32768, 2 * 3.14159265358979); }
  audio(tone, n);
}

RETRO_API void retro_reset(void) { turn = 0; }
RETRO_API size_t retro_serialize_size(void) { return 4; }
RETRO_API bool retro_serialize(void *d, size_t n) { if (n < 4) return false; memcpy(d, &turn, 4); return true; }
RETRO_API bool retro_unserialize(const void *d, size_t n) { if (n < 4) return false; memcpy(&turn, d, 4); return true; }
RETRO_API void retro_cheat_reset(void) {}
RETRO_API void retro_cheat_set(unsigned i, bool on, const char *c) { (void)i; (void)on; (void)c; }
RETRO_API unsigned retro_get_region(void) { return RETRO_REGION_NTSC; }
RETRO_API bool retro_load_game_special(unsigned t, const struct retro_game_info *i, size_t n) { (void)t; (void)i; (void)n; return false; }
RETRO_API void *retro_get_memory_data(unsigned id) { (void)id; return NULL; }
RETRO_API size_t retro_get_memory_size(unsigned id) { (void)id; return 0; }
