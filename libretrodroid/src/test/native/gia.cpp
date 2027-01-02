#include "gia.h"

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "oboe/Oboe.h"
#include "achievements.h"
#include "vfs/vfs.h"
#include "microphone/microphoneinterface.h"

namespace gia {
Gl gl;
Speaker speaker;
std::string lastLog;
static CoreControl control;
extern "C" CoreControl* monika_core_control() { return &control; }

void pull(int32_t frames, int16_t* out) {
    static_cast<oboe::AudioStreamDataCallback*>(speaker.callback)->onAudioReady(static_cast<oboe::AudioStream*>(speaker.stream), out, frames);
}
// Rút tai nghe: Android đóng luồng cũ rồi báo lỗi ở một luồng riêng.
void unplug() {
    static_cast<oboe::AudioStreamErrorCallback*>(speaker.errorCallback)->onErrorAfterClose(static_cast<oboe::AudioStream*>(speaker.stream), oboe::Result::ErrorDisconnected);
}
} // namespace gia

// ---- log ----
static std::mutex logLock;
int __android_log_vprint(int, const char* tag, const char* fmt, va_list args) {
    char line[1024];
    vsnprintf(line, sizeof(line), fmt, args);
    std::lock_guard<std::mutex> lock(logLock);
    gia::lastLog = line;
    if (getenv("MONIKA_LOG")) fprintf(stderr, "[%s] %s\n", tag, line);
    return 0;
}
int __android_log_print(int level, const char* tag, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
    int r = __android_log_vprint(level, tag, fmt, args);
    va_end(args);
    return r;
}

// ---- Màn hình ----
namespace gia {
Screen screen;
static std::mutex screenLock;
static std::condition_variable screenChanged;
static std::thread screenThread;
static std::deque<uint64_t> queued;
static std::map<uint64_t, int64_t> shownAt;
static uint64_t nextFrame = 1;
static long ticks = 0;
static int64_t nanos(std::chrono::steady_clock::time_point t) { return std::chrono::duration_cast<std::chrono::nanoseconds>(t.time_since_epoch()).count(); }

void Screen::start(double hz) {
    on = true;
    screenThread = std::thread([this, hz] {
        auto interval = std::chrono::nanoseconds((int64_t) (1e9 / hz));
        auto at = std::chrono::steady_clock::now();
        for (bool running = true; running;) {
            at += interval;
            std::this_thread::sleep_until(at);
            std::lock_guard<std::mutex> lock(screenLock);
            running = on;
            ticks++;
            if (queued.empty()) repeated++;
            else { shownAt[queued.front()] = nanos(at + interval); queued.pop_front(); presented++; }
            screenChanged.notify_all();
        }
    });
}
void Screen::stop() {
    { std::lock_guard<std::mutex> lock(screenLock); on = false; }
    screenThread.join();
}
void Screen::swap() {
    std::unique_lock<std::mutex> lock(screenLock);
    screenChanged.wait(lock, [&] { return queued.size() < 2 || !on; });
    queued.push_back(nextFrame++);
}
bool Screen::waitTick(long& seen, int64_t timeoutUs) {
    std::unique_lock<std::mutex> lock(screenLock);
    bool ok = screenChanged.wait_for(lock, std::chrono::microseconds(timeoutUs), [&] { return ticks > seen; });
    seen = ticks;
    return ok;
}
static EGLBoolean frameId(EGLDisplay, EGLSurface, EGLuint64KHR* id) { std::lock_guard<std::mutex> lock(screenLock); *id = nextFrame; return EGL_TRUE; }
static EGLBoolean supported(EGLDisplay, EGLSurface, EGLint) { return EGL_TRUE; }
static EGLBoolean timestamps(EGLDisplay, EGLSurface, EGLuint64KHR id, EGLint, const EGLint*, EGLnsecsANDROID* out) {
    std::lock_guard<std::mutex> lock(screenLock);
    *out = shownAt.count(id) ? shownAt[id] : -2;
    return EGL_TRUE;
}
} // namespace gia
extern "C" {
EGLDisplay eglGetCurrentDisplay() { return gia::screen.on ? (EGLDisplay) 1 : EGL_NO_DISPLAY; }
EGLSurface eglGetCurrentSurface(EGLint) { return gia::screen.on ? (EGLSurface) 1 : EGL_NO_SURFACE; }
EGLBoolean eglSurfaceAttrib(EGLDisplay, EGLSurface, EGLint, EGLint) { return EGL_TRUE; }
__eglMustCastToProperFunctionPointerType eglGetProcAddress(const char* name) {
    std::string n = name;
    if (!gia::screen.on) return nullptr;
    if (n == "eglGetNextFrameIdANDROID") return (__eglMustCastToProperFunctionPointerType) gia::frameId;
    if (n == "eglGetFrameTimestampsANDROID") return (__eglMustCastToProperFunctionPointerType) gia::timestamps;
    if (n == "eglGetFrameTimestampSupportedANDROID") return (__eglMustCastToProperFunctionPointerType) gia::supported;
    return nullptr;
}
}

