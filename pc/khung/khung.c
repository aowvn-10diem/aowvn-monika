/*
 * monika-khung: chạy một lõi libretro không có cửa sổ, để hình game hiện ngay trong cửa sổ Monika PC (V217).
 *
 * Monika mở tiến trình này rồi nói chuyện qua stdin và stdout. Mỗi gói: 1 byte loại, 4 byte độ dài (little-endian), rồi dữ liệu.
 *   Monika gửi: O mở game (các dòng khóa=giá trị), I phím và chuột, P dừng, S tốc độ, V âm lượng, s lưu, l tải, r chơi lại,
 *               c mã cheat, n đổi tùy chọn lõi, d đổi đĩa, q thoát.
 *   Trả về:     R đã mở, F khung hình, S dữ liệu save nhanh, O các tùy chọn lõi, E việc xảy ra (chữ).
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
#include <fcntl.h>
#include <io.h>
#include <mmsystem.h>
#else
#include <dlfcn.h>
#include <unistd.h>
#endif

#include "libretro.h"

/* ---- Hệ điều hành ---- */

#ifdef _WIN32
static wchar_t *wide(const char *s) {
  int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, NULL, 0);
  wchar_t *w = malloc(n * sizeof(wchar_t));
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
static void sleep_until(double when) {
  static HANDLE timer;
  static bool tried;
  if (!tried) {
    tried = true;
    timer = CreateWaitableTimerExW(NULL, NULL, 2 /* HIGH_RESOLUTION, Windows 10 1803 */, TIMER_ALL_ACCESS);
    if (!timer) timeBeginPeriod(1);
  }
  double left = when - now();
  if (left > 0.0015) {
    if (timer) {
      LARGE_INTEGER due = {.QuadPart = -(LONGLONG)((left - 0.0008) * 1e7)};
      SetWaitableTimer(timer, &due, 0, NULL, NULL, FALSE);
      WaitForSingleObject(timer, 1000);
    } else Sleep((DWORD)((left - 0.0010) * 1000));
  }
  while (now() < when) YieldProcessor();
}
#else
static FILE *open_file(const char *path, const char *mode) { return fopen(path, mode); }
static bool replace_file(const char *from, const char *to) { return rename(from, to) == 0; }
static void *open_lib(const char *path) {
  void *h = dlopen(path, RTLD_NOW | RTLD_LOCAL);
  if (!h) fprintf(stderr, "[khung] %s\n", dlerror());
  return h;
}
static void *symbol(void *lib, const char *name) { return dlsym(lib, name); }
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
static void sleep_until(double when) {
  double left = when - now();
  if (left > 0) { struct timespec t = {(time_t)left, (long)((left - (time_t)left) * 1e9)}; nanosleep(&t, NULL); }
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

/** Ghi ra tệp tạm rồi đổi tên: tắt máy giữa chừng thì save cũ vẫn còn. */
static bool write_file(const char *path, const void *data, size_t size) {
  char temp[4096];
  snprintf(temp, sizeof temp, "%s.tam", path);
  FILE *f = open_file(temp, "wb");
  if (!f) return false;
  bool ok = fwrite(data, 1, size, f) == size;
  ok = fflush(f) == 0 && ok;
#ifdef _WIN32
  _commit(_fileno(f));
#endif
  ok = fclose(f) == 0 && ok;
  return ok && replace_file(temp, path);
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
  Packet *p = malloc(sizeof *p + size);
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
static Command *in_first, *in_last;
static bool in_closed;
static uint16_t keys;
static bool focused = true, touching;
static int16_t touch_x, touch_y;

static bool get(void *data, size_t size) { return fread(data, 1, size, stdin) == size; }
static Command *read_command(void) {
  uint8_t head[5];
  if (!get(head, 5)) return NULL;
  uint32_t size = head[1] | head[2] << 8 | head[3] << 16 | (uint32_t)head[4] << 24;
  if (size > 1u << 30) return NULL;
  Command *c = malloc(sizeof *c + size + 1);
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
      keys = c->data[0] | c->data[1] << 8;
      focused = c->data[2] & 1;
      touching = c->data[2] & 2;
      touch_x = (int16_t)(c->data[3] | c->data[4] << 8);
      touch_y = (int16_t)(c->data[5] | c->data[6] << 8);
      free(c);
    } else {
      if (in_last) in_last->next = c; else in_first = c;
      in_last = c;
    }
    pthread_mutex_unlock(&in_lock);
  }
  pthread_mutex_lock(&in_lock);
  in_closed = true;
  pthread_mutex_unlock(&in_lock);
  return NULL;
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
  wanted = realloc(wanted, (wanted_count + 1) * sizeof *wanted);
  wanted[wanted_count].key = strdup(line);
  wanted[wanted_count++].value = strdup(eq + 1);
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
    settings = realloc(settings, (setting_count + 1) * sizeof *settings);
    s = &settings[setting_count++];
    memset(s, 0, sizeof *s);
    s->key = strdup(key);
  } else { free(s->label); free(s->values); }
  s->label = strdup(label ? label : key);
  s->values = values;
  char name[512];
  snprintf(name, sizeof name, "opt.%s", key);
  const char *mine = s->value ? s->value : option(name);
  char *value = strdup(mine && has_value(s, mine) ? mine : fallback ? fallback : "");
  free(s->value);
  s->value = value;
}
static char *join_value(char *all, const char *value, const char *label) {
  size_t old = all ? strlen(all) : 0;
  size_t more = strlen(value) + strlen(label ? label : value) + 3;
  all = realloc(all, old + more);
  snprintf(all + old, more, "%s%s\x1f%s", old ? "\x1e" : "", value, label ? label : value);
  return all;
}
static void send_settings(void) {
  size_t size = 0;
  for (int i = 0; i < setting_count; i++) size += strlen(settings[i].key) + strlen(settings[i].label) + strlen(settings[i].value) + strlen(settings[i].values) + 4;
  char *text = malloc(size + 1), *p = text;
  for (int i = 0; i < setting_count; i++) p += sprintf(p, "%s\x1d%s\x1d%s\x1d%s\x1c", settings[i].key, settings[i].label, settings[i].value, settings[i].values);
  send_data('O', text, p - text);
  free(text);
}
/** Lõi kiểu cũ ghi "Tên; giá trị 1|giá trị 2". */
static void set_variables(const struct retro_variable *v) {
  for (; v && v->key; v++) {
    const char *semi = v->value ? strchr(v->value, ';') : NULL;
    if (!semi) continue;
    char *label = strdup(v->value), *list = strdup(semi + 1 + strspn(semi + 1, " ")), *values = NULL, *first = NULL;
    label[semi - v->value] = 0;
    for (char *t = strtok(list, "|"); t; t = strtok(NULL, "|")) { if (!first) first = t; values = join_value(values, t, NULL); }
    if (values) add_setting(v->key, label, values, first);
    free(label); free(list);
  }
}
static char *values_of(const struct retro_core_option_value *v) {
  char *all = NULL;
  for (int i = 0; i < RETRO_NUM_CORE_OPTION_VALUES_MAX && v[i].value; i++) all = join_value(all, v[i].value, v[i].label);
  return all ? all : strdup("");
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
static long frames;

static void send_frame(const void *data, unsigned w, unsigned h, size_t pitch, int format, int bytes) {
  size_t size = 12 + (size_t)w * h * bytes;
  pthread_mutex_lock(&out_lock);
  if (frame_wait_cap < size) { free(frame_wait); frame_wait = malloc(frame_wait_cap = size); }
  uint8_t *p = frame_wait;
  float aspect = av.geometry.aspect_ratio > 0 ? av.geometry.aspect_ratio : (float)av.geometry.base_width / av.geometry.base_height;
  p[0] = w & 255; p[1] = w >> 8; p[2] = h & 255; p[3] = h >> 8;
  p[4] = format == RETRO_PIXEL_FORMAT_0RGB1555 ? RETRO_PIXEL_FORMAT_RGB565 : format;
  uint16_t stamp = (uint16_t)(uint64_t)(now() * 62500); /* 16 bit giờ của máy, nấc 16 micro giây: PlayStats.kt tính hình nằm chờ bao lâu */
  p[5] = rotation; p[6] = stamp & 255; p[7] = stamp >> 8;
  memcpy(p + 8, &aspect, 4);
  for (unsigned y = 0; y < h; y++) {
    const uint8_t *from = (const uint8_t *)data + y * pitch;
    uint8_t *to = p + 12 + (size_t)y * w * bytes;
    if (format == RETRO_PIXEL_FORMAT_0RGB1555) {
      const uint16_t *a = (const uint16_t *)from;
      uint16_t *b = (uint16_t *)to;
      for (unsigned x = 0; x < w; x++) b[x] = (a[x] & 0x7FE0) << 1 | (a[x] & 0x0200) >> 4 | (a[x] & 0x1F);
    } else if (bytes == 4) { /* lõi để trống byte thứ tư, mà bên vẽ coi đó là độ trong suốt */
      const uint32_t *a = (const uint32_t *)from;
      uint32_t *b = (uint32_t *)to;
      for (unsigned x = 0; x < w; x++) b[x] = a[x] | 0xFF000000u;
    } else memcpy(to, from, (size_t)w * bytes);
  }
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
      send_frame(m.pData, w, h, m.RowPitch, rgba ? 3 : RETRO_PIXEL_FORMAT_XRGB8888, 4); /* 3 = RGBA, riêng của khung này */
      ID3D11DeviceContext_Unmap(gpu.context, (ID3D11Resource *)staging, 0);
    }
  }
  ID3D11Resource_Release(image);
  ID3D11ShaderResourceView_Release(view);
}
#endif

