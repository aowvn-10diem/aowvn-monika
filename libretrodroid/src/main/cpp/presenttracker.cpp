#include "presenttracker.h"

#include <algorithm>

#include "log.h"

namespace libretrodroid {

static constexpr unsigned SAMPLE_EVERY = 4;   // phím thì luôn đo, còn lại đo một phần tư số khung
static constexpr size_t MAX_WAITING = 8;      // Android chỉ nhớ vài khung gần nhất

static long long micros(PresentTracker::Clock::duration d) {
    return std::chrono::duration_cast<std::chrono::microseconds>(d).count();
}

void PresentTracker::onInputApplied(Clock::time_point pressedAt) {
    if (!firstPress) firstPress = pressedAt;
}

bool PresentTracker::prepare(EGLDisplay display, EGLSurface surface) {
    if (surface == preparedSurface) return timestampName != 0;
    preparedSurface = surface;
    timestampName = 0;
    waiting.clear();

    getNextFrameId = (PFNEGLGETNEXTFRAMEIDANDROIDPROC) eglGetProcAddress("eglGetNextFrameIdANDROID");
    getFrameTimestamps = (PFNEGLGETFRAMETIMESTAMPSANDROIDPROC) eglGetProcAddress("eglGetFrameTimestampsANDROID");
    auto isSupported = (PFNEGLGETFRAMETIMESTAMPSUPPORTEDANDROIDPROC) eglGetProcAddress("eglGetFrameTimestampSupportedANDROID");
    if (!getNextFrameId || !getFrameTimestamps || !isSupported) return false;
    if (!eglSurfaceAttrib(display, surface, EGL_TIMESTAMPS_ANDROID, EGL_TRUE)) return false;

    // Máy không báo lúc hình lên màn thì lấy lúc hệ thống nhận hình để ghép (sớm hơn khoảng một nhịp màn).
    for (EGLint name : { EGL_DISPLAY_PRESENT_TIME_ANDROID, EGL_COMPOSITION_LATCH_TIME_ANDROID }) {
        if (isSupported(display, surface, name)) { timestampName = name; break; }
    }
    LOGI("present-tracker source=%s", timestampName == EGL_DISPLAY_PRESENT_TIME_ANDROID ? "present" : timestampName ? "latch" : "none");
    return timestampName != 0;
}

void PresentTracker::beforeSwap(Clock::time_point sampledAt) {
    EGLDisplay display = eglGetCurrentDisplay();
    EGLSurface surface = eglGetCurrentSurface(EGL_DRAW);
    if (display == EGL_NO_DISPLAY || surface == EGL_NO_SURFACE || !prepare(display, surface)) {
        firstPress.reset();
        return;
    }
    collect(display, surface);

    if (!firstPress && ++sinceSample < SAMPLE_EVERY) return;
    sinceSample = 0;
    EGLuint64KHR id = 0;
    if (getNextFrameId(display, surface, &id)) {
        waiting.push_back({ id, sampledAt, Clock::now(), firstPress });
        if (waiting.size() > MAX_WAITING) waiting.pop_front();
    }
    firstPress.reset();
}

void PresentTracker::collect(EGLDisplay display, EGLSurface surface) {
    while (!waiting.empty()) {
        const Frame& frame = waiting.front();
        EGLnsecsANDROID at = EGL_TIMESTAMP_PENDING_ANDROID;
        bool known = getFrameTimestamps(display, surface, frame.id, 1, &timestampName, &at);
        if (known && at == EGL_TIMESTAMP_PENDING_ANDROID) return;
        if (known && at > 0) {
            // Đồng hồ của EGL ở đây là CLOCK_MONOTONIC, cùng đồng hồ với steady_clock.
            Clock::time_point shownAt { std::chrono::nanoseconds(at) };
            showTotal += micros(shownAt - frame.sampledAt);
            shown++;
            long long queueUs = micros(shownAt - frame.swappedAt);
            shortestQueueUs = queueSamples++ ? std::min(shortestQueueUs, queueUs) : queueUs;
            if (frame.pressedAt) {
                keyTotal += micros(shownAt - *frame.pressedAt);
                keys++;
            }
        }
        waiting.pop_front();
    }
}

PresentTracker::Summary PresentTracker::take() {
    Summary result;
    if (shown) result.showUs = showTotal / shown;
    if (keys) result.keyUs = keyTotal / keys;
    result.keys = keys;
    showTotal = keyTotal = 0;
    shown = keys = 0;
    return result;
}

long long PresentTracker::takeShortestQueueUs() {
    if (queueSamples < 16) return 0;
    queueSamples = 0;
    return shortestQueueUs;
}

void PresentTracker::reset() {
    firstPress.reset();
    waiting.clear();
    preparedSurface = EGL_NO_SURFACE;
    queueSamples = 0;
    take();
}

} // namespace libretrodroid