// ---- GL: chỉ đếm ----
static GLuint nextId = 1;
static void gen(int& live, GLsizei n, GLuint* ids) { for (int i = 0; i < n; i++) ids[i] = nextId++; live += n; }
static void del(int& live, GLsizei n, const GLuint* ids) { for (int i = 0; i < n; i++) if (ids[i]) live--; }
extern "C" {
void glGenTextures(GLsizei n, GLuint* i) { gen(gia::gl.textures, n, i); }
void glDeleteTextures(GLsizei n, const GLuint* i) { del(gia::gl.textures, n, i); }
void glGenFramebuffers(GLsizei n, GLuint* i) { gen(gia::gl.framebuffers, n, i); }
void glDeleteFramebuffers(GLsizei n, const GLuint* i) { del(gia::gl.framebuffers, n, i); }
void glGenRenderbuffers(GLsizei n, GLuint* i) { gen(gia::gl.renderbuffers, n, i); }
void glDeleteRenderbuffers(GLsizei n, const GLuint* i) { del(gia::gl.renderbuffers, n, i); }
GLuint glCreateProgram() { gia::gl.programs++; return nextId++; }
void glDeleteProgram(GLuint p) { if (p) gia::gl.programs--; }
GLuint glCreateShader(GLenum) { gia::gl.shaders++; return nextId++; }
void glDeleteShader(GLuint s) { if (s) gia::gl.shaders--; }
static GLint rowLength = 0;
static std::vector<uint8_t> lastPixels;
static int lastW = 0, lastH = 0;
static const bool keepPixels = getenv("HINH") != nullptr;
void glPixelStorei(GLenum name, GLint v) { if (name == GL_UNPACK_ROW_LENGTH) rowLength = v; }
void glTexSubImage2D(GLenum, GLint, GLint, GLint, GLsizei w, GLsizei h, GLenum, GLenum type, const void* data) {
    gia::gl.uploads++;
    if (!keepPixels) return;
    lastW = w; lastH = h;
    lastPixels.resize(w * h * 3);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        uint8_t* out = &lastPixels[(y * w + x) * 3];
        size_t at = y * (rowLength ? rowLength : w) + x;
        if (type == GL_UNSIGNED_SHORT_5_6_5) {
            uint16_t p = ((const uint16_t*) data)[at];
            out[0] = (p >> 11) << 3; out[1] = (p >> 5 & 63) << 2; out[2] = (p & 31) << 3;
        } else {
            const uint8_t* p = (const uint8_t*) data + at * 4; // XRGB8888
            out[0] = p[2]; out[1] = p[1]; out[2] = p[0];
        }
    }
}
void glDrawArrays(GLenum, GLint, GLsizei) { gia::gl.draws++; }
GLenum glCheckFramebufferStatus(GLenum) { return GL_FRAMEBUFFER_COMPLETE; }
void glGetShaderiv(GLuint, GLenum, GLint* v) { *v = 1; }
void glGetProgramiv(GLuint, GLenum, GLint* v) { *v = 1; }
const GLubyte* glGetString(GLenum) { return (const GLubyte*) "gia"; }
GLint glGetAttribLocation(GLuint, const GLchar*) { return 0; }
GLint glGetUniformLocation(GLuint, const GLchar*) { return 0; }
void glActiveTexture(GLenum) {}
void glAttachShader(GLuint, GLuint) {}
void glBindAttribLocation(GLuint, GLuint, const GLchar*) {}
void glBindBuffer(GLenum, GLuint) {}
void glBindFramebuffer(GLenum, GLuint) {}
void glBindRenderbuffer(GLenum, GLuint) {}
void glBindTexture(GLenum, GLuint) {}
void glClear(GLbitfield) {}
void glClearColor(GLfloat, GLfloat, GLfloat, GLfloat) {}
void glCompileShader(GLuint) {}
void glDetachShader(GLuint, GLuint) {}
void glDisable(GLenum) {}
void glDisableVertexAttribArray(GLuint) {}
void glEnableVertexAttribArray(GLuint) {}
void glFramebufferRenderbuffer(GLenum, GLenum, GLenum, GLuint) {}
void glFramebufferTexture2D(GLenum, GLenum, GLenum, GLuint, GLint) {}
void glGetProgramInfoLog(GLuint, GLsizei, GLsizei*, GLchar*) {}
void glGetShaderInfoLog(GLuint, GLsizei, GLsizei*, GLchar*) {}
void glLinkProgram(GLuint) {}
void glRenderbufferStorage(GLenum, GLenum, GLsizei, GLsizei) {}
void glShaderSource(GLuint, GLsizei, const GLchar* const*, const GLint*) {}
void glTexImage2D(GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void*) {}
void glTexParameteri(GLenum, GLenum, GLint) {}
void glTexStorage2D(GLenum, GLsizei, GLenum, GLsizei, GLsizei) {}
void glUniform1f(GLint, GLfloat) {}
void glUniform1i(GLint, GLint) {}
void glUniform2f(GLint, GLfloat, GLfloat) {}
void glUniform4f(GLint, GLfloat, GLfloat, GLfloat, GLfloat) {}
void glUseProgram(GLuint) {}
void glVertexAttribPointer(GLuint, GLint, GLenum, GLboolean, GLsizei, const void*) {}
void glViewport(GLint, GLint, GLsizei, GLsizei) {}
}