static void video(const void *data, unsigned w, unsigned h, size_t pitch) {
  if (!data || !last_of_batch || !w || !h || w > 8192 || h > 8192) return;
#ifdef _WIN32
  if (data == RETRO_HW_FRAME_BUFFER_VALID) { if (gpu.device) gpu_frame(w, h); return; }
#else
  if (data == RETRO_HW_FRAME_BUFFER_VALID) return;
#endif
  send_frame(data, w, h, pitch, pixels, pixels == RETRO_PIXEL_FORMAT_XRGB8888 ? 4 : 2);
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
  if (sdl.Init(0x2000)) fprintf(stderr, "[khung] không mở được tay cầm: %s\n", sdl.GetError());
}

static int16_t *sound;
static size_t sound_count, sound_cap; /* số mẫu, mỗi mẫu hai kênh */
static void sound_add(const int16_t *data, size_t count) {
  if (sound_count + count > sound_cap) sound = realloc(sound, (sound_cap = (sound_count + count) * 2) * 4);
  memcpy(sound + sound_count * 2, data, count * 4);
  sound_count += count;
}
static void audio_one(int16_t l, int16_t r) { int16_t s[2] = {l, r}; sound_add(s, 1); }
static size_t audio_batch(const int16_t *data, size_t count) { sound_add(data, count); return count; }

