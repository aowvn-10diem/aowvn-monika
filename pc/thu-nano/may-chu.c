/* Máy chủ libretro tối giản chỉ để thử nano_j2me: cùng giao thức với trình chạy game Java (F gửi hình, K nhận phím) để hai bên đo bằng một bài.
 *   may-chu <lõi.dll> <game.jar> <thư mục save>      mở hình bằng stdout, phím bằng stdin, nhật ký ra stderr */
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <pthread.h>
#include "libretro.h"
#ifdef _WIN32
#include <windows.h>
#include <fcntl.h>
#include <io.h>
#include <psapi.h>
#define lay(t) ((void *)GetProcAddress((HMODULE)lib, t))
static double gio(void) { LARGE_INTEGER a, b; QueryPerformanceCounter(&a); QueryPerformanceFrequency(&b); return 1000.0 * a.QuadPart / b.QuadPart; }
static void ngu(double ms) { if (ms > 0) Sleep((DWORD)ms); }
#else
#include <dlfcn.h>
#include <time.h>
#define lay(t) dlsym(lib, t)
static double gio(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec / 1e6; }
static void ngu(double ms) { if (ms > 0) { struct timespec t = {(time_t)(ms / 1e3), (long)((ms - 1e3 * (long)(ms / 1e3)) * 1e6)}; nanosleep(&t, 0); } }
#endif

static void *lib;
static const char *noi_luu;
static enum retro_pixel_format dang = RETRO_PIXEL_FORMAT_0RGB1555;
static retro_keyboard_event_t ban_phim;
static volatile bool dung_lai;
static uint8_t *truoc, *goi;
static size_t cua_truoc;
static unsigned long am, am_co;
static pthread_mutex_t khoa = PTHREAD_MUTEX_INITIALIZER;
static struct { int phim; bool xuong; } cho[256];
static unsigned vao, lay_ra;

static void RETRO_CALLCONV ghi(enum retro_log_level muc, const char *f, ...) { va_list a; (void)muc; va_start(a, f); vfprintf(stderr, f, a); va_end(a); }

