/*
 * monika-khung: chạy một lõi libretro không có cửa sổ, để hình game hiện ngay trong cửa sổ Monika PC (V217).
 *
 * Monika mở tiến trình này rồi nói chuyện qua stdin và stdout. Mỗi gói: 1 byte loại, 4 byte độ dài (little-endian), rồi dữ liệu.
 *   Monika gửi: O mở game (các dòng khóa=giá trị), I phím và chuột, P dừng, S tốc độ, V âm lượng, s lưu, l tải, r chơi lại,
 *               c mã cheat, n đổi tùy chọn lõi, d đổi đĩa, h không đọc được vùng nhớ chung, K phím điện thoại của game Java, q thoát.
 *   Trả về:     R đã mở, F khung hình, S dữ liệu save nhanh, O các tùy chọn lõi, E việc xảy ra (chữ).
 * Mở game với "chung=1" thì hình không đi qua ống: M cho tên vùng nhớ chung, rồi H báo có hình mới trong đó (xem phần "Vùng nhớ chung").
 * Mở với "rao=<thư mục>" thì từ lúc nạp game, tiến trình chỉ còn ghi được vào thư mục đó (xem phần "Hàng rào").
 * Lõi hỏng thì chỉ tiến trình này chết, Monika vẫn còn. Monika tắt thì stdin đóng, ở đây ghi save rồi thoát.
 *
 * Âm thanh và tay cầm dùng SDL2 (tệp SDL2.dll đi cùng gói RetroArch), nạp lúc chạy: thiếu thì vẫn chơi được bằng bàn phím, không có tiếng.
 * GPLv3, AowVN.
 */
#ifndef _WIN32
#define _GNU_SOURCE
#endif
#include <pthread.h>
#include <math.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#ifdef _WIN32
#define COBJMACROS
#include <windows.h>
#include <d3d11.h>
#include <d3dcompiler.h>
#include <dwmapi.h>
#include <fcntl.h>
#include <io.h>
#include <mmsystem.h>
#else
#include <dlfcn.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

#include "libretro.h"

/** Hết bộ nhớ thì thoát ngay, có ghi lý do: chạy tiếp chỉ hỏng ở chỗ khó tìm hơn. */
static void *have(void *memory) {
  if (memory) return memory;
  fputs("[khung] máy hết bộ nhớ\n", stderr);
  exit(5);
}
static char *copy_text(const char *s) { return have(strdup(s)); }
/** [v] nhưng không vượt [most] về cả hai phía. */
static double within(double v, double most) { return v > most ? most : v < -most ? -most : v; }

/* ---- Hệ điều hành ---- */