static void speaker_open(void) {
  if (speaker) { sdl.CloseAudioDevice(speaker); speaker = 0; }
  if (!has_sdl || av.timing.sample_rate < 4000) return;
  speaker_rate = (int)(av.timing.sample_rate + 0.5);
  AudioSpec want = {.freq = speaker_rate, .format = 0x8010, .channels = 2, .samples = 512}, have;
  speaker = sdl.OpenAudioDevice(NULL, 0, &want, &have, 0); /* SDL tự đổi sang tần số của loa */
  if (!speaker) { fprintf(stderr, "[khung] không có loa: %s\n", sdl.GetError()); speaker_retry = now() + 3; return; }
  sdl.PauseAudioDevice(speaker, 0);
}
static long dry; /* số lần loa cạn tiếng giữa chừng */
static double queue_sum, queue_low = 1;
static long queue_count;
static double queued(void) { return speaker ? sdl.GetQueuedAudioSize(speaker) / 4.0 / speaker_rate : 0; }

/** Đưa tiếng của lượt vừa chạy ra loa. Chơi nhanh thì gộp mẫu lại, như bản Android. */
static void sound_flush(void) {
  if (has_sdl && !speaker && now() > speaker_retry) { speaker_retry = now() + 3; speaker_open(); }
  if (speaker && sdl.GetAudioDeviceStatus(speaker) == 0 /* loa vừa bị rút */) { sdl.CloseAudioDevice(speaker); speaker = 0; speaker_retry = now() + 1; }
  if (speaker && sound_count) {
    size_t n = sound_count / speed;
    for (size_t i = 0; i < n; i++) for (int c = 0; c < 2; c++) {
      int sum = 0;
      for (int k = 0; k < speed; k++) sum += sound[(i * speed + k) * 2 + c];
      sound[i * 2 + c] = (int16_t)(sum / speed * volume / 100);
    }
    double q = queued();
    if (queue_count++ > 0) { queue_sum += q; if (q < queue_low) queue_low = q; if (q <= 0.001) dry++; }
    if (q <= 0.001) { /* vừa cạn: đệm một chút cho khỏi rè */
      static const int16_t silence[2 * 4096];
      size_t pad = (size_t)(speaker_rate * 0.035);
      sdl.QueueAudio(speaker, silence, (uint32_t)(pad > 4096 ? 4096 : pad) * 4);
    }
    if (q < 0.20) sdl.QueueAudio(speaker, sound, (uint32_t)n * 4);
  }
  sound_count = 0;
}

#define PADS 4
static struct { void *handle; int id; } pads[PADS];
static uint16_t pad_keys[PADS];
static int16_t pad_axes[PADS][6];
static double pad_look;
static bool pad_wait_release;
static uint16_t pad_told;
/** Thứ tự nút của SDL (tên theo vị trí nút Xbox) sang nút libretro: nút dưới là B, nút phải là A. */
static const int8_t PAD_MAP[15] = {RETRO_DEVICE_ID_JOYPAD_B, RETRO_DEVICE_ID_JOYPAD_A, RETRO_DEVICE_ID_JOYPAD_Y, RETRO_DEVICE_ID_JOYPAD_X, RETRO_DEVICE_ID_JOYPAD_SELECT, -1,
  RETRO_DEVICE_ID_JOYPAD_START, RETRO_DEVICE_ID_JOYPAD_L3, RETRO_DEVICE_ID_JOYPAD_R3, RETRO_DEVICE_ID_JOYPAD_L, RETRO_DEVICE_ID_JOYPAD_R, RETRO_DEVICE_ID_JOYPAD_UP,
  RETRO_DEVICE_ID_JOYPAD_DOWN, RETRO_DEVICE_ID_JOYPAD_LEFT, RETRO_DEVICE_ID_JOYPAD_RIGHT};
