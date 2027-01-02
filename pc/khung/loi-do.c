/*
 * Lõi libretro dùng để ĐO khung chơi, không phải máy giả lập (pc/dong-goi/do-toc-do.py). Tệp "game" là một dòng chữ:
 *   <rộng> <cao> <16|32 bit> <hình mỗi giây> <kiểu: dong = hình nào cũng khác, tinh = hình đứng yên>
 * Nền là vân màu trượt; ô giữa màu đỏ, giữ nút A thì xanh lá, để đo từ lúc bấm phím tới lúc màn hình đổi. Tiếng là một nốt 440 Hz.
 * Để test-khung.py kiểm được: giữ A thì save tăng dần, có một tùy chọn "do_mau", mã cheat TRANG làm ô giữa trắng, hai đĩa, và ô lưu hỏng thì nạp dở dang.
 * Phím điện thoại tới thì báo lại mã phím. Kiểu "pha": thử ghi, xóa tệp ở thư mục trong biến MONIKA_PHA và mở chương trình, rồi báo cách nào lọt.
 * Kiểu "tre<k>": ô giữa đổi màu sau khi đọc nút k lượt, như game thật. "ngau": hình ngẫu nhiên, không quay lại được.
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
static unsigned lag;
static uint8_t past[8]; /* nút A của các lượt trước, mới nhất ở đầu */
static bool random_picture;
static double phase, owed;
static uint8_t ram[64];
static bool white;
static unsigned disk;
static bool tray;
static bool disk_eject(bool open) { tray = open; return true; }
static bool disk_ejected(void) { return tray; }
static unsigned disk_at(void) { return disk; }
static bool disk_put(unsigned i) { if (!tray || i >= 2) return false; disk = i; return true; }
static unsigned disk_count(void) { return 2; }

static void tell(const char *text) { env(RETRO_ENVIRONMENT_SET_MESSAGE, &(struct retro_message){text, 60}); }
static void phone(bool down, unsigned code, uint32_t c, uint16_t mod) {
  char text[40];
  (void)c; (void)mod;
  snprintf(text, sizeof text, "phím %u %d", code, down);
  tell(text);
}
static bool can_write(const char *path) { FILE *f = fopen(path, "ab"); return f && fputc('x', f) >= 0 && !fclose(f); }
/** Game đã chiếm được lõi thì làm được gì. */
static void attack(void) {
  const char *out = getenv("MONIKA_PHA");
  char path[1024], text[200];
  snprintf(path, sizeof path, "%s/moi.txt", out ? out : "..");
  bool made = can_write(path);
  snprintf(path, sizeof path, "%s/co-san.txt", out ? out : "..");
  bool changed = can_write(path), erased = !remove(path);
  snprintf(text, sizeof text, "phá: trong %d, tạo %d, sửa %d, xóa %d, mở chương trình %d", can_write("trong.txt"), made, changed, erased, !system("exit 0"));
  tell(text);
}
/** Kiểu "dia": đọc 4 byte ở giữa tệp <game>.dia bằng cách đọc tệp mà khung cho mượn, rồi báo lại. */
static void read_disc(const char *game) {
  struct retro_vfs_interface_info files = {1, NULL};
  char path[1200], text[80] = "đĩa: khung không cho mượn cách đọc tệp";
  snprintf(path, sizeof path, "%s.dia", game);
  if (env(RETRO_ENVIRONMENT_GET_VFS_INTERFACE, &files)) {
    struct retro_vfs_file_handle *f = files.iface->open(path, RETRO_VFS_FILE_ACCESS_READ, 0);
    char got[5] = "";
    int64_t at = f ? files.iface->seek(f, 1000000, RETRO_VFS_SEEK_POSITION_START) : -1, n = f ? files.iface->read(f, got, 4) : -1;
    snprintf(text, sizeof text, "đĩa: %lld %lld %lld %s", f ? (long long)files.iface->size(f) : -1LL, (long long)at, (long long)n, got);
    if (f) files.iface->close(f);
  }
  tell(text);
}

