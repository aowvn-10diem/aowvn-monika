/*
 * SDL2 giả để ĐO tiếng của khung chơi trên máy không có loa (pc/dong-goi/do-toc-do.py, test-khung.py). Loa giả lấy tiếng đúng như loa thật:
 * mỗi 10 ms một lần, theo đồng hồ riêng chạy lệch MONIKA_LOA_LECH phần triệu. Thiếu tiếng lúc cần thì đếm là một lần ngắt. MONIKA_LOA_TEP là
 * tệp ghi lại những gì loa đã phát (số nguyên 16 bit, hai kênh). Chỉ có các hàm mà khung.c gọi. MONIKA_TAY_CAM=1
 * thì cắm một tay cầm giả: cứ 200 ms bấm rồi 200 ms nhả nút phải (A của libretro). GPLv3, AowVN.
 */
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#ifdef _WIN32
#include <windows.h>
#define API __declspec(dllexport)
static double now(void) { LARGE_INTEGER f, t; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&t); return (double)t.QuadPart / f.QuadPart; }
#else
#include <time.h>
#define API __attribute__((visibility("default")))
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
#endif

typedef struct { int freq; uint16_t format; uint8_t channels, silence; uint16_t samples, padding; uint32_t size; void *callback, *userdata; } AudioSpec;
static double rate, last, skew;
static int16_t *queue;
static size_t count, cap;
static bool playing, started, empty;
static long breaks;
static double missing;
static FILE *tape;

/** Loa lấy phần tiếng của mọi quãng 10 ms đã qua. */
static void play(void) {
  double t = now();
  for (; playing && t - last >= 0.01; last += 0.01) {
    size_t n = (size_t)(rate * 0.01 * skew + 0.5), have = n < count ? n : count;
    if (have) started = true;
    if (have < n && started) { missing += (n - have) / rate; if (!empty) breaks++; }
    empty = have < n;
    if (tape && started) { static const int16_t none[2]; fwrite(queue, 4, have, tape); for (size_t i = have; i < n; i++) fwrite(none, 4, 1, tape); }
    memmove(queue, queue + have * 2, (count - have) * 4);
    count -= have;
  }
}
static double number(const char *name, double other) { const char *v = getenv(name); return v ? atof(v) : other; }

API int SDL_Init(uint32_t what) { (void)what; return 0; }
API void SDL_Quit(void) {}
API int SDL_SetHint(const char *a, const char *b) { (void)a; (void)b; return 1; }
API const char *SDL_GetError(void) { return ""; }
API uint32_t SDL_OpenAudioDevice(const char *name, int capture, const AudioSpec *want, AudioSpec *have, int allow) {
  (void)name; (void)capture; (void)allow;
  if (have) *have = *want;
  rate = want->freq; skew = 1 + number("MONIKA_LOA_LECH", 200) / 1e6; count = 0; started = false; breaks = 0; missing = 0;
  const char *to = getenv("MONIKA_LOA_TEP");
  if (to && !tape) tape = fopen(to, "wb");
  return 2;
}
API void SDL_PauseAudioDevice(uint32_t d, int pause) { (void)d; play(); playing = !pause; last = now(); }
API void SDL_CloseAudioDevice(uint32_t d) {
  (void)d; play(); playing = false;
  fprintf(stderr, "[khung] tiếng: loa giả bị ngắt %ld lần, thiếu %.0f ms\n", breaks, missing * 1000);
  if (tape) { fclose(tape); tape = NULL; }
}
API void SDL_ClearQueuedAudio(uint32_t d) { (void)d; count = 0; }
API int SDL_QueueAudio(uint32_t d, const void *data, uint32_t size) {
  (void)d; play();
  if (count + size / 4 > cap) queue = realloc(queue, (cap = (count + size / 4) * 2) * 4);
  memcpy(queue + count * 2, data, size); count += size / 4;
  return 0;
}
API uint32_t SDL_GetQueuedAudioSize(uint32_t d) { (void)d; play(); return (uint32_t)count * 4; }
API int SDL_GetAudioDeviceStatus(uint32_t d) { (void)d; return playing ? 1 : 2; }
static bool pad(void) { return getenv("MONIKA_TAY_CAM") != NULL; }
API int SDL_NumJoysticks(void) { return pad(); }
API int SDL_IsGameController(int i) { (void)i; return 1; }
API int SDL_JoystickGetDeviceInstanceID(int i) { (void)i; return 7; }
API void *SDL_GameControllerOpen(int i) { (void)i; return &rate; }
API void SDL_GameControllerClose(void *c) { (void)c; }
API void SDL_GameControllerUpdate(void) {}
API void SDL_PumpEvents(void) {}
API int SDL_GameControllerGetAttached(void *c) { (void)c; return 1; }
API uint8_t SDL_GameControllerGetButton(void *c, int b) { (void)c; return b == 1 && (int)(now() * 5) % 2; }
API int16_t SDL_GameControllerGetAxis(void *c, int a) { (void)c; (void)a; return 0; }
API void *SDL_GameControllerGetJoystick(void *c) { return c; }
API int SDL_JoystickInstanceID(void *c) { (void)c; return 7; }
API int SDL_GameControllerRumble(void *c, uint16_t a, uint16_t b, uint32_t ms) { (void)c; (void)a; (void)b; (void)ms; return -1; }
API const char *SDL_GameControllerName(void *c) { (void)c; return "Tay cầm giả"; }