#define BIT(id) (1u << (id))
#define MENU_KEYS (BIT(RETRO_DEVICE_ID_JOYPAD_SELECT) | BIT(RETRO_DEVICE_ID_JOYPAD_START))

static void pads_scan(void) {
  int count = 0;
  for (int p = 0; p < PADS; p++) {
    if (pads[p].handle && !sdl.GameControllerGetAttached(pads[p].handle)) { sdl.GameControllerClose(pads[p].handle); pads[p].handle = NULL; pad_keys[p] = 0; memset(pad_axes[p], 0, sizeof pad_axes[p]); event("rut-tay-cam %d", p + 1); }
  }
  for (int i = 0, n = sdl.NumJoysticks(); i < n; i++) {
    if (!sdl.IsGameController(i)) continue;
    int id = sdl.JoystickGetDeviceInstanceID(i), slot = -1;
    bool open = false;
    for (int p = PADS; p-- > 0;) { if (!pads[p].handle) slot = p; else if (pads[p].id == id) open = true; }
    if (open || slot < 0) continue;
    void *h = sdl.GameControllerOpen(i);
    if (!h) continue;
    pads[slot].handle = h;
    pads[slot].id = sdl.JoystickInstanceID(sdl.GameControllerGetJoystick(h));
    const char *name = sdl.GameControllerName(h);
    event("tay-cam %d %s", slot + 1, name ? name : "");
  }
  for (int p = 0; p < PADS; p++) count += pads[p].handle != NULL;
  (void)count;
}
static void pads_read(bool paused) {
  if (!has_sdl) return;
  sdl.PumpEvents();
  sdl.GameControllerUpdate();
  if (now() > pad_look) { pad_look = now() + 1; pads_scan(); }
  uint16_t all = 0;
  for (int p = 0; p < PADS; p++) {
    void *h = pads[p].handle;
    uint16_t k = 0;
    if (h && focused) {
      for (int b = 0; b < 15; b++) if (PAD_MAP[b] >= 0 && sdl.GameControllerGetButton(h, b)) k |= BIT(PAD_MAP[b]);
      if (sdl.GameControllerGetButton(h, 5)) k |= MENU_KEYS; /* nút Home */
      for (int a = 0; a < 6; a++) pad_axes[p][a] = sdl.GameControllerGetAxis(h, a);
      if (pad_axes[p][4] > 9000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_L2);
      if (pad_axes[p][5] > 9000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_R2);
      if (!analog_asked || paused) { /* máy đời cũ không có cần: cần trái thay nút hướng */
        if (pad_axes[p][0] < -16000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_LEFT);
        if (pad_axes[p][0] > 16000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_RIGHT);
        if (pad_axes[p][1] < -16000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_UP);
        if (pad_axes[p][1] > 16000) k |= BIT(RETRO_DEVICE_ID_JOYPAD_DOWN);
      }
    } else memset(pad_axes[p], 0, sizeof pad_axes[p]);
    pad_keys[p] = k;
    all |= k;
  }
  /* Menu đang mở thì nút đi vào menu. Nút còn giữ lúc mở hay đóng menu không tính là bấm mới. */
  if (!all) pad_wait_release = false;
  if (pad_wait_release) { memset(pad_keys, 0, sizeof pad_keys); memset(pad_axes, 0, sizeof pad_axes); all = 0; }
  if (!paused && (all & MENU_KEYS) == MENU_KEYS) { event("menu"); pad_wait_release = true; memset(pad_keys, 0, sizeof pad_keys); }
  uint16_t tell = paused ? all : 0;
  if (tell != pad_told) { pad_told = tell; event("nut %u", tell); }
}

static bool rumble(unsigned port, enum retro_rumble_effect effect, uint16_t strength) {
  static uint16_t power[PADS][2];
  if (port >= PADS || !pads[port].handle) return false;
  power[port][effect == RETRO_RUMBLE_STRONG ? 0 : 1] = strength;
  return sdl.GameControllerRumble(pads[port].handle, power[port][0], power[port][1], 2000) == 0;
}