#ifdef _WIN32
static wchar_t *wide(const char *s) {
  int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, NULL, 0);
  wchar_t *w = have(malloc(n * sizeof(wchar_t)));
  MultiByteToWideChar(CP_UTF8, 0, s, -1, w, n);
  return w;
}
static FILE *open_file(const char *path, const char *mode) {
  wchar_t *p = wide(path), *m = wide(mode);
  FILE *f = _wfopen(p, m);
  free(p); free(m);
  return f;
}
static bool replace_file(const char *from, const char *to) {
  wchar_t *a = wide(from), *b = wide(to);
  bool ok = MoveFileExW(a, b, MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH);
  free(a); free(b);
  return ok;
}
static bool file_there(const char *path) {
  wchar_t *p = wide(path);
  DWORD kind = GetFileAttributesW(p);
  free(p);
  return kind != INVALID_FILE_ATTRIBUTES;
}
static void remove_file(const char *path) { wchar_t *p = wide(path); DeleteFileW(p); free(p); }
static void *open_lib(const char *path) {
  wchar_t *p = wide(path);
  /* Lõi tìm thư viện phụ cạnh chính nó, rồi ở thư mục RetroArch (SetDllDirectory). */
  HMODULE h = LoadLibraryExW(p, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
  if (!h) fprintf(stderr, "[khung] không nạp được %s: lỗi %lu\n", path, GetLastError());
  free(p);
  return h;
}
static void *symbol(void *lib, const char *name) { return (void *)GetProcAddress(lib, name); }
static double now(void) {
  static LARGE_INTEGER f;
  LARGE_INTEGER t;
  if (!f.QuadPart) QueryPerformanceFrequency(&f);
  QueryPerformanceCounter(&t);
  return (double)t.QuadPart / f.QuadPart;
}
static void nap(double left) {
  static __thread HANDLE timer;
  static __thread bool tried;
  if (!tried) {
    tried = true;
    timer = CreateWaitableTimerExW(NULL, NULL, 2 /* HIGH_RESOLUTION, Windows 10 1803 */, TIMER_ALL_ACCESS);
    if (!timer) timeBeginPeriod(1);
  }
  /* Không quay vòng chờ cho đúng từng phần nghìn giây: hình đằng nào cũng đợi nhịp của màn, mà quay thì tốn CPU suốt ván. */
  if (left <= 0) return;
  if (timer) {
    LARGE_INTEGER due = {.QuadPart = -(LONGLONG)(left * 1e7)};
    SetWaitableTimer(timer, &due, 0, NULL, NULL, FALSE);
    WaitForSingleObject(timer, 1000);
  } else Sleep((DWORD)(left * 1000 + 0.5));
}
#else
static FILE *open_file(const char *path, const char *mode) { return fopen(path, mode); }
static bool replace_file(const char *from, const char *to) { return rename(from, to) == 0; }
static bool file_there(const char *path) { return access(path, F_OK) == 0; }
static void remove_file(const char *path) { remove(path); }
static void *open_lib(const char *path) {
  void *h = dlopen(path, RTLD_NOW | RTLD_LOCAL);
  if (!h) fprintf(stderr, "[khung] %s\n", dlerror());
  return h;
}
static void *symbol(void *lib, const char *name) { return dlsym(lib, name); }
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
static void nap(double left) {
  if (left > 0) { struct timespec t = {(time_t)left, (long)((left - (time_t)left) * 1e9)}; nanosleep(&t, NULL); }
}
#endif

/* ---- Nhịp của màn hình ----
 * Game 59,73 hình mỗi giây trên màn 60 Hz mà chạy theo đồng hồ riêng thì cứ vài giây lại có một quãng hình lặp, hình rơi. Nên khi hai nhịp gần bằng
 * nhau (hoặc màn nhanh gấp chẵn lần), game chạy đúng nhịp màn, và mỗi lượt bắt đầu ở cùng một chỗ trong nhịp; tiếng thì đổi nhịp lấy mẫu theo.
 */
#ifdef _WIN32
/** Lần màn vẽ gần đây và độ dài một nhịp, theo giây của now(). Nhiều màn hình thì không biết cửa sổ ở màn nào nên thôi. */
static bool screen_beat(double *at, double *period) {
  static HRESULT (WINAPI *timing)(HWND, DWM_TIMING_INFO *);
  static bool tried;
  if (!tried) { tried = true; HMODULE d = LoadLibraryExW(L"dwmapi.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32); void *f = d ? (void *)GetProcAddress(d, "DwmGetCompositionTimingInfo") : NULL; memcpy(&timing, &f, sizeof f); }
  DWM_TIMING_INFO t = {.cbSize = sizeof t};
  LARGE_INTEGER f;
  if (!timing || GetSystemMetrics(SM_CMONITORS) != 1 || FAILED(timing(NULL, &t)) || !t.qpcRefreshPeriod || !t.qpcVBlank) return false;
  QueryPerformanceFrequency(&f);
  *at = (double)t.qpcVBlank / f.QuadPart;
  *period = (double)t.qpcRefreshPeriod / f.QuadPart;
  return *period > 0.002 && *period < 0.05;
}
#else
/** Chỉ để thử: biến môi trường đóng giả một màn hình. */
static bool screen_beat(double *at, double *period) {
  const char *hz = getenv("MONIKA_MAN_GIA");
  if (!hz) return false;
  *period = 1 / atof(hz);
  *at = floor(now() / *period) * *period;
  return true;
}
#endif

static uint8_t *read_file(const char *path, size_t *size) {
  FILE *f = open_file(path, "rb");
  if (!f) return NULL;
  fseek(f, 0, SEEK_END);
  long n = ftell(f);
  rewind(f);
  uint8_t *d = n >= 0 ? malloc((size_t)n + 1) : NULL;
  if (d && fread(d, 1, n, f) != (size_t)n) { free(d); d = NULL; }
  fclose(f);
  if (d) { d[n] = 0; *size = n; }
  return d;
}

/**
 * Ruột tệp game để đưa cho lõi. Game lớn thì nhờ hệ điều hành ánh xạ thẳng từ đĩa: khỏi xin một vùng nhớ bằng cả tệp rồi chép vào. Ánh xạ kiểu
 * riêng, nên lõi có lỡ sửa vùng này thì tệp trên đĩa vẫn nguyên.
 */
#define MAP_FROM (1 << 20)
typedef struct { void *data; size_t size; bool mapped; } Content;
static Content content_open(const char *path) {
  Content c = {0};
#ifdef _WIN32
  wchar_t *name = wide(path);
  HANDLE file = CreateFileW(name, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, FILE_FLAG_SEQUENTIAL_SCAN, NULL);
  free(name);
  LARGE_INTEGER size = {0};
  HANDLE map = file != INVALID_HANDLE_VALUE && GetFileSizeEx(file, &size) && size.QuadPart >= MAP_FROM ? CreateFileMappingW(file, NULL, PAGE_WRITECOPY, 0, 0, NULL) : NULL;
  if (map) { c.data = MapViewOfFile(map, FILE_MAP_COPY, 0, 0, 0); c.size = (size_t)size.QuadPart; CloseHandle(map); }
  if (file != INVALID_HANDLE_VALUE) CloseHandle(file);
#else
  int file = open(path, O_RDONLY);
  struct stat info;
  if (file >= 0 && !fstat(file, &info) && info.st_size >= MAP_FROM) {
    void *at = mmap(NULL, info.st_size, PROT_READ | PROT_WRITE, MAP_PRIVATE, file, 0);
    if (at != MAP_FAILED) c = (Content){at, info.st_size, false};
  }
  if (file >= 0) close(file);
#endif
  c.mapped = c.data != NULL;
  if (!c.mapped) c.data = read_file(path, &c.size);
  return c;
}
static void content_close(Content *c) {
  if (!c->mapped) free(c->data);
#ifdef _WIN32
  else UnmapViewOfFile(c->data);
#else
  else munmap(c->data, c->size);
#endif
  *c = (Content){0};
}

/** Ghi ra tệp tạm rồi đổi tên: tắt máy giữa chừng thì save cũ vẫn còn. */
static bool write_file(const char *path, const void *data, size_t size) {
  char temp[4096];
  snprintf(temp, sizeof temp, "%s.tam", path);
  FILE *f = open_file(temp, "wb");
  if (!f) return false;
  bool ok = fwrite(data, 1, size, f) == size;
  ok = fflush(f) == 0 && ok;
#ifdef _WIN32
  ok = _commit(_fileno(f)) == 0 && ok; /* đĩa đầy hay ổ rời vừa rút có khi tới bước này mới biết */
#else
  ok = fsync(fileno(f)) == 0 && ok;
#endif
  ok = fclose(f) == 0 && ok;
  ok = ok && replace_file(temp, path);
  if (!ok) remove_file(temp);
  return ok;
}

/* ---- Gửi về Monika: một luồng riêng, để lõi không phải chờ giao diện. Khung hình cũ chưa kịp gửi thì bỏ. ---- */

typedef struct Packet { struct Packet *next; uint32_t size; uint8_t type; uint8_t data[]; } Packet;
static pthread_mutex_t out_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t out_wake = PTHREAD_COND_INITIALIZER;
static Packet *out_first, *out_last;
static uint8_t *frame_wait, *frame_send;
static size_t frame_wait_size, frame_wait_cap, frame_send_cap;
static bool out_closed, out_done;

static void put(const void *data, size_t size) {
  const uint8_t *p = data;
  while (size) {
    size_t n = fwrite(p, 1, size, stdout);
    if (!n) { clearerr(stdout); out_done = true; return; }
    p += n; size -= n;
  }
}
static void put_packet(uint8_t type, const void *data, uint32_t size) {
  if (out_done) return;
  uint8_t head[5] = {type, size & 255, size >> 8 & 255, size >> 16 & 255, size >> 24};
  put(head, 5);
  put(data, size);
  fflush(stdout);
}
static void *writer(void *unused) {
  (void)unused;
  pthread_mutex_lock(&out_lock);
  for (;;) {
    while (!out_first && !frame_wait_size && !out_closed) pthread_cond_wait(&out_wake, &out_lock);
    if (out_first) {
      Packet *p = out_first;
      if (!(out_first = p->next)) out_last = NULL;
      pthread_mutex_unlock(&out_lock);
      put_packet(p->type, p->data, p->size);
      free(p);
      pthread_mutex_lock(&out_lock);
    } else if (frame_wait_size) {
      uint8_t *d = frame_wait; size_t n = frame_wait_size, c = frame_wait_cap;
      frame_wait = frame_send; frame_wait_cap = frame_send_cap; frame_wait_size = 0;
      frame_send = d; frame_send_cap = c;
      pthread_mutex_unlock(&out_lock);
      put_packet('F', d, (uint32_t)n);
      pthread_mutex_lock(&out_lock);
    } else break;
  }
  pthread_mutex_unlock(&out_lock);
  return NULL;
}
static void send_data(uint8_t type, const void *data, size_t size) {
  Packet *p = have(malloc(sizeof *p + size));
  p->next = NULL; p->type = type; p->size = (uint32_t)size;
  if (size) memcpy(p->data, data, size);
  pthread_mutex_lock(&out_lock);
  if (out_last) out_last->next = p; else out_first = p;
  out_last = p;
  pthread_cond_signal(&out_wake);
  pthread_mutex_unlock(&out_lock);
}
static void event(const char *fmt, ...) {
  char text[2048];
  va_list a;
  va_start(a, fmt);
  vsnprintf(text, sizeof text, fmt, a);
  va_end(a);
  send_data('E', text, strlen(text));
}

/* ---- Lệnh từ Monika ---- */

typedef struct Command { struct Command *next; uint32_t size; uint8_t type; uint8_t data[]; } Command;
static pthread_mutex_t in_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t in_wake = PTHREAD_COND_INITIALIZER;
static Command *in_first, *in_last;
static bool in_closed;
static uint16_t keys, keys_hit; /* đang giữ; đã bấm từ lượt trước, kể cả đã nhả */
static bool focused = true, touching;
static int16_t touch_x, touch_y;

static bool get(void *data, size_t size) { return fread(data, 1, size, stdin) == size; }
static Command *read_command(void) {
  uint8_t head[5];
  if (!get(head, 5)) return NULL;
  uint32_t size = head[1] | head[2] << 8 | head[3] << 16 | (uint32_t)head[4] << 24;
  if (size > 1u << 30) return NULL;
  Command *c = have(malloc(sizeof *c + size + 1));
  c->next = NULL; c->type = head[0]; c->size = size;
  c->data[size] = 0;
  if (size && !get(c->data, size)) { free(c); return NULL; }
  return c;
}
static void *reader(void *unused) {
  (void)unused;
  Command *c;
  while ((c = read_command())) {
    pthread_mutex_lock(&in_lock);
    if (c->type == 'I' && c->size >= 7) {
      keys_hit |= keys = c->data[0] | c->data[1] << 8;
      focused = c->data[2] & 1;
      touching = c->data[2] & 2;
      touch_x = (int16_t)(c->data[3] | c->data[4] << 8);
      touch_y = (int16_t)(c->data[5] | c->data[6] << 8);
      free(c);
    } else {
      if (in_last) in_last->next = c; else in_first = c;
      in_last = c;
      pthread_cond_signal(&in_wake);
    }
    pthread_mutex_unlock(&in_lock);
  }
  pthread_mutex_lock(&in_lock);
  in_closed = true;
  pthread_cond_signal(&in_wake);
  pthread_mutex_unlock(&in_lock);
  return NULL;
}

/** Lúc game dừng: nghỉ tới khi có lệnh, hoặc 16 ms để đọc tay cầm cho menu. */
static void idle(void) {
  struct timespec until;
  clock_gettime(CLOCK_REALTIME, &until);
  if ((until.tv_nsec += 16000000) >= 1000000000) { until.tv_nsec -= 1000000000; until.tv_sec++; }
  pthread_mutex_lock(&in_lock);
  if (!in_first && !in_closed) pthread_cond_timedwait(&in_wake, &in_lock, &until);
  pthread_mutex_unlock(&in_lock);
}

/* ---- Lựa chọn lúc mở và tùy chọn của lõi ---- */

typedef struct { char *key, *value; } Pair;
static Pair *wanted;
static int wanted_count;
static const char *option(const char *key) {
  for (int i = wanted_count; i-- > 0;) if (!strcmp(wanted[i].key, key)) return wanted[i].value;
  return NULL;
}
static void want(char *line) {
  char *eq = strchr(line, '=');
  if (!eq) return;
  *eq = 0;
  wanted = have(realloc(wanted, (wanted_count + 1) * sizeof *wanted));
  wanted[wanted_count].key = copy_text(line);
  wanted[wanted_count++].value = copy_text(eq + 1);
}

/** label và các giá trị để Monika hiện thành danh sách; values là các đoạn "giá trị\x1fchữ hiện" cách nhau bằng \x1e. */
typedef struct { char *key, *label, *values, *value; } Setting;
static Setting *settings;
static int setting_count;
static bool settings_changed;

static bool has_value(const Setting *s, const char *value) {
  size_t n = strlen(value);
  for (const char *p = s->values; *p;) {
    const char *end = strchr(p, '\x1f');
    if (!end) return false;
    if ((size_t)(end - p) == n && !memcmp(p, value, n)) return true;
    p = strchr(end, '\x1e');
    if (!p) return false;
    p++;
  }
  return false;
}
static Setting *setting(const char *key) {
  for (int i = 0; i < setting_count; i++) if (!strcmp(settings[i].key, key)) return &settings[i];
  return NULL;
}
static void add_setting(const char *key, const char *label, char *values, const char *fallback) {
  Setting *s = setting(key);
  if (!s) {
    settings = have(realloc(settings, (setting_count + 1) * sizeof *settings));
    s = &settings[setting_count++];
    memset(s, 0, sizeof *s);
    s->key = copy_text(key);
  } else { free(s->label); free(s->values); }
  s->label = copy_text(label ? label : key);
  s->values = values;
  char name[512];
  snprintf(name, sizeof name, "opt.%s", key);
  const char *mine = s->value ? s->value : option(name);
  char *value = copy_text(mine && has_value(s, mine) ? mine : fallback ? fallback : "");
  free(s->value);
  s->value = value;
}
static char *join_value(char *all, const char *value, const char *label) {
  size_t old = all ? strlen(all) : 0;
  size_t more = strlen(value) + strlen(label ? label : value) + 3;
  all = have(realloc(all, old + more));
  snprintf(all + old, more, "%s%s\x1f%s", old ? "\x1e" : "", value, label ? label : value);
  return all;
}
static void send_settings(void) {
  size_t size = 0;
  for (int i = 0; i < setting_count; i++) size += strlen(settings[i].key) + strlen(settings[i].label) + strlen(settings[i].value) + strlen(settings[i].values) + 4;
  char *text = have(malloc(size + 1)), *p = text;
  for (int i = 0; i < setting_count; i++) p += sprintf(p, "%s\x1d%s\x1d%s\x1d%s\x1c", settings[i].key, settings[i].label, settings[i].value, settings[i].values);
  send_data('O', text, p - text);
  free(text);
}
/** Lõi kiểu cũ ghi "Tên; giá trị 1|giá trị 2". */
static void set_variables(const struct retro_variable *v) {
  for (; v && v->key; v++) {
    const char *semi = v->value ? strchr(v->value, ';') : NULL;
    if (!semi) continue;
    char *label = copy_text(v->value), *list = copy_text(semi + 1 + strspn(semi + 1, " ")), *values = NULL, *first = NULL;
    label[semi - v->value] = 0;
    for (char *t = strtok(list, "|"); t; t = strtok(NULL, "|")) { if (!first) first = t; values = join_value(values, t, NULL); }
    if (values) add_setting(v->key, label, values, first);
    free(label); free(list);
  }
}
static char *values_of(const struct retro_core_option_value *v) {
  char *all = NULL;
  for (int i = 0; i < RETRO_NUM_CORE_OPTION_VALUES_MAX && v[i].value; i++) all = join_value(all, v[i].value, v[i].label);
  return all ? all : copy_text("");
}
static void set_options1(const struct retro_core_option_definition *d) {
  for (; d && d->key; d++) add_setting(d->key, d->desc, values_of(d->values), d->default_value ? d->default_value : d->values[0].value);
}
static void set_options2(const struct retro_core_options_v2 *o) {
  for (const struct retro_core_option_v2_definition *d = o ? o->definitions : NULL; d && d->key; d++)
    add_setting(d->key, d->desc, values_of(d->values), d->default_value ? d->default_value : d->values[0].value);
}

/* ---- Lõi ---- */

static struct {
  void (*init)(void), (*deinit)(void), (*run)(void), (*reset)(void), (*unload_game)(void);
  void (*set_environment)(retro_environment_t);
  void (*set_video_refresh)(retro_video_refresh_t);
  void (*set_audio_sample)(retro_audio_sample_t);
  void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
  void (*set_input_poll)(retro_input_poll_t);
  void (*set_input_state)(retro_input_state_t);
  void (*get_system_info)(struct retro_system_info *);
  void (*get_system_av_info)(struct retro_system_av_info *);
  void (*set_controller_port_device)(unsigned, unsigned);
  bool (*load_game)(const struct retro_game_info *);
  size_t (*serialize_size)(void);
  bool (*serialize)(void *, size_t), (*unserialize)(const void *, size_t);
  void (*cheat_reset)(void), (*cheat_set)(unsigned, bool, const char *);
  void *(*get_memory_data)(unsigned);
  size_t (*get_memory_size)(unsigned);
} core;

static enum retro_pixel_format pixels = RETRO_PIXEL_FORMAT_0RGB1555;
static struct retro_system_av_info av;
static unsigned rotation;
static bool quitting, timing_changed;
static int speed = 1, volume = 100;
static bool last_of_batch = true;
/** Lượt đang chạy để làm gì: cho người chơi xem, chạy lại không hình không tiếng, hay chỉ xem hình có khác không (chay-truoc.h). */
static enum { RUN_SHOWN, RUN_SILENT, RUN_LOOKED } run_kind;
static void look_at(const void *data, unsigned h, size_t pitch, size_t line);
static struct retro_frame_time_callback frame_time;
static struct retro_audio_buffer_status_callback audio_status;
static struct retro_disk_control_ext_callback disks;
static bool has_disks, has_disks_ext;
static struct retro_game_info_ext game_ext;
#ifdef _WIN32
static struct retro_hw_render_callback hw;
static bool has_hw;
#endif
static bool analog_asked;
static retro_keyboard_event_t phone_key; /* lõi chạy game điện thoại nhận phím số qua đường bàn phím */
static long frames;

/* ---- Vùng nhớ chung chứa hình ----
 * Đẩy hình qua ống thì mỗi hình bị chép bốn lần và hai tiến trình phải chờ nhau. Ở đây lõi ghi thẳng vào một trong ba ô, Monika đọc ô khác.
 * Byte 0 tới 3 là số của ô GIỮA, cộng SHARED_NEW khi ô đó chưa ai đọc. Bên ghi xong thì đổi ô của mình lấy ô giữa, bên đọc cũng đổi như vậy,
 * nên không ai chờ ai, không ai đọc ô đang ghi dở, và bên đọc luôn gặp hình mới nhất. Lúc đầu: ghi ô 0, giữa ô 1, đọc ô 2.
 * Mỗi ô: SHARED_HEAD byte (đầu giống gói F) rồi tới điểm ảnh. Các ô bắt đầu từ byte SHARED_HEAD.
 */
#define SHARED_HEAD 64
#define FORMAT_RGBA 3 /* riêng của khung này, tiếp theo ba kiểu của libretro */
#define SHARED_NEW 4
static struct { uint8_t *base; size_t slot, size; uint32_t back, last; bool filled, broken; int made; } shared;
#ifdef _WIN32
static HANDLE shared_map;
#else
static char shared_path[128];
#endif

static void shared_close(void) {
  if (!shared.base) return;
#ifdef _WIN32
  UnmapViewOfFile(shared.base);
  CloseHandle(shared_map);
#else
  munmap(shared.base, shared.size);
  unlink(shared_path);
#endif
  shared.base = NULL;
}
/** Mở vùng mới khi hình lớn hơn vùng đang có. Hỏng thì hình lại đi qua ống như trước. */
static bool shared_ready(size_t pixels_size) {
  if (shared.broken || !option("chung")) return false;
  size_t slot = (SHARED_HEAD + pixels_size + 4095) & ~(size_t)4095;
  if (shared.base && shared.slot >= slot) return true;
  shared_close();
  char name[128];
  size_t size = SHARED_HEAD + 3 * slot;
#ifdef _WIN32
  snprintf(name, sizeof name, "Local\\monika-khung-%lu-%d", GetCurrentProcessId(), ++shared.made);
  wchar_t *w = wide(name);
  shared_map = CreateFileMappingW(INVALID_HANDLE_VALUE, NULL, PAGE_READWRITE, (DWORD)((uint64_t)size >> 32), (DWORD)size, w);
  bool old = GetLastError() == ERROR_ALREADY_EXISTS;
  free(w);
  if (shared_map && !old) shared.base = MapViewOfFile(shared_map, FILE_MAP_ALL_ACCESS, 0, 0, size);
  if (!shared.base && shared_map) CloseHandle(shared_map);
#else
  snprintf(name, sizeof name, "/dev/shm/monika-khung-%d-%d", getpid(), ++shared.made);
  int f = open(name, O_RDWR | O_CREAT | O_EXCL, 0600);
  if (f >= 0 && !ftruncate(f, (off_t)size)) { void *m = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, f, 0); shared.base = m == MAP_FAILED ? NULL : m; }
  if (f >= 0) close(f);
  strcpy(shared_path, name);
#endif
  if (!shared.base) { shared.broken = true; fprintf(stderr, "[khung] không có vùng nhớ chung, hình đi qua ống\n"); return false; }
  shared.slot = slot; shared.size = size; shared.back = 0; shared.filled = false;
  __atomic_store_n((uint32_t *)shared.base, 1, __ATOMIC_SEQ_CST);
  char text[256];
  send_data('M', text, snprintf(text, sizeof text, "%s\n%zu\n%zu", name, size, slot));
  return true;
}
static uint8_t *shared_slot(uint32_t i) { return shared.base + SHARED_HEAD + i * shared.slot; }

/**
 * Chép hình của lõi vào [p]: 12 byte đầu rồi tới điểm ảnh ở [to], luôn 4 byte một điểm. Hình 16 bit đổi sang 32 bit ngay ở đây, gần
 * như không tốn gì, còn để Skia tự đổi lúc vẽ bằng CPU thì chậm gấp hơn 20 lần (đo 240x160 phóng 3,6 lần: 4,7 ms so với 0,17 ms).
 */
static void fill_frame(uint8_t *p, uint8_t *to, const void *data, unsigned w, unsigned h, size_t pitch, int format) {
  float aspect = av.geometry.aspect_ratio > 0 ? av.geometry.aspect_ratio : (float)av.geometry.base_width / av.geometry.base_height;
  p[0] = w & 255; p[1] = w >> 8; p[2] = h & 255; p[3] = h >> 8;
  p[4] = format == FORMAT_RGBA ? FORMAT_RGBA : RETRO_PIXEL_FORMAT_XRGB8888;
  uint16_t stamp = (uint16_t)(uint64_t)(now() * 62500); /* 16 bit giờ của máy, nấc 16 micro giây: PlayStats.kt tính hình nằm chờ bao lâu */
  p[5] = rotation; p[6] = stamp & 255; p[7] = stamp >> 8;
  memcpy(p + 8, &aspect, 4);
  uint32_t *b = (uint32_t *)to;
  for (unsigned y = 0; y < h; y++, b += w) {
    const void *from = (const uint8_t *)data + y * pitch;
    const uint32_t *a4 = from;
    const uint16_t *a2 = from;
    if (format == RETRO_PIXEL_FORMAT_RGB565) for (unsigned x = 0; x < w; x++) {
      uint32_t v = a2[x], r = v >> 11, g = v >> 5 & 63, l = v & 31;
      b[x] = 0xFF000000u | (r << 3 | r >> 2) << 16 | (g << 2 | g >> 4) << 8 | (l << 3 | l >> 2);
    } else if (format == RETRO_PIXEL_FORMAT_0RGB1555) for (unsigned x = 0; x < w; x++) {
      uint32_t v = a2[x], r = v >> 10 & 31, g = v >> 5 & 31, l = v & 31;
      b[x] = 0xFF000000u | (r << 3 | r >> 2) << 16 | (g << 3 | g >> 2) << 8 | (l << 3 | l >> 2);
    } else for (unsigned x = 0; x < w; x++) b[x] = a4[x] | 0xFF000000u; /* lõi để trống byte thứ tư, mà bên vẽ coi đó là độ trong suốt */
  }
}

/** Chạy thử thì cả ván có khi xong trước lúc Monika kịp mở vùng nhớ chung: chờ nó lấy hình cuối rồi mới thoát. */
static void shared_wait_read(void) {
  double until = now() + 3;
  while (shared.base && __atomic_load_n((uint32_t *)shared.base, __ATOMIC_ACQUIRE) & SHARED_NEW && now() < until) nap(0.001);
}

static long same_frames; /* hình giống hệt hình trước: không gửi, Monika khỏi vẽ lại */
static void send_frame(const void *data, unsigned w, unsigned h, size_t pitch, int format) {
  size_t pixels_size = (size_t)w * h * 4;
  if (shared_ready(pixels_size)) {
    uint8_t *p = shared_slot(shared.back);
    fill_frame(p, p + SHARED_HEAD, data, w, h, pitch, format);
    /* Ô vừa gửi lần trước không bao giờ là ô đang ghi, nên còn nguyên để so. */
    const uint8_t *q = shared_slot(shared.last);
    if (shared.filled && !memcmp(p, q, 6) && !memcmp(p + 8, q + 8, 4) && !memcmp(p + SHARED_HEAD, q + SHARED_HEAD, pixels_size)) { same_frames++; return; }
    shared.last = shared.back;
    shared.filled = true;
    uint32_t before = __atomic_exchange_n((uint32_t *)shared.base, shared.back | SHARED_NEW, __ATOMIC_ACQ_REL);
    shared.back = before & 3;
    if (!(before & SHARED_NEW)) send_data('H', NULL, 0); /* hình trước chưa ai đọc thì lời báo cũ vẫn còn đó */
    return;
  }
  size_t size = 12 + pixels_size;
  pthread_mutex_lock(&out_lock);
  if (frame_wait_cap < size) { free(frame_wait); frame_wait = have(malloc(frame_wait_cap = size)); }
  fill_frame(frame_wait, frame_wait + 12, data, w, h, pitch, format);
  frame_wait_size = size;
  pthread_cond_signal(&out_wake);
  pthread_mutex_unlock(&out_lock);
}

#ifdef _WIN32
/* ---- Lõi 3D: card đồ họa vẽ vào ảnh của lõi, ở đây chép về bộ nhớ ---- */
struct hw_d3d11 {
  enum retro_hw_render_interface_type interface_type;
  unsigned interface_version;
  void *handle;
  ID3D11Device *device;
  ID3D11DeviceContext *context;
  D3D_FEATURE_LEVEL featureLevel;
  pD3DCompile D3DCompile;
};
static struct hw_d3d11 gpu = {RETRO_HW_RENDER_INTERFACE_D3D11, 1, NULL, NULL, NULL, 0, NULL};
static ID3D11Texture2D *staging;
static D3D11_TEXTURE2D_DESC staging_desc;

static bool gpu_open(void) {
  static const D3D_FEATURE_LEVEL levels[] = {D3D_FEATURE_LEVEL_11_0, D3D_FEATURE_LEVEL_10_1, D3D_FEATURE_LEVEL_10_0};
  HMODULE d3d = LoadLibraryExW(L"d3d11.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32), compiler = LoadLibraryExW(L"d3dcompiler_47.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
  PFN_D3D11_CREATE_DEVICE create = d3d ? (PFN_D3D11_CREATE_DEVICE)(void *)GetProcAddress(d3d, "D3D11CreateDevice") : NULL;
  if (!create || !compiler) return false;
  gpu.D3DCompile = (pD3DCompile)(void *)GetProcAddress(compiler, "D3DCompile");
  HRESULT r = E_FAIL;
  for (int type = 0; type < 2 && FAILED(r); type++)
    r = create(NULL, type ? D3D_DRIVER_TYPE_WARP : D3D_DRIVER_TYPE_HARDWARE, NULL, D3D11_CREATE_DEVICE_BGRA_SUPPORT, levels, 3, D3D11_SDK_VERSION, &gpu.device, &gpu.featureLevel, &gpu.context);
  if (FAILED(r)) { fprintf(stderr, "[khung] không mở được Direct3D 11: %08lx\n", r); return false; }
  gpu.handle = &gpu;
  return true;
}
static void gpu_frame(unsigned w, unsigned h) {
  ID3D11ShaderResourceView *view = NULL;
  ID3D11Resource *image = NULL;
  ID3D11DeviceContext_PSGetShaderResources(gpu.context, 0, 1, &view);
  if (!view) return;
  ID3D11ShaderResourceView_GetResource(view, &image);
  D3D11_TEXTURE2D_DESC d;
  ID3D11Texture2D_GetDesc((ID3D11Texture2D *)image, &d);
  if (w > d.Width) w = d.Width;
  if (h > d.Height) h = d.Height;
  if (!staging || staging_desc.Width != w || staging_desc.Height != h || staging_desc.Format != d.Format) {
    if (staging) ID3D11Texture2D_Release(staging);
    staging = NULL;
    staging_desc = (D3D11_TEXTURE2D_DESC){.Width = w, .Height = h, .MipLevels = 1, .ArraySize = 1, .Format = d.Format, .SampleDesc = {1, 0}, .Usage = D3D11_USAGE_STAGING, .CPUAccessFlags = D3D11_CPU_ACCESS_READ};
    ID3D11Device_CreateTexture2D(gpu.device, &staging_desc, NULL, &staging);
  }
  D3D11_MAPPED_SUBRESOURCE m;
  D3D11_BOX box = {0, 0, 0, w, h, 1};
  if (staging) {
    ID3D11DeviceContext_CopySubresourceRegion(gpu.context, (ID3D11Resource *)staging, 0, 0, 0, 0, image, 0, &box);
    if (SUCCEEDED(ID3D11DeviceContext_Map(gpu.context, (ID3D11Resource *)staging, 0, D3D11_MAP_READ, 0, &m))) {
      bool rgba = d.Format == DXGI_FORMAT_R8G8B8A8_UNORM || d.Format == DXGI_FORMAT_R8G8B8A8_TYPELESS || d.Format == DXGI_FORMAT_R8G8B8A8_UNORM_SRGB;
      send_frame(m.pData, w, h, m.RowPitch, rgba ? FORMAT_RGBA : RETRO_PIXEL_FORMAT_XRGB8888);
      ID3D11DeviceContext_Unmap(gpu.context, (ID3D11Resource *)staging, 0);
    }
  }
  ID3D11Resource_Release(image);
  ID3D11ShaderResourceView_Release(view);
}
#endif

static void video(const void *data, unsigned w, unsigned h, size_t pitch) {
  if (!data || !last_of_batch || run_kind == RUN_SILENT || !w || !h || w > 8192 || h > 8192) return;
#ifdef _WIN32
  if (data == RETRO_HW_FRAME_BUFFER_VALID) { if (gpu.device) gpu_frame(w, h); return; }
#else
  if (data == RETRO_HW_FRAME_BUFFER_VALID) return;
#endif
  if (run_kind == RUN_LOOKED) { look_at(data, h, pitch, w * (pixels == RETRO_PIXEL_FORMAT_XRGB8888 ? 4u : 2u)); return; }
  send_frame(data, w, h, pitch, pixels);
}

/* ---- SDL2: âm thanh và tay cầm ---- */

typedef struct { int freq; uint16_t format; uint8_t channels, silence; uint16_t samples, padding; uint32_t size; void *callback, *userdata; } AudioSpec;
static struct {
  int (*Init)(uint32_t);
  void (*Quit)(void);
  int (*SetHint)(const char *, const char *);
  const char *(*GetError)(void);
  uint32_t (*OpenAudioDevice)(const char *, int, const AudioSpec *, AudioSpec *, int);
  void (*PauseAudioDevice)(uint32_t, int), (*CloseAudioDevice)(uint32_t), (*ClearQueuedAudio)(uint32_t);
  int (*QueueAudio)(uint32_t, const void *, uint32_t);
  uint32_t (*GetQueuedAudioSize)(uint32_t);
  int (*GetAudioDeviceStatus)(uint32_t);
  int (*NumJoysticks)(void), (*IsGameController)(int), (*JoystickGetDeviceInstanceID)(int);
  void *(*GameControllerOpen)(int);
  void (*GameControllerClose)(void *), (*GameControllerUpdate)(void), (*PumpEvents)(void);
  int (*GameControllerGetAttached)(void *);
  uint8_t (*GameControllerGetButton)(void *, int);
  int16_t (*GameControllerGetAxis)(void *, int);
  void *(*GameControllerGetJoystick)(void *);
  int (*JoystickInstanceID)(void *);
  int (*GameControllerRumble)(void *, uint16_t, uint16_t, uint32_t);
  const char *(*GameControllerName)(void *);
} sdl;
static bool has_sdl;
static uint32_t speaker;
static int speaker_rate;
static double speaker_retry;
static bool sound_going; /* đã đưa tiếng ra loa từ lúc mở loa */

static void *pads_loop(void *unused);
static void sdl_open(const char *path) {
  void *lib = path ? open_lib(path) : NULL;
  if (!lib) return;
  struct { void *to; const char *name; } need[] = {
#define S(n) {&sdl.n, "SDL_" #n}
    S(Init), S(Quit), S(SetHint), S(GetError), S(OpenAudioDevice), S(PauseAudioDevice), S(CloseAudioDevice), S(ClearQueuedAudio), S(QueueAudio),
    S(GetQueuedAudioSize), S(GetAudioDeviceStatus), S(NumJoysticks), S(IsGameController), S(JoystickGetDeviceInstanceID), S(GameControllerOpen),
    S(GameControllerClose), S(GameControllerUpdate), S(PumpEvents), S(GameControllerGetAttached), S(GameControllerGetButton), S(GameControllerGetAxis),
    S(GameControllerGetJoystick), S(JoystickInstanceID), S(GameControllerRumble), S(GameControllerName),
#undef S
  };
  for (size_t i = 0; i < sizeof need / sizeof *need; i++) {
    void *f = symbol(lib, need[i].name);
    if (!f) { fprintf(stderr, "[khung] SDL2 thiếu %s\n", need[i].name); return; }
    memcpy(need[i].to, &f, sizeof f);
  }
  /* Cửa sổ nhận phím là của Monika, không phải của tiến trình này. */
  sdl.SetHint("SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", "1");
  sdl.SetHint("SDL_JOYSTICK_RAWINPUT", "0");
  sdl.SetHint("SDL_NO_SIGNAL_HANDLERS", "1");
  has_sdl = true;
  if (sdl.Init(0x10)) fprintf(stderr, "[khung] không mở được âm thanh: %s\n", sdl.GetError());
  if (option("tay_cam")) return; /* Monika đọc tay cầm và gửi phím sang */
  pthread_t pads_thread; /* sau phần âm thanh: SDL không cho hai luồng cùng mở một lúc */
  pthread_create(&pads_thread, NULL, pads_loop, NULL);
}

static int16_t *sound;
static size_t sound_count, sound_cap; /* số mẫu, mỗi mẫu hai kênh */
static void sound_add(const int16_t *data, size_t count) {
  if (run_kind != RUN_SHOWN) return;
  if (sound_count + count > sound_cap) sound = have(realloc(sound, (sound_cap = (sound_count + count) * 2) * 4));
  memcpy(sound + sound_count * 2, data, count * 4);
  sound_count += count;
}
static void audio_one(int16_t l, int16_t r) { int16_t s[2] = {l, r}; sound_add(s, 1); }
static size_t audio_batch(const int16_t *data, size_t count) { sound_add(data, count); return count; }

static void resample_start(void);
static void speaker_open(void) {
  sound_going = false;
  resample_start();
  if (speaker) { sdl.CloseAudioDevice(speaker); speaker = 0; }
  if (!has_sdl || av.timing.sample_rate < 4000) return;
  speaker_rate = (int)(av.timing.sample_rate + 0.5);
  AudioSpec want = {.freq = speaker_rate, .format = 0x8010, .channels = 2, .samples = 512}, given;
  speaker = sdl.OpenAudioDevice(NULL, 0, &want, &given, 0); /* SDL tự đổi sang tần số của loa */
  if (!speaker) { fprintf(stderr, "[khung] không có loa: %s\n", sdl.GetError()); speaker_retry = now() + 3; return; }
  sdl.PauseAudioDevice(speaker, 0);
}
static long dry; /* số lần loa cạn tiếng giữa chừng */
static double queue_sum, queue_low = 1;
static long queue_count;
static double queued(void) { return speaker ? sdl.GetQueuedAudioSize(speaker) / 4.0 / speaker_rate : 0; }

/* Đổi nhịp lấy mẫu chút xíu để tiếng luôn vừa khớp với hình: hình chạy theo màn, loa chạy theo đồng hồ của nó, không bao giờ bằng nhau tuyệt đối.
 * RetroArch cũng làm vậy (docs.libretro.com, "Dynamic Rate Control"), cùng mức tối đa 0,5%. Lệch nửa phần trăm tai không nhận ra, còn thiếu hay thừa mẫu thì nghe rè ngay. Bộ lọc sinc 16 điểm nên không mất tiếng cao. */
#define TAPS 16
#define PHASES 256
static float sinc[PHASES + 1][TAPS];
static int16_t *line, *ready_sound;
static size_t line_count, line_cap, ready_cap;
static double line_at;
static double beat_ratio = 1; /* hình đang chạy nhanh hơn nhịp gốc của game bao nhiêu lần, do khớp nhịp màn */

static void resample_start(void) {
  for (int p = 0; p <= PHASES; p++) {
    double sum = 0, x[TAPS];
    for (int t = 0; t < TAPS; t++) {
      double d = t - (TAPS / 2 - 1) - (double)p / PHASES, a = M_PI * d, k = (d + TAPS / 2.0) / TAPS;
      x[t] = (fabs(d) < 1e-9 ? 1 : sin(a) / a) * (0.42 - 0.5 * cos(2 * M_PI * k) + 0.08 * cos(4 * M_PI * k));
      sum += x[t];
    }
    for (int t = 0; t < TAPS; t++) sinc[p][t] = (float)(x[t] / sum);
  }
  line_count = 0; line_at = 0;
}
/** Trả về số mẫu ra ở ready_sound; mỗi mẫu ra đi [step] mẫu vào. */
static size_t resample(const int16_t *in, size_t n, double step) {
  if (line_count + n > line_cap) line = have(realloc(line, (line_cap = (line_count + n) * 2) * 4));
  memcpy(line + line_count * 2, in, n * 4);
  line_count += n;
  size_t out = 0, most = (size_t)(line_count / step) + 2;
  if (most > ready_cap) ready_sound = have(realloc(ready_sound, (ready_cap = most * 2) * 4));
  for (; (size_t)line_at + TAPS <= line_count; line_at += step) {
    size_t i = (size_t)line_at;
    double f = (line_at - i) * PHASES;
    int p = (int)f;
    float mix = (float)(f - p), l = 0, r = 0;
    for (int t = 0; t < TAPS; t++) {
      float c = sinc[p][t] + (sinc[p + 1][t] - sinc[p][t]) * mix;
      l += c * line[(i + t) * 2]; r += c * line[(i + t) * 2 + 1];
    }
    ready_sound[out * 2] = (int16_t)(l > 32767 ? 32767 : l < -32768 ? -32768 : lrintf(l));
    ready_sound[out++ * 2 + 1] = (int16_t)(r > 32767 ? 32767 : r < -32768 ? -32768 : lrintf(r));
  }
  size_t used = (size_t)line_at < line_count ? (size_t)line_at : line_count;
  memmove(line, line + used * 2, (line_count - used) * 4);
  line_count -= used; line_at -= used;
  return out;
}

/** Chừng tiếng giữ sẵn. Máy chạy đều thì 35 ms là đủ; cứ cạn một lần thì giữ thêm, để máy yếu không rè mãi. */
static double queue_goal = 0.035, queue_mean = 0.035;

/** Loa vừa cắm thì mở, vừa bị rút thì đóng; thử lại mỗi vài giây. */
static void speaker_keep(void) {
  if (has_sdl && !speaker && now() > speaker_retry) { speaker_retry = now() + 3; speaker_open(); }
  if (speaker && sdl.GetAudioDeviceStatus(speaker) == 0) { sdl.CloseAudioDevice(speaker); speaker = 0; speaker_retry = now() + 1; }
}
/** Chơi nhanh thì gộp mẫu lại, như bản Android, rồi chỉnh âm lượng. Trả về số mẫu còn lại. */
static size_t sound_mix(void) {
  size_t n = sound_count / speed;
  for (size_t i = 0; i < n; i++) for (int c = 0; c < 2; c++) {
    int sum = 0;
    for (int k = 0; k < speed; k++) sum += sound[(i * speed + k) * 2 + c];
    sound[i * 2 + c] = (int16_t)(sum / speed * volume / 100);
  }
  return n;
}
static void queue_watch(double q) {
  queue_sum += q; queue_count++;
  if (q < queue_low) queue_low = q;
  if (q <= 0.001) { dry++; if (queue_goal < 0.09) queue_goal += 0.01; }
}
/** Đưa tiếng của lượt vừa chạy ra loa. */
static void sound_flush(void) {
  speaker_keep();
  if (speaker && sound_count) {
    size_t n = sound_mix();
    double q = queued();
    if (sound_going) queue_watch(q);
    if (q <= 0.001) { /* vừa mở hoặc vừa cạn: đệm một chút cho khỏi rè */
      static const int16_t silence[2 * 8192];
      size_t pad = (size_t)(speaker_rate * queue_goal);
      sdl.QueueAudio(speaker, silence, (uint32_t)(pad > 8192 ? 8192 : pad) * 4);
      q = queue_mean = queue_goal;
    }
    sound_going = true;
    queue_mean += (q - queue_mean) * 0.06;
    n = resample(sound, n, beat_ratio * (1 + within((queue_mean - queue_goal) * 0.12, 0.005)));
    if (q < 0.20) sdl.QueueAudio(speaker, ready_sound, (uint32_t)n * 4);
  }
  sound_count = 0;
}

/* Tay cầm có luồng riêng: dò tay cầm mới cắm có khi mất hàng trăm phần nghìn giây, nằm trong luồng của lõi thì game khựng và mở chậm. */
#define PADS 4
typedef struct { bool here; uint32_t buttons; int16_t axes[6]; } PadNow;
static pthread_mutex_t pad_lock = PTHREAD_MUTEX_INITIALIZER;
static PadNow pad_now[PADS];
static struct { uint16_t strong, weak; bool set; } pad_rumble[PADS];
static uint16_t pad_keys[PADS];
static int16_t pad_axes[PADS][6];
static bool pad_wait_release;
static uint16_t pad_told;
/** Thứ tự nút của SDL (tên theo vị trí nút Xbox) sang nút libretro: nút dưới là B, nút phải là A. */
static const int8_t PAD_MAP[15] = {RETRO_DEVICE_ID_JOYPAD_B, RETRO_DEVICE_ID_JOYPAD_A, RETRO_DEVICE_ID_JOYPAD_Y, RETRO_DEVICE_ID_JOYPAD_X, RETRO_DEVICE_ID_JOYPAD_SELECT, -1,
  RETRO_DEVICE_ID_JOYPAD_START, RETRO_DEVICE_ID_JOYPAD_L3, RETRO_DEVICE_ID_JOYPAD_R3, RETRO_DEVICE_ID_JOYPAD_L, RETRO_DEVICE_ID_JOYPAD_R, RETRO_DEVICE_ID_JOYPAD_UP,
  RETRO_DEVICE_ID_JOYPAD_DOWN, RETRO_DEVICE_ID_JOYPAD_LEFT, RETRO_DEVICE_ID_JOYPAD_RIGHT};
#define BIT(id) (1u << (id))
#define MENU_KEYS (BIT(RETRO_DEVICE_ID_JOYPAD_SELECT) | BIT(RETRO_DEVICE_ID_JOYPAD_START))

static struct { void *handle; int id; } pads[PADS]; /* chỉ luồng tay cầm đụng vào */
/** Chỗ trống đầu tiên; -1 là hết chỗ hoặc tay cầm [id] đã mở rồi. */
static int pad_slot(int id) {
  int slot = -1;
  for (int p = PADS; p-- > 0;) { if (!pads[p].handle) slot = p; else if (pads[p].id == id) return -1; }
  return slot;
}
static void pads_plugged(void) {
  for (int p = 0; p < PADS; p++) {
    if (!pads[p].handle || sdl.GameControllerGetAttached(pads[p].handle)) continue;
    sdl.GameControllerClose(pads[p].handle);
    pads[p].handle = NULL;
    event("rut-tay-cam %d", p + 1);
  }
  for (int i = 0, n = sdl.NumJoysticks(); i < n; i++) {
    int slot = sdl.IsGameController(i) ? pad_slot(sdl.JoystickGetDeviceInstanceID(i)) : -1;
    void *h = slot < 0 ? NULL : sdl.GameControllerOpen(i);
    if (!h) continue;
    pads[slot].handle = h;
    pads[slot].id = sdl.JoystickInstanceID(sdl.GameControllerGetJoystick(h));
    const char *name = sdl.GameControllerName(h);
    event("tay-cam %d %s", slot + 1, name ? name : "");
  }
}
/** Đọc một tay cầm cho luồng của lõi, và rung theo lời lõi dặn. */
static void pad_share(int p) {
  PadNow s = {.here = pads[p].handle != NULL};
  for (int b = 0; s.here && b < 15; b++) if (sdl.GameControllerGetButton(pads[p].handle, b)) s.buttons |= BIT(b);
  for (int a = 0; s.here && a < 6; a++) s.axes[a] = sdl.GameControllerGetAxis(pads[p].handle, a);
  pthread_mutex_lock(&pad_lock);
  pad_now[p] = s;
  bool shake = pad_rumble[p].set && s.here;
  uint16_t strong = pad_rumble[p].strong, weak = pad_rumble[p].weak;
  pad_rumble[p].set = false;
  pthread_mutex_unlock(&pad_lock);
  if (shake) sdl.GameControllerRumble(pads[p].handle, strong, weak, 2000);
}
static void *pads_loop(void *unused) {
  (void)unused;
  double began = now();
  if (sdl.Init(0x2000)) { fprintf(stderr, "[khung] không mở được tay cầm: %s\n", sdl.GetError()); return NULL; }
  fprintf(stderr, "[khung] tìm tay cầm mất %.0f ms\n", (now() - began) * 1000);
  for (double look = 0;;) {
    sdl.PumpEvents();
    sdl.GameControllerUpdate();
    if (now() > look) { look = now() + 1; pads_plugged(); }
    bool any = false;
    for (int p = 0; p < PADS; p++) { pad_share(p); any |= pads[p].handle != NULL; }
    nap(any ? 0.002 : 0.1);
  }
}
/** Nút libretro đang giữ của một tay cầm. [stick]: cần trái thay cho nút hướng. */
static uint16_t pad_held(const PadNow *s, bool stick) {
  uint16_t k = 0;
  for (int b = 0; b < 15; b++) if (PAD_MAP[b] >= 0 && s->buttons & BIT(b)) k |= BIT(PAD_MAP[b]);
  if (s->buttons & BIT(5)) k |= MENU_KEYS; /* nút Home */
  if (s->axes[4] > 9000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_L2);
  if (s->axes[5] > 9000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_R2);
  if (!stick) return k;
  static const struct { int axis, sign, id; } WAYS[4] = {{0, -1, RETRO_DEVICE_ID_JOYPAD_LEFT}, {0, 1, RETRO_DEVICE_ID_JOYPAD_RIGHT}, {1, -1, RETRO_DEVICE_ID_JOYPAD_UP}, {1, 1, RETRO_DEVICE_ID_JOYPAD_DOWN}};
  for (int i = 0; i < 4; i++) if (s->axes[WAYS[i].axis] * WAYS[i].sign > 16000) k |= BIT(WAYS[i].id);
  return k;
}
static void pads_read(bool paused) {
  if (!has_sdl) return;
  PadNow seen[PADS];
  pthread_mutex_lock(&pad_lock);
  memcpy(seen, pad_now, sizeof seen);
  pthread_mutex_unlock(&pad_lock);
  uint16_t all = 0;
  for (int p = 0; p < PADS; p++) {
    if (!focused) memset(&seen[p], 0, sizeof seen[p]);
    memcpy(pad_axes[p], seen[p].axes, sizeof pad_axes[p]);
    pad_keys[p] = pad_held(&seen[p], !analog_asked || paused); /* máy đời cũ không có cần */
    all |= pad_keys[p];
  }
  /* Menu đang mở thì nút đi vào menu. Nút còn giữ lúc mở hay đóng menu không tính là bấm mới. */
  if (!all) pad_wait_release = false;
  if (pad_wait_release) { memset(pad_keys, 0, sizeof pad_keys); memset(pad_axes, 0, sizeof pad_axes); all = 0; }
  if (!paused && (all & MENU_KEYS) == MENU_KEYS) { event("menu"); pad_wait_release = true; memset(pad_keys, 0, sizeof pad_keys); }
  uint16_t tell = paused ? all : 0;
  if (tell != pad_told) { pad_told = tell; event("nut %u", tell); }
}

static bool rumble(unsigned port, enum retro_rumble_effect effect, uint16_t strength) {
  if (port >= PADS || run_kind != RUN_SHOWN) return false;
  pthread_mutex_lock(&pad_lock);
  bool here = pad_now[port].here;
  if (effect == RETRO_RUMBLE_STRONG) pad_rumble[port].strong = strength; else pad_rumble[port].weak = strength;
  pad_rumble[port].set = true;
  pthread_mutex_unlock(&pad_lock);
  return here;
}

static struct {
  double next;         /* lúc chạy lượt kế */
  double period, own;  /* độ dài một lượt: đã khớp màn, và đúng theo game */
  double usual;        /* lượt thường tốn bao lâu */
  double beat, beat_at, beat_look; /* độ dài nhịp màn; 0 là không khớp được */
  bool lock;
  long turns, late, locked;
  double busy, longest;
} pace = {.usual = 0.002};

#include "chay-truoc.h"

static void input_poll(void) {}
static int16_t stick_state(unsigned port, unsigned index, unsigned id, uint16_t down) {
  const int16_t *axes = held.axes[port];
  if (index <= RETRO_DEVICE_INDEX_ANALOG_RIGHT) {
    if (index == RETRO_DEVICE_INDEX_ANALOG_LEFT) analog_asked = true;
    int v = axes[index * 2 + (id == RETRO_DEVICE_ID_ANALOG_Y)];
    return v > -4000 && v < 4000 ? 0 : (int16_t)v;
  }
  if (id == RETRO_DEVICE_ID_JOYPAD_L2 && axes[4]) return axes[4];
  if (id == RETRO_DEVICE_ID_JOYPAD_R2 && axes[5]) return axes[5];
  return id < 16 && down & BIT(id) ? 0x7FFF : 0;
}
static int16_t touch_state(unsigned id) {
  switch (id) {
    case RETRO_DEVICE_ID_POINTER_X: return held.x;
    case RETRO_DEVICE_ID_POINTER_Y: return held.y;
    case RETRO_DEVICE_ID_POINTER_PRESSED: case RETRO_DEVICE_ID_POINTER_COUNT: return held.touching;
  }
  return 0;
}
static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
  if (port >= PADS) return 0;
  uint16_t down = held.buttons[port];
  switch (device & RETRO_DEVICE_MASK) {
    case RETRO_DEVICE_JOYPAD: return id == RETRO_DEVICE_ID_JOYPAD_MASK ? (int16_t)down : id < 16 && down & BIT(id);
    case RETRO_DEVICE_ANALOG: return stick_state(port, index, id, down);
    case RETRO_DEVICE_POINTER: return port || index ? 0 : touch_state(id);
  }
  return 0;
}

/* ---- Điều lõi hỏi ---- */

static void core_log(enum retro_log_level level, const char *fmt, ...) {
  if (level == RETRO_LOG_DEBUG) return;
  va_list a;
  va_start(a, fmt);
  vfprintf(stderr, fmt, a);
  va_end(a);
}
static retro_time_t perf_time(void) { return (retro_time_t)(now() * 1e6); }
static retro_perf_tick_t perf_counter(void) { return (retro_perf_tick_t)(now() * 1e9); }
static uint64_t perf_features(void) {
  uint64_t f = 0;
#if defined(__x86_64__)
  __builtin_cpu_init();
  f = RETRO_SIMD_SSE | RETRO_SIMD_SSE2 | RETRO_SIMD_CMOV | RETRO_SIMD_MMX;
  if (__builtin_cpu_supports("sse3")) f |= RETRO_SIMD_SSE3;
  if (__builtin_cpu_supports("ssse3")) f |= RETRO_SIMD_SSSE3;
  if (__builtin_cpu_supports("sse4.1")) f |= RETRO_SIMD_SSE4;
  if (__builtin_cpu_supports("sse4.2")) f |= RETRO_SIMD_SSE42;
  if (__builtin_cpu_supports("avx")) f |= RETRO_SIMD_AVX;
  if (__builtin_cpu_supports("avx2")) f |= RETRO_SIMD_AVX2;
#endif
  return f;
}
static void perf_nothing(struct retro_perf_counter *c) { (void)c; }
static void perf_log(void) {}

static int want_data = -1;
static bool keep_data; /* lõi dặn giữ ruột tệp tới hết ván; không dặn thì theo luật libretro, lõi phải tự chép phần cần */
static bool in_list(const char *list, const char *ext) {
  size_t n = strlen(ext);
  for (const char *p = list; *p; p += strcspn(p, "|"), p += *p == '|') {
    if (strcspn(p, "|") != n) continue;
    size_t i = 0;
    while (i < n && (p[i] | 32) == (ext[i] | 32)) i++;
    if (i == n) return true;
  }
  return false;
}
static bool set_message(const struct retro_message_ext *m) {
  if (m->target == RETRO_MESSAGE_TARGET_LOG) fprintf(stderr, "%s\n", m->msg); else event("tin %s", m->msg);
  return true;
}
static bool set_pixels(enum retro_pixel_format f) {
  if (f > RETRO_PIXEL_FORMAT_RGB565) return false;
  pixels = f;
  return true;
}
/** Lõi muốn nhận sẵn nội dung tệp với vài đuôi, dù nói chung chỉ cần đường dẫn. */
static bool set_content_rules(const struct retro_system_content_info_override *o) {
  const char *rom = option("rom"), *dot = rom ? strrchr(rom, '.') : NULL;
  for (; dot && o && o->extensions; o++) if (in_list(o->extensions, dot + 1)) { want_data = !o->need_fullpath; keep_data = o->persistent_data; }
  return true;
}
/** [size] là phần lõi có điền: bảng kiểu cũ ngắn hơn bảng kiểu mới. */
static bool set_disks(const void *from, size_t size, bool ext) {
  if (from) { memset(&disks, 0, sizeof disks); memcpy(&disks, from, size); }
  has_disks = from != NULL;
  has_disks_ext = ext && from;
  return true;
}
static bool get_setting(struct retro_variable *v) {
  Setting *s = v->key ? setting(v->key) : NULL;
  v->value = s ? s->value : NULL;
  return s != NULL;
}
/** Chỉ nhận giá trị nằm trong danh sách của lõi. */
static bool change_setting(const char *key, const char *value) {
  Setting *s = setting(key);
  if (!s || !value || !has_value(s, value)) return false;
  free(s->value);
  s->value = copy_text(value);
  settings_changed = true;
  return true;
}
static bool set_av(const struct retro_system_av_info *n) {
  if (fabs(n->timing.fps - av.timing.fps) > 0.001 || fabs(n->timing.sample_rate - av.timing.sample_rate) > 0.5) timing_changed = true;
  av = *n;
  return true;
}
static bool set_geometry(const struct retro_game_geometry *g) {
  av.geometry.base_width = g->base_width; av.geometry.base_height = g->base_height; av.geometry.aspect_ratio = g->aspect_ratio;
  return true;
}
/** Câu hỏi về máy: trả lời ngay, không đổi gì ở đây. */
static bool tell_core(unsigned cmd, void *data) {
  switch (cmd) {
    case RETRO_ENVIRONMENT_GET_OVERSCAN: *(bool *)data = false; return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE: *(bool *)data = true; return true;
    case RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION: *(unsigned *)data = 1; return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: *(const char **)data = option("system"); return true;
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: *(const char **)data = option("system"); return true;
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: *(const char **)data = option("savedir"); return true;
    case RETRO_ENVIRONMENT_GET_LIBRETRO_PATH: *(const char **)data = option("core"); return true;
    case RETRO_ENVIRONMENT_GET_USERNAME: *(const char **)data = "Monika"; return true;
    case RETRO_ENVIRONMENT_GET_LANGUAGE: *(unsigned *)data = RETRO_LANGUAGE_VIETNAMESE; return true;
    case RETRO_ENVIRONMENT_GET_GAME_INFO_EXT: if (!game_ext.full_path) return false; *(const struct retro_game_info_ext **)data = &game_ext; return true;
    case RETRO_ENVIRONMENT_GET_DISK_CONTROL_INTERFACE_VERSION: *(unsigned *)data = 1; return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION: *(unsigned *)data = 2; return true;
    case RETRO_ENVIRONMENT_GET_RUMBLE_INTERFACE: ((struct retro_rumble_interface *)data)->set_rumble_state = rumble; return true;
    case RETRO_ENVIRONMENT_GET_INPUT_DEVICE_CAPABILITIES: *(uint64_t *)data = 1 << RETRO_DEVICE_JOYPAD | 1 << RETRO_DEVICE_ANALOG | 1 << RETRO_DEVICE_POINTER; return true;
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS: return true;
    case RETRO_ENVIRONMENT_GET_INPUT_MAX_USERS: *(unsigned *)data = PADS; return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: ((struct retro_log_callback *)data)->log = core_log; return true;
    case RETRO_ENVIRONMENT_GET_PERF_INTERFACE: *(struct retro_perf_callback *)data = (struct retro_perf_callback){perf_time, perf_features, perf_counter, perf_nothing, perf_nothing, perf_nothing, perf_log}; return true;
    case RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE: if (data) *(int *)data = run_kind == RUN_SILENT ? 0 : run_kind == RUN_LOOKED ? 1 : last_of_batch ? 3 : 2; return true;
    case RETRO_ENVIRONMENT_GET_FASTFORWARDING: *(bool *)data = speed > 1; return true;
    case RETRO_ENVIRONMENT_GET_TARGET_REFRESH_RATE: *(float *)data = 60; return true;
#ifdef _WIN32
    case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER: *(unsigned *)data = RETRO_HW_CONTEXT_D3D11; return true;
    case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE: if (!gpu.device) return false; *(const void **)data = &gpu; return true;
#endif
  }
  return false;
}
#ifdef _WIN32
static bool set_hw(struct retro_hw_render_callback *h) {
  if (h->context_type != RETRO_HW_CONTEXT_D3D11) return false;
  hw = *h;
  has_hw = true;
  return true;
}
#endif
/** Điều lõi báo mà khung không cần, nhưng phải nhận thì lõi mới chạy tiếp. */
static bool is_fine(unsigned cmd) {
  static const unsigned FINE[] = {RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL, RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS, RETRO_ENVIRONMENT_SET_CONTROLLER_INFO, RETRO_ENVIRONMENT_SET_MEMORY_MAPS,
    RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO, RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME, RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS, RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS,
    RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY, RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY, RETRO_ENVIRONMENT_SET_CORE_OPTIONS_UPDATE_DISPLAY_CALLBACK};
  for (size_t i = 0; i < sizeof FINE / sizeof *FINE; i++) if (cmd == FINE[i]) return true;
  return false;
}
static bool environment(unsigned cmd, void *data) {
  switch (cmd) {
    case RETRO_ENVIRONMENT_SET_KEYBOARD_CALLBACK: phone_key = ((const struct retro_keyboard_callback *)data)->callback; return true;
    case RETRO_ENVIRONMENT_SET_ROTATION: rotation = *(const unsigned *)data & 3; return true;
    case RETRO_ENVIRONMENT_SET_MESSAGE: event("tin %s", ((const struct retro_message *)data)->msg); return true;
    case RETRO_ENVIRONMENT_SET_MESSAGE_EXT: return set_message(data);
    case RETRO_ENVIRONMENT_SHUTDOWN: quitting = true; return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: return set_pixels(*(const enum retro_pixel_format *)data);
    case RETRO_ENVIRONMENT_SET_CONTENT_INFO_OVERRIDE: return set_content_rules(data);
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE: return set_disks(data, sizeof(struct retro_disk_control_callback), false);
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE: return set_disks(data, sizeof disks, true);
    case RETRO_ENVIRONMENT_SET_VARIABLES: set_variables(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS: set_options1(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL: { const struct retro_core_options_intl *o = data; set_options1(o->us); set_options1(o->local); return true; }
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2: set_options2(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL: { const struct retro_core_options_v2_intl *o = data; set_options2(o->us); set_options2(o->local); return true; }
    case RETRO_ENVIRONMENT_GET_VARIABLE: return get_setting(data);
    case RETRO_ENVIRONMENT_SET_VARIABLE: { const struct retro_variable *v = data; return !v || change_setting(v->key, v->value); }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *(bool *)data = settings_changed; settings_changed = false; return true;
    case RETRO_ENVIRONMENT_SET_FRAME_TIME_CALLBACK: frame_time = *(const struct retro_frame_time_callback *)data; return true;
    case RETRO_ENVIRONMENT_SET_AUDIO_BUFFER_STATUS_CALLBACK: audio_status.callback = data ? ((const struct retro_audio_buffer_status_callback *)data)->callback : NULL; return true;
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: return set_av(data);
    case RETRO_ENVIRONMENT_SET_GEOMETRY: return set_geometry(data);
#ifdef _WIN32
    case RETRO_ENVIRONMENT_SET_HW_RENDER: return set_hw(data);
#endif
  }
  return is_fine(cmd) || tell_core(cmd, data);
}

/* ---- Save trong game: cùng tệp, cùng nội dung với RetroArch ----
 * Không để mất save: không đọc được save cũ thì không mở game, chỉ ghi khi game đã ghi xong vùng save, không đè lên phần mình chưa đọc, ghi hỏng thì
 * thử lại tới lúc thoát, và đường cùng thì để bản mới ở tệp bên cạnh cho lần mở sau.
 */

/** Ghi hỏng thì bao nhiêu giây sau thử lại. Biến môi trường chỉ để bài thử khỏi chờ lâu. */
#define SAVE_RETRY (getenv("MONIKA_CHO_GHI_LAI") ? atof(getenv("MONIKA_CHO_GHI_LAI")) : 10)
#define KEPT ".giu-lai"
#define UNSAVED ".chua-ghi"

typedef struct {
  unsigned id; const char *key;
  uint8_t *last; size_t size;  /* nội dung đang nằm trên đĩa */
  uint8_t *seen;               /* lần xem trước, chỉ giữ trong lúc nội dung đang đổi */
  double changed_at, retry_at; /* bắt đầu đổi từ lúc nào; ghi hỏng thì bao giờ thử lại */
  bool unread, failing;        /* tệp cũ có phần mình chưa đọc; lần ghi trước hỏng */
} Save;
static Save saves[] = {{.id = RETRO_MEMORY_SAVE_RAM, .key = "save"}, {.id = RETRO_MEMORY_RTC, .key = "rtc"}};
#define EACH_SAVE(s) for (Save *s = saves; s < saves + sizeof saves / sizeof *saves; s++)

static char *joined(const char *a, const char *b) {
  char *text = have(malloc(strlen(a) + strlen(b) + 1));
  return strcat(strcpy(text, a), b);
}
/** Dời tệp cũ sang `<tên>.giu-lai`, `.giu-lai-2`… để không bao giờ đè lên nó. */
static bool keep_old(const char *path) {
  for (int i = 1; i < 1000; i++) {
    char tail[32];
    snprintf(tail, sizeof tail, i == 1 ? KEPT : KEPT "-%d", i);
    char *to = joined(path, tail);
    bool taken = file_there(to), moved = !taken && replace_file(path, to);
    free(to);
    if (!taken) return moved;
  }
  return false;
}
/** Đọc save; trình diệt virus hay đồng bộ đám mây hay giữ tệp một lát nên chờ tối đa hai giây. NULL mà [there] là có tệp nhưng không đọc được. */
static uint8_t *read_save(const char *path, size_t *size, bool *there) {
  for (int i = 0;; i++) {
    uint8_t *data = read_file(path, size);
    *there = data || file_there(path);
    if (data || !*there || i == 20) return data;
    nap(0.1);
  }
}
/** Lần trước thoát mà không đổi tên được tệp save: bản mới nằm ở `.chua-ghi`, đưa nó về chỗ. */
static void take_unsaved(const char *path) {
  char *from = joined(path, UNSAVED);
  if (file_there(from) && (!file_there(path) || keep_old(path))) replace_file(from, path);
  free(from);
}
/** false: có save mà không đọc được. Chơi tiếp với save trống là người chơi tưởng mất hết, rồi lượt ghi sau đè lên save thật. */
static bool saves_load(void) {
  EACH_SAVE(s) {
    void *memory = core.get_memory_data(s->id);
    size_t size = core.get_memory_size(s->id), old = 0;
    const char *path = option(s->key);
    if (!path) continue;
    take_unsaved(path);
    if (!memory || !size) { s->unread = file_there(path); continue; } /* lõi chưa đưa vùng save ra: sau này có ghi thì cất tệp cũ trước */
    bool there;
    uint8_t *file = read_save(path, &old, &there);
    if (!file && there) { fprintf(stderr, "[khung] có %s nhưng không đọc được\n", path); return false; }
    if (file) memcpy(memory, file, old < size ? old : size);
    free(file);
    s->unread = file && old > size;
    s->last = have(malloc(size));
    memcpy(s->last, memory, size);
    s->size = size;
  }
  return true;
}
static bool same_on_disk(const Save *s, const void *memory, size_t size) { return s->last && s->size == size && !memcmp(s->last, memory, size); }
static bool save_store(Save *s, const char *path, const void *memory, size_t size) {
  if (s->unread && file_there(path) && !keep_old(path)) return false;
  if (!write_file(path, memory, size)) return false;
  s->unread = false;
  if (s->size != size) s->last = have(realloc(s->last, s->size = size));
  memcpy(s->last, memory, size);
  free(s->seen);
  s->seen = NULL;
  return true;
}
/** Ghi rồi báo cho Monika khi chuyển từ được sang hỏng hay ngược lại, không nhắc mỗi lần thử. */
static bool save_write(Save *s, const char *path, const void *memory, size_t size) {
  bool ok = save_store(s, path, memory, size);
  if (ok && s->failing) event("lai-ghi-duoc-save");
  if (!ok && !s->failing) { event("hong-save"); fprintf(stderr, "[khung] không ghi được %s\n", path); }
  s->failing = !ok;
  s->retry_at = ok ? 0 : now() + SAVE_RETRY;
  return ok;
}
/** Nội dung đã thôi đổi từ lần xem trước chưa. Có game dùng vùng save làm nháp, đổi mãi không dừng: quá 10 giây thì cứ ghi. */
static bool save_settled(Save *s, const void *memory, size_t size) {
  if (s->seen && !memcmp(s->seen, memory, size)) return true;
  if (!s->seen) { s->seen = have(malloc(size)); s->changed_at = now(); }
  memcpy(s->seen, memory, size);
  return now() - s->changed_at > 10;
}
/** Xem có gì cần ghi, mỗi giây một lần lúc đang chơi. [settled] là chỉ ghi thứ game đã ghi xong; lúc dừng game thì ghi luôn. */
static void saves_look(bool settled) {
  EACH_SAVE(s) {
    void *memory = core.get_memory_data(s->id);
    size_t size = core.get_memory_size(s->id);
    const char *path = option(s->key);
    if (!memory || !size || !path) continue;
    if (s->size != size) { free(s->seen); s->seen = NULL; }
    if (same_on_disk(s, memory, size)) { free(s->seen); s->seen = NULL; continue; }
    if ((settled && !save_settled(s, memory, size)) || now() < s->retry_at) continue;
    save_write(s, path, memory, size);
  }
}
/** Lúc thoát: thử tới ba giây; đường cùng thì để bản mới ở `.chua-ghi` cho lần mở sau. RetroArch luôn để lại tệp save kể cả game chưa ghi gì, ở đây cũng vậy. */
static void saves_finish(void) {
  int tries = 15;
  EACH_SAVE(s) {
    void *memory = core.get_memory_data(s->id);
    size_t size = core.get_memory_size(s->id);
    const char *path = option(s->key);
    if (!memory || !size || !path) continue;
    if (same_on_disk(s, memory, size) && file_there(path)) continue;
    bool ok = save_write(s, path, memory, size);
    for (; !ok && tries > 0; tries--) { nap(0.2); ok = save_write(s, path, memory, size); }
    if (ok) continue;
    char *aside = joined(path, UNSAVED);
    if ((file_there(aside) && !keep_old(aside)) || !write_file(aside, memory, size)) event("mat-save");
    else event("save-de-rieng");
    free(aside);
  }
}

static void set_paused(bool *paused, bool want) {
  if (*paused == want) return;
  *paused = want;
  pad_wait_release = true;
  if (speaker) sdl.PauseAudioDevice(speaker, want);
  if (want) saves_look(false);
}
static void state_save(void) {
  size_t size = core.serialize_size();
  void *state = size ? calloc(1, size) : NULL;
  bool ok = state && core.serialize(state, size);
  send_data('S', ok ? state : NULL, ok ? size : 0);
  free(state);
}
/** Giữ lại bản đang chơi: nạp hỏng thì trả về, không để game dở dang. */
static void state_load(const void *state, size_t state_size) {
  size_t size = core.serialize_size();
  void *before = size ? calloc(1, size) : NULL;
  bool kept = before && core.serialize(before, size);
  bool ok = core.unserialize(state, state_size);
  if (!ok && kept) core.unserialize(before, size);
  free(before);
  ahead_forget();
  event("da-tai %d", ok);
}
static void cheats_set(char *text) {
  core.cheat_reset();
  unsigned n = 0;
  for (char *row = text, *next; row; row = next) { /* không dùng strtok: lõi cũng có thể đang dùng nó */
    if ((next = strchr(row, '\n'))) *next++ = 0;
    if (*row) core.cheat_set(n++, true, row);
  }
}
static void disk_change(unsigned want) {
  if (!has_disks || !disks.get_num_images || want >= disks.get_num_images()) return;
  bool ok = disks.set_eject_state(true) && disks.set_image_index(want);
  ok = disks.set_eject_state(false) && ok;
  event("dia %u %d", disks.get_image_index(), ok);
}
/** Thứ tự phím như PhoneKey trong JavaStage.kt. */
static void phone_press(unsigned key, bool down) {
  static const uint16_t KEYS[] = {RETROK_UP, RETROK_DOWN, RETROK_LEFT, RETROK_RIGHT, RETROK_9, RETROK_7, RETROK_0, RETROK_RETURN, RETROK_BACKSPACE, RETROK_TAB, RETROK_1, RETROK_3,
    RETROK_ASTERISK, RETROK_HASH, RETROK_2, RETROK_4, RETROK_6, RETROK_8, RETROK_5, RETROK_ESCAPE};
  if (phone_key && key < sizeof KEYS / sizeof *KEYS) phone_key(down, KEYS[key], 0, 0);
}

static void do_command(Command *c, bool *paused) {
  char *text = (char *)c->data, *equal;
  int first = c->size ? c->data[0] : -1; /* lệnh thiếu nội dung thì bỏ qua */
  switch (c->type) {
    case 'P': if (first >= 0) set_paused(paused, first != 0); break;
    case 'S': if (first >= 1 && first <= 8) speed = first; break;
    case 'V': if (first >= 0) volume = first > 100 ? 100 : first; break;
    case 's': state_save(); break;
    case 'l': state_load(c->data, c->size); break;
    case 'r': core.reset(); ahead_forget(); break;
    case 'c': cheats_set(text); ahead_forget(); break;
    case 'n': if ((equal = strchr(text, '='))) { *equal = 0; change_setting(text, equal + 1); } break;
    case 'd': if (first >= 0) { disk_change(first); ahead_forget(); } break;
    case 'K': if (c->size >= 2) phone_press(c->data[0], c->data[1] != 0); break;
    case 'h': shared_close(); shared.broken = true; break;
    case 'q': quitting = true; break;
  }
  free(c);
}

static bool load_core(const char *path) {
  void *lib = open_lib(path);
  if (!lib) return false;
  struct { void *to; const char *name; } need[] = {
#define C(n) {&core.n, "retro_" #n}
    C(init), C(deinit), C(run), C(reset), C(unload_game), C(set_environment), C(set_video_refresh), C(set_audio_sample), C(set_audio_sample_batch),
    C(set_input_poll), C(set_input_state), C(get_system_info), C(get_system_av_info), C(set_controller_port_device), C(load_game), C(serialize_size),
    C(serialize), C(unserialize), C(cheat_reset), C(cheat_set), C(get_memory_data), C(get_memory_size),
#undef C
  };
  for (size_t i = 0; i < sizeof need / sizeof *need; i++) {
    void *f = symbol(lib, need[i].name);
    if (!f) { fprintf(stderr, "[khung] lõi thiếu %s\n", need[i].name); return false; }
    memcpy(need[i].to, &f, sizeof f);
  }
  return true;
}

/** Thông tin tệp game mà lõi đời mới hỏi thêm; các chuỗi sống tới hết tiến trình. */
static void describe_game(const char *rom, const void *data, size_t size) {
  char *dir = copy_text(rom), *name = dir;
  for (char *p = dir; *p; p++) if (*p == '/' || *p == '\\') name = p;
  if (name != dir) *name++ = 0;
  char *ext = strrchr(name, '.');
  if (ext) *ext++ = 0;
  game_ext = (struct retro_game_info_ext){.full_path = rom, .dir = name == dir ? "" : dir, .name = name, .ext = ext ? ext : "", .data = data, .size = size, .persistent_data = keep_data};
}
static bool load_game(void) {
  static Content content;
  struct retro_system_info info = {0};
  core.get_system_info(&info);
  const char *rom = option("rom");
  struct retro_game_info game = {.path = rom};
  if (want_data < 0 ? !info.need_fullpath : want_data) {
    content = content_open(rom);
    if (!content.data) return false;
    game.data = content.data; game.size = content.size;
  }
  describe_game(rom, game.data, game.size);
  fprintf(stderr, "[khung] lõi %s %s, game %s\n", info.library_name, info.library_version, rom);
  if (!core.load_game(&game)) return false;
  if (!keep_data && content.data) { content_close(&content); game_ext.data = NULL; game_ext.size = 0; } /* game NDS có khi nửa GB */
  core.get_system_av_info(&av);
  for (unsigned p = 0; p < 2; p++) core.set_controller_port_device(p, RETRO_DEVICE_JOYPAD);
#ifdef _WIN32
  if (has_hw) {
    if (!gpu_open()) { event("loi-card"); return false; }
    hw.context_reset();
  }
#endif
  return true;
}

/* ---- Hàng rào ----
 * Lõi chạy mã lạ của game điện thoại. Dù game có phá được lõi thì tiến trình này cũng chỉ ghi được vào thư mục save của chính game đó và không mở
 * được chương trình nào. Windows giữ luật này, không phải lõi: tiến trình tự hạ xuống mức tin cậy thấp, rồi không tự nâng lại được. */
#ifdef _WIN32
#include <aclapi.h>
#include <sddl.h>
static bool fence(const char *folder) {
  wchar_t *dir = wide(folder);
  PSECURITY_DESCRIPTOR rule = NULL;
  PACL label = NULL;
  PSID low = NULL;
  HANDLE me = NULL;
  BOOL has = FALSE, usual;
  /* Chỗ duy nhất được ghi, kể cả tệp đã có sẵn bên trong. */
  bool ok = ConvertStringSecurityDescriptorToSecurityDescriptorW(L"S:(ML;OICI;NW;;;LW)", SDDL_REVISION_1, &rule, NULL) && GetSecurityDescriptorSacl(rule, &has, &label, &usual) && has &&
    !SetNamedSecurityInfoW(dir, SE_FILE_OBJECT, LABEL_SECURITY_INFORMATION, NULL, NULL, NULL, label) && SetCurrentDirectoryW(dir);
  if (ok && ConvertStringSidToSidW(L"S-1-16-4096", &low) && OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY | TOKEN_ADJUST_DEFAULT, &me)) {
    TOKEN_MANDATORY_LABEL to = {{low, SE_GROUP_INTEGRITY}};
    ok = SetTokenInformation(me, TokenIntegrityLevel, &to, sizeof to + GetLengthSid(low));
  } else ok = false;
  /* Cấm mở chương trình con; Windows cũ hơn bản 10 không có luật này. */
  BOOL (WINAPI *policy)(int, PVOID, SIZE_T);
  FARPROC f = GetProcAddress(GetModuleHandleW(L"kernel32.dll"), "SetProcessMitigationPolicy");
  memcpy(&policy, &f, sizeof f);
  DWORD no_child = 1;
  ok = ok && policy && policy(13, &no_child, sizeof no_child);
  if (!ok) fprintf(stderr, "[khung] không dựng được rào: lỗi %lu\n", GetLastError());
  if (me) CloseHandle(me);
  LocalFree(low); LocalFree(rule); free(dir);
  return ok;
}
#else
static bool fence(const char *folder) { return chdir(folder) == 0; } /* máy phát triển */
#endif

/** Nạp lõi rồi game. Trả mã thoát của tiến trình: 0 là chơi được, 3 là hỏng lõi, 4 là hỏng game, 6 là không dựng được rào, 7 là không đọc được save. */
static int open_all(void) {
  double t0 = now();
  sdl_open(option("sdl"));
  double t1 = now();
  if (!load_core(option("core"))) return 3;
  core.set_environment(environment);
  core.set_video_refresh(video);
  core.set_audio_sample(audio_one);
  core.set_audio_sample_batch(audio_batch);
  core.set_input_poll(input_poll);
  core.set_input_state(input_state);
  if (option("rao")) {
    av.timing.sample_rate = 44100; /* mở loa trước khi vào rào; lõi dùng tần số khác thì speaker_open mở lại */
    speaker_open();
    if (!fence(option("rao"))) return 6;
  }
  core.init();
  double t2 = now();
  if (!load_game()) return 4;
  if (!saves_load()) return 7;
  double t3 = now();
  if (!speaker || speaker_rate != (int)(av.timing.sample_rate + 0.5)) speaker_open();
  fprintf(stderr, "[khung] mở game: thư viện âm thanh %.0f ms, lõi %.0f ms, game %.0f ms, loa %.0f ms\n", (t1 - t0) * 1000, (t2 - t1) * 1000, (t3 - t2) * 1000, (now() - t3) * 1000);
  if (has_disks_ext && disks.get_num_images) has_disks = true;
  char ready[256];
  send_data('R', ready, snprintf(ready, sizeof ready, "fps=%f\nrate=%f\ndisks=%u\ndisk=%u\nstate=%d", av.timing.fps, av.timing.sample_rate,
    has_disks && disks.get_num_images ? disks.get_num_images() : 0, has_disks && disks.get_image_index ? disks.get_image_index() : 0, core.serialize_size() > 0));
  send_settings();
  return 0;
}

/* ---- Nhịp chơi ---- */

/** Xem màn đang chạy nhịp nào. Nhịp game gần bằng (lệch dưới 1,2%) thì chạy theo màn cho hình đều. */
static void pace_look(void) {
  pace.own = pace.period = 1.0 / (av.timing.fps > 10 && av.timing.fps < 400 ? av.timing.fps : 60);
  if (now() > pace.beat_look) { pace.beat_look = now() + 0.25; if (!screen_beat(&pace.beat_at, &pace.beat)) pace.beat = 0; }
  double times = pace.beat > 0 ? round(pace.period / pace.beat) : 0;
  pace.lock = times >= 1 && fabs(times * pace.beat / pace.period - 1) < 0.012;
  if (pace.lock) { pace.period = times * pace.beat; pace.locked++; }
  beat_ratio = pace.own / pace.period;
}
/** Nút, cần và chỗ chạm dùng cho lượt này. Bấm rồi nhả ngay trong một lượt vẫn tính là có bấm. */
static Held held_now(void) {
  Held h;
  memset(&h, 0, sizeof h); /* cả chỗ trống giữa các ô, vì hai lượt được so bằng memcmp */
  for (int p = 0; p < PADS; p++) h.buttons[p] = pad_keys[p];
  if (analog_asked) memcpy(h.axes, pad_axes, sizeof h.axes);
  pthread_mutex_lock(&in_lock);
  h.buttons[0] |= keys | keys_hit;
  keys_hit = 0;
  h.x = touch_x; h.y = touch_y; h.touching = touching;
  pthread_mutex_unlock(&in_lock);
  return h;
}
/** Một lượt: chạy lõi (nhiều lần khi chơi nhanh) rồi đưa tiếng ra loa. */
static void pace_run(void) {
  double began = now();
  for (int i = 0; i < speed && !quitting; i++) {
    last_of_batch = i == speed - 1;
    if (audio_status.callback) { double q = queued(); audio_status.callback(speaker != 0, q > 0.1 ? 100 : (unsigned)(q * 1000), q < 0.01); }
    Held h = held_now();
    if (speed == 1) ahead_turn(&h);
    else { ahead_forget(); held = ahead.last = h; core_turn(RUN_SHOWN); }
    frames++;
  }
  sound_flush();
  double spent = now() - began;
  pace.busy += spent;
  if (spent > pace.longest) pace.longest = spent;
  pace.usual += (spent - pace.usual) * 0.05;
}
/** Ngủ tới lượt kế. */
static void pace_wait(void) {
  pace.next += pace.period;
  if (pace.lock) {
    /* Bắt đầu càng trễ trong nhịp thì nút bấm càng mới, nhưng phải còn đủ giờ cho lõi tính và Monika vẽ trước lần màn vẽ kế. Nhích dần, mỗi lượt tối đa 0,4 ms. */
    double place = pace.beat - pace.usual * 1.5 - 0.008;
    double off = fmod(pace.next - pace.beat_at - (place < 0.001 ? 0.001 : place), pace.beat);
    if (off < 0) off += pace.beat;
    if (off > pace.beat / 2) off -= pace.beat;
    pace.next -= within(off, 0.0004);
  }
  if (now() > pace.next + pace.period) pace.late++; /* máy không kịp: hình này ra trễ hơn một nhịp */
  if (pace.next < now() - 0.1) pace.next = now();
  nap(pace.next - now());
  pace.turns++;
}
static void pace_report(void) {
  fprintf(stderr, "[khung] %ld lượt hình, trễ %ld, mỗi lượt tính %.2f ms, lâu nhất %.1f ms, loa %s\n", pace.turns, pace.late, pace.turns ? pace.busy / pace.turns * 1000 : 0, pace.longest * 1000, speaker ? "có" : "không");
  if (queue_count) fprintf(stderr, "[khung] tiếng: đệm trung bình %.0f ms, thấp nhất %.0f ms, cạn %ld lần\n", queue_sum / queue_count * 1000, queue_low * 1000, dry);
  if (pace.locked) fprintf(stderr, "[khung] khớp nhịp màn %.2f Hz trong %ld lượt, game gốc %.2f hình mỗi giây\n", pace.beat > 0 ? 1 / pace.beat : 0, pace.locked, av.timing.fps);
  else if (pace.beat > 0) fprintf(stderr, "[khung] màn %.2f Hz, game %.2f hình mỗi giây: chạy theo đồng hồ riêng\n", 1 / pace.beat, av.timing.fps);
  if (same_frames) fprintf(stderr, "[khung] %ld hình giống hệt hình trước, không gửi\n", same_frames);
}

/** Lệnh kế tiếp của Monika; NULL là hết. Monika đã tắt thì thôi chơi. */
static Command *next_command(void) {
  pthread_mutex_lock(&in_lock);
  Command *c = in_first;
  if (c && !(in_first = c->next)) in_last = NULL;
  if (!c && in_closed) quitting = true;
  pthread_mutex_unlock(&in_lock);
  return c;
}

static void play(void) {
  const char *frames_wanted = option("max_frames");
  long limit = frames_wanted ? atol(frames_wanted) : 0;
  bool hurry = limit && option("nhanh"), paused = false;
  double save_at = now() + 1;
  pace.next = now();
  while (!quitting) {
    for (Command *c; (c = next_command());) do_command(c, &paused);
    pads_read(paused);
    if (paused) { idle(); pace.next = now(); continue; }
    if (timing_changed) { timing_changed = false; speaker_open(); }
    pace_look();
    pace_run();
    if (now() > save_at) { save_at = now() + 1; saves_look(true); }
    if (limit && frames >= limit) quitting = true;
    if (!hurry) pace_wait();
  }
  saves_finish();
  pace_report();
  ahead_report();
  if (limit) shared_wait_read();
  if (speaker) sdl.CloseAudioDevice(speaker);
#ifdef _WIN32
  if (has_hw && hw.context_destroy) hw.context_destroy();
#endif
  core.unload_game();
  core.deinit();
}

/** Lệnh đầu tiên luôn là O, mỗi dòng một điều "tên=giá trị". */
static bool read_wishes(void) {
  Command *open = read_command();
  if (!open || open->type != 'O') { free(open); return false; }
  for (char *row = strtok((char *)open->data, "\n"); row; row = strtok(NULL, "\n")) want(row);
  free(open);
  return option("core") && option("rom");
}

int main(void) {
#ifdef _WIN32
  _setmode(_fileno(stdin), _O_BINARY);
  _setmode(_fileno(stdout), _O_BINARY);
  SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOGPFAULTERRORBOX); /* lõi hỏng thì thoát luôn, không hiện hộp thoại tiếng Anh */
  SetPriorityClass(GetCurrentProcess(), ABOVE_NORMAL_PRIORITY_CLASS);
#endif
  setvbuf(stdout, NULL, _IONBF, 0);
  setvbuf(stderr, NULL, _IONBF, 0);
  if (!read_wishes()) return 64;
  pthread_t out, in;
  pthread_create(&out, NULL, writer, NULL);
  pthread_create(&in, NULL, reader, NULL);
#ifdef _WIN32
  if (option("home")) { wchar_t *home = wide(option("home")); SetDllDirectoryW(home); free(home); }
#endif
  int code = open_all();
  if (!code) play();
  pthread_mutex_lock(&out_lock);
  out_closed = true;
  pthread_cond_signal(&out_wake);
  pthread_mutex_unlock(&out_lock);
  pthread_join(out, NULL);
  shared_close();
  fprintf(stderr, "[khung] thoát mã %d sau %ld khung hình\n", code, frames);
  fflush(stderr); /* không fflush(NULL): luồng đọc đang giữ stdin */
#ifdef _WIN32
  TerminateProcess(GetCurrentProcess(), code); /* lõi có thể còn luồng riêng chưa dừng; save đã ghi xong */
#else
  _exit(code);
#endif
}