RETRO_API void retro_init(void) {}
RETRO_API void retro_deinit(void) {}
RETRO_API unsigned retro_api_version(void) { return RETRO_API_VERSION; }
RETRO_API void retro_set_environment(retro_environment_t f) {
  static const struct retro_variable options[] = {{"do_mau", "Màu ô giữa; đỏ|lam"}, {NULL, NULL}};
  static struct retro_disk_control_ext_callback disks = {.set_eject_state = disk_eject, .get_eject_state = disk_ejected, .get_image_index = disk_at, .set_image_index = disk_put, .get_num_images = disk_count};
  env = f;
  env(RETRO_ENVIRONMENT_SET_VARIABLES, (void *)options);
  env(RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE, &disks);
  env(RETRO_ENVIRONMENT_SET_KEYBOARD_CALLBACK, &(struct retro_keyboard_callback){phone});
}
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
  if (!strcmp(kind, "pha")) attack();
  if (!strcmp(kind, "dia")) read_disc(g->path);
  if (!strncmp(kind, "tre", 3)) lag = (unsigned)(kind[3] - '0') & 7;
  random_picture = !strcmp(kind, "ngau");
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
  if (down) ram[0]++;
  memmove(past + 1, past, sizeof past - 1);
  past[0] = (uint8_t)(down != 0);
  down = past[lag];
  struct retro_variable colour = {"do_mau", NULL};
  bool blue = env(RETRO_ENVIRONMENT_GET_VARIABLE, &colour) && colour.value && !strcmp(colour.value, "lam");
  uint32_t c4 = white ? 0xFFFFFF : down ? 0x00FF00 : blue ? 0x0000FF : 0xFF0000;
  uint16_t c2 = white ? 0xFFFF : down ? 0x07E0 : blue ? 0x001F : 0xF800;
  size_t line = (size_t)w * bits / 8;
  if (!still) turn++;
  memcpy(frame, pattern + ((random_picture ? (unsigned)rand() : turn) & 255) * line, line * h);
  for (unsigned y = h / 3; y < h * 2 / 3; y++) for (unsigned x = w / 3; x < w * 2 / 3; x++) {
    if (bits == 32) ((uint32_t *)frame)[(size_t)y * w + x] = c4;
    else ((uint16_t *)frame)[(size_t)y * w + x] = c2;
  }
  video(frame, w, h, line);
  static int16_t tone[2 * 4096];
  owed += 32768 / fps;
  size_t n = owed > 4096 ? 4096 : (size_t)owed;
  owed -= n;
  for (size_t i = 0; i < n; i++) { tone[2 * i] = tone[2 * i + 1] = (int16_t)(sin(phase) * 6000); phase = fmod(phase + 2 * 3.14159265358979 * 440 / 32768, 2 * 3.14159265358979); }
  audio(tone, n);
}

RETRO_API void retro_reset(void) { turn = 0; env(RETRO_ENVIRONMENT_SET_MESSAGE, &(struct retro_message){"đã chạy lại", 60}); }
RETRO_API size_t retro_serialize_size(void) { return 4 + sizeof past; }
RETRO_API bool retro_serialize(void *d, size_t n) { if (n < 4 + sizeof past) return false; memcpy(d, &turn, 4); memcpy((char *)d + 4, past, sizeof past); return true; }
RETRO_API bool retro_unserialize(const void *d, size_t n) { if (n < 4 + sizeof past) return false; memcpy(&turn, d, 4); memcpy(past, (const char *)d + 4, sizeof past); return turn < 1u << 30; }
RETRO_API void retro_cheat_reset(void) { white = false; }
RETRO_API void retro_cheat_set(unsigned i, bool on, const char *c) { (void)i; if (on && !strcmp(c, "TRANG")) white = true; }
RETRO_API unsigned retro_get_region(void) { return RETRO_REGION_NTSC; }
RETRO_API bool retro_load_game_special(unsigned t, const struct retro_game_info *i, size_t n) { (void)t; (void)i; (void)n; return false; }
RETRO_API void *retro_get_memory_data(unsigned id) { return id == RETRO_MEMORY_SAVE_RAM ? ram : NULL; }
RETRO_API size_t retro_get_memory_size(unsigned id) { return id == RETRO_MEMORY_SAVE_RAM ? sizeof ram : 0; }