static void input_poll(void) {}
static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
  if (port >= PADS) return 0;
  switch (device & RETRO_DEVICE_MASK) {
    case RETRO_DEVICE_JOYPAD: {
      uint16_t k = pad_keys[port] | (port ? 0 : keys);
      if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return (int16_t)k;
      return id < 16 && k & BIT(id) ? 1 : 0;
    }
    case RETRO_DEVICE_ANALOG:
      if (index <= RETRO_DEVICE_INDEX_ANALOG_RIGHT) {
        if (index == RETRO_DEVICE_INDEX_ANALOG_LEFT) analog_asked = true;
        int v = pad_axes[port][index * 2 + (id == RETRO_DEVICE_ID_ANALOG_Y)];
        return v > -4000 && v < 4000 ? 0 : (int16_t)v;
      }
      if (id == RETRO_DEVICE_ID_JOYPAD_L2 && pad_axes[port][4]) return pad_axes[port][4];
      if (id == RETRO_DEVICE_ID_JOYPAD_R2 && pad_axes[port][5]) return pad_axes[port][5];
      return id < 16 && (pad_keys[port] | (port ? 0 : keys)) & BIT(id) ? 0x7FFF : 0;
    case RETRO_DEVICE_POINTER:
      if (port || index) return 0;
      switch (id) {
        case RETRO_DEVICE_ID_POINTER_X: return touch_x;
        case RETRO_DEVICE_ID_POINTER_Y: return touch_y;
        case RETRO_DEVICE_ID_POINTER_PRESSED: return touching;
        case RETRO_DEVICE_ID_POINTER_COUNT: return touching;
      }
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
static bool environment(unsigned cmd, void *data) {
  switch (cmd) {
    case RETRO_ENVIRONMENT_SET_ROTATION: rotation = *(const unsigned *)data & 3; return true;
    case RETRO_ENVIRONMENT_GET_OVERSCAN: *(bool *)data = false; return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE: *(bool *)data = true; return true;
    case RETRO_ENVIRONMENT_SET_MESSAGE: event("tin %s", ((const struct retro_message *)data)->msg); return true;
    case RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION: *(unsigned *)data = 1; return true;
    case RETRO_ENVIRONMENT_SET_MESSAGE_EXT: {
      const struct retro_message_ext *m = data;
      if (m->target == RETRO_MESSAGE_TARGET_LOG) fprintf(stderr, "%s\n", m->msg); else event("tin %s", m->msg);
      return true;
    }
    case RETRO_ENVIRONMENT_SHUTDOWN: quitting = true; return true;
    case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL: return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: *(const char **)data = option("system"); return true;
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: *(const char **)data = option("system"); return true;
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: *(const char **)data = option("savedir"); return true;
    case RETRO_ENVIRONMENT_GET_LIBRETRO_PATH: *(const char **)data = option("core"); return true;
    case RETRO_ENVIRONMENT_GET_USERNAME: *(const char **)data = "Monika"; return true;
    case RETRO_ENVIRONMENT_GET_LANGUAGE: *(unsigned *)data = RETRO_LANGUAGE_VIETNAMESE; return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
      enum retro_pixel_format f = *(const enum retro_pixel_format *)data;
      if (f > RETRO_PIXEL_FORMAT_RGB565) return false;
      pixels = f;
      return true;
    }
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS: case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO: case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
    case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO: case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME: case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
    case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS: case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY: case RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY:
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_UPDATE_DISPLAY_CALLBACK: case RETRO_ENVIRONMENT_SET_KEYBOARD_CALLBACK:
      return true;
    case RETRO_ENVIRONMENT_SET_CONTENT_INFO_OVERRIDE: {
      /* Lõi muốn nhận sẵn nội dung tệp với vài đuôi, dù nói chung chỉ cần đường dẫn. */
      const char *rom = option("rom"), *dot = rom ? strrchr(rom, '.') : NULL;
      for (const struct retro_system_content_info_override *o = data; dot && o && o->extensions; o++) if (in_list(o->extensions, dot + 1)) want_data = !o->need_fullpath;
      return true;
    }
    case RETRO_ENVIRONMENT_GET_GAME_INFO_EXT: if (!game_ext.full_path) return false; *(const struct retro_game_info_ext **)data = &game_ext; return true;
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE: if (data) { memset(&disks, 0, sizeof disks); memcpy(&disks, data, sizeof(struct retro_disk_control_callback)); } has_disks = data; return true;
    case RETRO_ENVIRONMENT_GET_DISK_CONTROL_INTERFACE_VERSION: *(unsigned *)data = 1; return true;
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE: if (data) memcpy(&disks, data, sizeof disks); has_disks = has_disks_ext = data; return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION: *(unsigned *)data = 2; return true;
    case RETRO_ENVIRONMENT_SET_VARIABLES: set_variables(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS: set_options1(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL: { const struct retro_core_options_intl *o = data; set_options1(o->us); set_options1(o->local); return true; }
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2: set_options2(data); return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL: { const struct retro_core_options_v2_intl *o = data; set_options2(o->us); set_options2(o->local); return true; }
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
      struct retro_variable *v = data;
      Setting *s = v->key ? setting(v->key) : NULL;
      v->value = s ? s->value : NULL;
      return s != NULL;
    }
    case RETRO_ENVIRONMENT_SET_VARIABLE: {
      const struct retro_variable *v = data;
      if (!v) return true;
      Setting *s = setting(v->key);
      if (!s || !v->value || !has_value(s, v->value)) return false;
      free(s->value);
      s->value = strdup(v->value);
      settings_changed = true;
      return true;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *(bool *)data = settings_changed; settings_changed = false; return true;
    case RETRO_ENVIRONMENT_SET_FRAME_TIME_CALLBACK: frame_time = *(const struct retro_frame_time_callback *)data; return true;
    case RETRO_ENVIRONMENT_SET_AUDIO_BUFFER_STATUS_CALLBACK: if (data) audio_status = *(const struct retro_audio_buffer_status_callback *)data; else audio_status.callback = NULL; return true;
    case RETRO_ENVIRONMENT_GET_RUMBLE_INTERFACE: ((struct retro_rumble_interface *)data)->set_rumble_state = rumble; return true;
    case RETRO_ENVIRONMENT_GET_INPUT_DEVICE_CAPABILITIES: *(uint64_t *)data = 1 << RETRO_DEVICE_JOYPAD | 1 << RETRO_DEVICE_ANALOG | 1 << RETRO_DEVICE_POINTER; return true;
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS: return true;
    case RETRO_ENVIRONMENT_GET_INPUT_MAX_USERS: *(unsigned *)data = PADS; return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: ((struct retro_log_callback *)data)->log = core_log; return true;
    case RETRO_ENVIRONMENT_GET_PERF_INTERFACE: *(struct retro_perf_callback *)data = (struct retro_perf_callback){perf_time, perf_features, perf_counter, perf_nothing, perf_nothing, perf_nothing, perf_log}; return true;
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: {
      const struct retro_system_av_info *n = data;
      if (fabs(n->timing.fps - av.timing.fps) > 0.001 || fabs(n->timing.sample_rate - av.timing.sample_rate) > 0.5) timing_changed = true;
      av = *n;
      return true;
    }
    case RETRO_ENVIRONMENT_SET_GEOMETRY: { const struct retro_game_geometry *g = data; av.geometry.base_width = g->base_width; av.geometry.base_height = g->base_height; av.geometry.aspect_ratio = g->aspect_ratio; return true; }
    case RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE: if (data) *(int *)data = last_of_batch ? 3 : 2; return true;
    case RETRO_ENVIRONMENT_GET_FASTFORWARDING: *(bool *)data = speed > 1; return true;
    case RETRO_ENVIRONMENT_GET_TARGET_REFRESH_RATE: *(float *)data = 60; return true;
#ifdef _WIN32
    case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER: *(unsigned *)data = RETRO_HW_CONTEXT_D3D11; return true;
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
      struct retro_hw_render_callback *h = data;
      if (h->context_type != RETRO_HW_CONTEXT_D3D11) return false;
      hw = *h;
      has_hw = true;
      return true;
    }
    case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE: if (!gpu.device) return false; *(const void **)data = &gpu; return true;
#endif
  }
  return false;
}

/* ---- Save trong game: cùng tệp, cùng nội dung với RetroArch ---- */

static struct { unsigned id; const char *key; uint8_t *last; size_t size; } saves[] = {{RETRO_MEMORY_SAVE_RAM, "save", NULL, 0}, {RETRO_MEMORY_RTC, "rtc", NULL, 0}};
static void saves_load(void) {
  for (int i = 0; i < 2; i++) {
    void *memory = core.get_memory_data(saves[i].id);
    size_t size = core.get_memory_size(saves[i].id), have = 0;
    const char *path = option(saves[i].key);
    if (!memory || !size || !path) continue;
    uint8_t *file = read_file(path, &have);
    if (file) { memcpy(memory, file, have < size ? have : size); free(file); }
    saves[i].last = malloc(size);
    memcpy(saves[i].last, memory, size);
    saves[i].size = size;
  }
}
/** Chỉ ghi khi nội dung đã đổi. [always] lúc thoát: RetroArch cũng luôn để lại tệp save, kể cả game chưa ghi gì. */
static void saves_write(bool always) {
  for (int i = 0; i < 2; i++) {
    void *memory = core.get_memory_data(saves[i].id);
    size_t size = core.get_memory_size(saves[i].id);
    const char *path = option(saves[i].key);
    if (!memory || !size || !path) continue;
    bool same = saves[i].last && saves[i].size == size && !memcmp(saves[i].last, memory, size);
    if (same) {
      FILE *f = always ? open_file(path, "rb") : NULL;
      if (f) fclose(f);
      if (!always || f) continue;
    }
    if (!write_file(path, memory, size)) { event("hong-save"); fprintf(stderr, "[khung] không ghi được %s\n", path); continue; }
    if (saves[i].size != size) saves[i].last = realloc(saves[i].last, saves[i].size = size);
    memcpy(saves[i].last, memory, size);
  }
}

static void do_command(Command *c, bool *paused) {
  char *text = (char *)c->data;
  switch (c->type) {
    case 'P':
      if (c->size && *paused != (c->data[0] != 0)) {
        *paused = c->data[0];
        pad_wait_release = true;
        if (speaker) { sdl.PauseAudioDevice(speaker, *paused); }
        if (*paused) saves_write(false);
      }
      break;
    case 'S': if (c->size && c->data[0] >= 1 && c->data[0] <= 8) speed = c->data[0]; break;
    case 'V': if (c->size) volume = c->data[0] > 100 ? 100 : c->data[0]; break;
    case 's': {
      size_t size = core.serialize_size();
      void *state = size ? calloc(1, size) : NULL;
      if (state && core.serialize(state, size)) send_data('S', state, size); else send_data('S', NULL, 0);
      free(state);
      break;
    }
    case 'l': {
      /* Giữ lại bản đang chơi: nạp hỏng thì trả về, không để game dở dang. */
      size_t size = core.serialize_size();
      void *before = size ? calloc(1, size) : NULL;
      bool kept = before && core.serialize(before, size);
      bool ok = core.unserialize(c->data, c->size);
      if (!ok && kept) core.unserialize(before, size);
      free(before);
      event("da-tai %d", ok);
      break;
    }
    case 'r': core.reset(); break;
    case 'c': {
      core.cheat_reset();
      unsigned n = 0;
      for (char *line = text, *next; line; line = next) { /* không dùng strtok: lõi cũng có thể đang dùng nó */
        if ((next = strchr(line, '\n'))) *next++ = 0;
        if (*line) core.cheat_set(n++, true, line);
      }
      break;
    }
    case 'n': {
      char *eq = strchr(text, '=');
      if (!eq) break;
      *eq = 0;
      Setting *s = setting(text);
      if (s && has_value(s, eq + 1)) { free(s->value); s->value = strdup(eq + 1); settings_changed = true; }
      break;
    }
    case 'd':
      if (has_disks && c->size && disks.get_num_images && c->data[0] < disks.get_num_images()) {
        bool ok = disks.set_eject_state(true) && disks.set_image_index(c->data[0]);
        ok = disks.set_eject_state(false) && ok;
        event("dia %u %d", disks.get_image_index(), ok);
      }
      break;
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

static bool load_game(void) {
  struct retro_system_info info = {0};
  core.get_system_info(&info);
  const char *rom = option("rom");
  struct retro_game_info game = {.path = rom};
  size_t size = 0;
  if (want_data < 0 ? !info.need_fullpath : want_data) {
    game.data = read_file(rom, &size); /* giữ tới hết: có lõi dùng thẳng vùng này */
    game.size = size;
    if (!game.data) return false;
  }
  char *dir = strdup(rom), *name = dir;
  for (char *p = dir; *p; p++) if (*p == '/' || *p == '\\') name = p;
  if (name != dir) *name++ = 0;
  char *ext = strrchr(name, '.');
  if (ext) *ext++ = 0;
  game_ext = (struct retro_game_info_ext){.full_path = rom, .dir = name == dir ? "" : dir, .name = name, .ext = ext ? ext : "", .data = game.data, .size = size, .persistent_data = true};
  fprintf(stderr, "[khung] lõi %s %s, game %s\n", info.library_name, info.library_version, rom);
  if (!core.load_game(&game)) return false;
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

int main(void) {
#ifdef _WIN32
  _setmode(_fileno(stdin), _O_BINARY);
  _setmode(_fileno(stdout), _O_BINARY);
  SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOGPFAULTERRORBOX); /* lõi hỏng thì thoát luôn, không hiện hộp thoại tiếng Anh */
  SetPriorityClass(GetCurrentProcess(), ABOVE_NORMAL_PRIORITY_CLASS);
#endif
  setvbuf(stdout, NULL, _IONBF, 0);
  setvbuf(stderr, NULL, _IONBF, 0);
  Command *open = read_command();
  if (!open || open->type != 'O') return 64;
  for (char *line = strtok((char *)open->data, "\n"); line; line = strtok(NULL, "\n")) want(line);
  free(open);
  if (!option("core") || !option("rom")) return 64;
  pthread_t out, in;
  pthread_create(&out, NULL, writer, NULL);
  pthread_create(&in, NULL, reader, NULL);
#ifdef _WIN32
  if (option("home")) { wchar_t *home = wide(option("home")); SetDllDirectoryW(home); free(home); }
#endif
  sdl_open(option("sdl"));

  int code = 0;
  if (!load_core(option("core"))) code = 3;
  if (!code) {
    core.set_environment(environment);
    core.set_video_refresh(video);
    core.set_audio_sample(audio_one);
    core.set_audio_sample_batch(audio_batch);
    core.set_input_poll(input_poll);
    core.set_input_state(input_state);
    core.init();
    if (!load_game()) code = 4;
  }
  if (!code) {
    long limit = option("max_frames") ? atol(option("max_frames")) : 0;
    saves_load();
    speaker_open();
    if (has_disks_ext && disks.get_num_images) has_disks = true;
    char ready[256];
    send_data('R', ready, snprintf(ready, sizeof ready, "fps=%f\nrate=%f\ndisks=%u\ndisk=%u\nstate=%d", av.timing.fps, av.timing.sample_rate,
      has_disks && disks.get_num_images ? disks.get_num_images() : 0, has_disks && disks.get_image_index ? disks.get_image_index() : 0, core.serialize_size() > 0));
    send_settings();
    double next = now(), save_at = next + 10;
    bool paused = false;
    long turns = 0, late = 0;
    double busy = 0, longest = 0;
    while (!quitting) {
      Command *c;
      for (;;) {
        pthread_mutex_lock(&in_lock);
        c = in_first;
        if (c && !(in_first = c->next)) in_last = NULL;
        if (!c && in_closed) quitting = true;
        pthread_mutex_unlock(&in_lock);
        if (!c) break;
        do_command(c, &paused);
      }
      pads_read(paused);
      if (paused) { sleep_until(now() + 0.008); next = now(); continue; }
      if (timing_changed) { timing_changed = false; speaker_open(); }
      double period = 1.0 / (av.timing.fps > 10 && av.timing.fps < 400 ? av.timing.fps : 60);
      double began = now();
      for (int i = 0; i < speed && !quitting; i++) {
        last_of_batch = i == speed - 1;
        if (frame_time.callback) frame_time.callback(speed > 1 ? frame_time.reference : (retro_usec_t)(period * 1e6));
        if (audio_status.callback) { double q = queued(); audio_status.callback(speaker != 0, q > 0.1 ? 100 : (unsigned)(q * 1000), q < 0.01); }
        core.run();
        frames++;
      }
      sound_flush();
      double spent = now() - began;
      busy += spent; if (spent > longest) longest = spent;
      if (now() > save_at) { save_at = now() + 10; saves_write(false); }
      if (limit && frames >= limit) quitting = true;
      if (limit && option("nhanh")) continue;
      /* Giữ nhịp theo đồng hồ; loa lệch nhịp vài phần nghìn thì nới hay rút nhịp đúng chừng đó, tai và mắt đều không nhận ra. */
      double pull = speaker ? (queued() - 0.055) * 0.10 : 0;
      next += period * (1 + (pull > 0.006 ? 0.006 : pull < -0.006 ? -0.006 : pull));
      if (now() > next + period) late++; /* máy không kịp: hình này ra trễ hơn một nhịp */
      if (next < now() - 0.1) next = now();
      sleep_until(next);
      turns++;
    }
    saves_write(true);
    fprintf(stderr, "[khung] %ld lượt hình, trễ %ld, mỗi lượt tính %.2f ms, lâu nhất %.1f ms, loa %s\n", turns, late, turns ? busy / turns * 1000 : 0, longest * 1000, speaker ? "có" : "không");
    if (queue_count > 1) fprintf(stderr, "[khung] tiếng: đệm trung bình %.0f ms, thấp nhất %.0f ms, cạn %ld lần\n", queue_sum / (queue_count - 1) * 1000, queue_low * 1000, dry);
    if (speaker) sdl.CloseAudioDevice(speaker);
#ifdef _WIN32
    if (has_hw && hw.context_destroy) hw.context_destroy();
#endif
    core.unload_game();
    core.deinit();
  }
  pthread_mutex_lock(&out_lock);
  out_closed = true;
  pthread_cond_signal(&out_wake);
  pthread_mutex_unlock(&out_lock);
  pthread_join(out, NULL);
  fprintf(stderr, "[khung] thoát mã %d sau %ld khung hình\n", code, frames);
  fflush(stderr); /* không fflush(NULL): luồng đọc đang giữ stdin */
#ifdef _WIN32
  TerminateProcess(GetCurrentProcess(), code); /* lõi có thể còn luồng riêng chưa dừng; save đã ghi xong */
#else
  _exit(code);
#endif
}