static bool RETRO_CALLCONV moi_truong(unsigned lenh, void *d) {
    switch (lenh) {
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: if (getenv("MAY_CHU_HE")) { *(const char **)d = getenv("MAY_CHU_HE"); return true; }
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: *(const char **)d = noi_luu; return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: dang = *(enum retro_pixel_format *)d; return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: ((struct retro_log_callback *)d)->log = ghi; return true;
    case RETRO_ENVIRONMENT_SET_KEYBOARD_CALLBACK: ban_phim = ((struct retro_keyboard_callback *)d)->callback; return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: { /* MAY_CHU_CHON="khóa=giá trị" đổi một tùy chọn của lõi */
        struct retro_variable *b = d; const char *e = getenv("MAY_CHU_CHON"); size_t n = strlen(b->key);
        b->value = e && !strncmp(e, b->key, n) && e[n] == '=' ? e + n + 1 : NULL;
        return b->value != NULL;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *(bool *)d = false; return true;
    case RETRO_ENVIRONMENT_SHUTDOWN: dung_lai = true; return true;
    default: return false;
    }
}

static void RETRO_CALLCONV hinh(const void *d, unsigned w, unsigned h, size_t p) {
    if (!d || d == RETRO_HW_FRAME_BUFFER_VALID) return;
    size_t cua = 17 + 4 * (size_t)w * h;
    uint32_t *o;
    if (cua != cua_truoc) { truoc = realloc(truoc, cua); goi = realloc(goi, cua + 3) ; memset(truoc, 1, cua); cua_truoc = cua; }
    static uint32_t *tam; static size_t co_tam;
    if (co_tam != cua) tam = realloc(tam, cua), co_tam = cua;
    o = tam;
    for (unsigned y = 0; y < h; y++) {
        const uint8_t *s = (const uint8_t *)d + y * p;
        for (unsigned x = 0; x < w; x++, o++) {
            if (dang == RETRO_PIXEL_FORMAT_XRGB8888) *o = ((const uint32_t *)s)[x] | 0xFF000000u;
            else { unsigned v = ((const uint16_t *)s)[x]; *o = 0xFF000000u | ((v >> 11) * 255 / 31) << 16 | ((v >> 5 & 63) * 255 / 63) << 8 | (v & 31) * 255 / 31; }
        }
    }
    memcpy(goi + 17, tam, cua - 17);
    if (!memcmp(goi + 17, truoc + 17, cua - 17)) return;
    memcpy(truoc + 17, goi + 17, cua - 17);
    uint32_t n = (uint32_t)(cua - 5); uint16_t a = (uint16_t)w, b = (uint16_t)h; float ti = (float)w / h;
    goi[0] = 'F'; memcpy(goi + 1, &n, 4); memcpy(goi + 5, &a, 2); memcpy(goi + 7, &b, 2); goi[9] = 1; goi[10] = 0; goi[11] = goi[12] = 0; memcpy(goi + 13, &ti, 4);
    if (fwrite(goi, 1, cua, stdout) != cua) dung_lai = true;
    fflush(stdout);
}

static size_t RETRO_CALLCONV tieng(const int16_t *d, size_t n) { am += n; for (size_t i = 0; i < 2 * n; i++) if (d[i] > 64 || d[i] < -64) am_co++; return n; }
static void RETRO_CALLCONV tieng1(int16_t a, int16_t b) { int16_t x[2] = {a, b}; tieng(x, 1); }
static void RETRO_CALLCONV hoi(void) {}
static int16_t RETRO_CALLCONV nut(unsigned a, unsigned b, unsigned c, unsigned d) { (void)a; (void)b; (void)c; (void)d; return 0; }

/* Cùng thứ tự với PhoneKey trong JavaStage.kt. */
static const unsigned MA[] = {RETROK_UP, RETROK_DOWN, RETROK_LEFT, RETROK_RIGHT, RETROK_9, RETROK_7, RETROK_0, RETROK_RETURN, RETROK_BACKSPACE, RETROK_TAB, RETROK_1, RETROK_3,
    RETROK_ASTERISK, RETROK_HASH, RETROK_2, RETROK_4, RETROK_6, RETROK_8, RETROK_5, RETROK_ESCAPE};

static void *nghe(void *x) {
    uint8_t dau[5], dl[64]; uint32_t n;
    while (fread(dau, 1, 5, stdin) == 5) {
        memcpy(&n, dau + 1, 4);
        if (n > sizeof dl || fread(dl, 1, n, stdin) != n || dau[0] == 'q') break;
        if (dau[0] == 'K' && dl[0] < sizeof MA / sizeof *MA) { pthread_mutex_lock(&khoa); cho[vao++ % 256].phim = dl[0]; cho[(vao - 1) % 256].xuong = dl[1]; pthread_mutex_unlock(&khoa); }
    }
    dung_lai = true;
    return x;
}

int main(int c, char **v) {
    struct retro_game_info game = {0};
    struct retro_system_av_info av = {0};
    pthread_t t;
    double t0 = gio(), ke, lau = 0;
    unsigned long luot = 0;
    if (c < 4) return 2;
#ifdef _WIN32
    _setmode(_fileno(stdout), _O_BINARY); _setmode(_fileno(stdin), _O_BINARY);
    timeBeginPeriod(1);
    lib = LoadLibraryA(v[1]);
#else
    lib = dlopen(v[1], RTLD_NOW);
#endif
    if (!lib) { fprintf(stderr, "không nạp được lõi\n"); return 3; }
    noi_luu = v[3];
#define HAM(ten) __typeof__(&retro_##ten) ten = (__typeof__(&retro_##ten))lay("retro_" #ten)
    HAM(set_environment); HAM(set_video_refresh); HAM(set_audio_sample); HAM(set_audio_sample_batch); HAM(set_input_poll); HAM(set_input_state);
    HAM(init); HAM(load_game); HAM(get_system_av_info); HAM(run); HAM(unload_game); HAM(deinit);
    set_environment(moi_truong); set_video_refresh(hinh); set_audio_sample(tieng1); set_audio_sample_batch(tieng); set_input_poll(hoi); set_input_state(nut);
    init();
    game.path = v[2];
    { FILE *f = fopen(v[2], "rb"); long n; fseek(f, 0, SEEK_END); n = ftell(f); rewind(f); game.data = malloc(n); game.size = n; if (fread((void *)game.data, 1, n, f) != (size_t)n) return 4; fclose(f); }
    if (!load_game(&game)) { fprintf(stderr, "[may-chu] lõi không nhận game\n"); return 91; }
    get_system_av_info(&av);
    fprintf(stderr, "[may-chu] nạp %.0f ms, %ux%u, %.2f hình mỗi giây\n", gio() - t0, av.geometry.base_width, av.geometry.base_height, av.timing.fps);
    pthread_create(&t, 0, nghe, 0);
    for (ke = gio(); !dung_lai; luot++) {
        for (;;) {
            int p = -1; bool x = false;
            pthread_mutex_lock(&khoa); if (lay_ra != vao) { p = cho[lay_ra % 256].phim; x = cho[lay_ra++ % 256].xuong; } pthread_mutex_unlock(&khoa);
            if (p < 0) break;
            if (ban_phim) ban_phim(x, MA[p], 0, 0);
        }
        double a = gio(); run(); a = gio() - a; if (a > lau) lau = a;
        ke += 1000.0 / (av.timing.fps > 1 ? av.timing.fps : 60); if (gio() > ke + 500) ke = gio(); ngu(ke - gio());
    }
    fprintf(stderr, "[may-chu] %lu lượt, lâu nhất %.0f ms, tiếng %lu mẫu, %lu mẫu có tiếng\n", luot, lau, am, am_co);
    unload_game(); deinit();
    return 0;
}