void gia::saveLastUpload(const char* path) {
    FILE* f = fopen(path, "wb");
    if (!f) return;
    fprintf(f, "P6 %d %d 255\n", lastW, lastH);
    fwrite(lastPixels.data(), 1, lastPixels.size(), f);
    fclose(f);
}

// ---- Loa ----
namespace oboe {
class FakeStream : public AudioStream {
public:
    explicit FakeStream(const AudioStreamBuilder& b) : AudioStream(b) { mSampleRate = gia::speaker.sampleRate; }
    Result requestStart() override { return Result::OK; }
    Result requestPause() override { return Result::OK; }
    Result requestFlush() override { return Result::OK; }
    Result requestStop() override { return Result::OK; }
    StreamState getState() override { return StreamState::Started; }
    Result waitForStateChange(StreamState, StreamState*, int64_t) override { return Result::OK; }
    bool isXRunCountSupported() const override { return false; }
    AudioApi getAudioApi() const override { return AudioApi::AAudio; }
    void updateFramesWritten() override {}
    void updateFramesRead() override {}
};
bool AudioStreamBuilder::isAAudioRecommended() { return true; }
Result AudioStreamBuilder::openManagedStream(ManagedStream& stream) {
    if (gia::speaker.failOpen) return Result::ErrorInternal;
    gia::speaker.opened++;
    gia::speaker.callback = getDataCallback();
    gia::speaker.errorCallback = getErrorCallback();
    gia::speaker.framesPerCallback = getFramesPerCallback();
    stream.reset(new FakeStream(*this));
    gia::speaker.stream = stream.get();
    return Result::OK;
}
LatencyTuner::LatencyTuner(AudioStream& stream) : mStream(stream), mMaxBufferSize(0) {}
Result LatencyTuner::tune() { return Result::OK; }
}

// ---- RetroAchievements, tệp ảo, micro: không dùng trong các test này ----
namespace libretrodroid {
retro_vfs_interface* VFS::getInterface() { return nullptr; }
void VFS::initialize(std::vector<VFSFile>) {}
void VFS::deinitialize() {}
retro_microphone_interface* MicrophoneInterface::getInterface() { return nullptr; }
Achievements::Achievements(Core* core, const Config& config) : core(core), config(config) {}
Achievements::~Achievements() = default;
void Achievements::start(const std::string&, const struct retro_memory_map*) {}
void Achievements::doFrame() {}
}
