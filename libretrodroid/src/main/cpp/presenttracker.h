/*
 * Aow Monika: đo độ trễ thật từ lúc đọc phím (hoặc lúc người chơi bấm) tới lúc hình của khung đó lên màn, nhờ
 * EGL_ANDROID_get_frame_timestamps (Android 8 trở lên). Chỉ hỏi vài khung mỗi giây nên gần như không tốn gì.
 * Kết quả nằm trong dòng "perf": show_us = đọc phím → hình lên màn, key_us = ngón tay bấm → hình đầu tiên đã tính phím đó.
 */
#ifndef LIBRETRODROID_PRESENTTRACKER_H
#define LIBRETRODROID_PRESENTTRACKER_H

#include <EGL/egl.h>
#include <EGL/eglext.h>

#include <chrono>
#include <deque>
#include <optional>

namespace libretrodroid {

class PresentTracker {
public:
    typedef std::chrono::steady_clock Clock;

    struct Summary {
        long long showUs = 0;  // 0 = chưa đo được
        long long keyUs = 0;
        unsigned keys = 0;
    };

    /** Một phím vừa được lõi nhận; pressedAt là lúc Android giao phím cho app. */
    void onInputApplied(Clock::time_point pressedAt);

    /** Gọi trên luồng vẽ, ngay trước khi đưa hình đi. sampledAt = lúc lõi đọc phím cho khung này. */
    void beforeSwap(Clock::time_point sampledAt);

    /** Số đo từ lần gọi trước. */
    Summary take();

    /** Hình chờ ít nhất bao lâu từ lúc đưa đi tới lúc lên màn, xét 16 khung đo gần nhất; 0 = chưa đủ số. Lớn nghĩa là hàng đợi hình đang dồn. */
    long long takeShortestQueueUs();

    void reset();

private:
    struct Frame {
        EGLuint64KHR id;
        Clock::time_point sampledAt;
        Clock::time_point swappedAt;
        std::optional<Clock::time_point> pressedAt;
    };

    bool prepare(EGLDisplay display, EGLSurface surface);
    void collect(EGLDisplay display, EGLSurface surface);

    PFNEGLGETNEXTFRAMEIDANDROIDPROC getNextFrameId = nullptr;
    PFNEGLGETFRAMETIMESTAMPSANDROIDPROC getFrameTimestamps = nullptr;
    EGLSurface preparedSurface = EGL_NO_SURFACE;
    EGLint timestampName = 0;

    std::optional<Clock::time_point> firstPress;
    std::deque<Frame> waiting;
    unsigned sinceSample = 0;

    long long showTotal = 0, keyTotal = 0;
    long long shortestQueueUs = 0;
    unsigned queueSamples = 0;
    unsigned shown = 0, keys = 0;
};

} // namespace libretrodroid

#endif // LIBRETRODROID_PRESENTTRACKER_H
