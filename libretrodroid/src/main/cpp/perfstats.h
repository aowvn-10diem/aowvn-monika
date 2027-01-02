/*
 * Aow Monika: số đo lúc chơi, mỗi 5 giây một dòng log. Máy ảo (scripts/do-giai-lap.py) và máy thật đọc cùng một dòng:
 *   perf secs=5.0 drawn=300 run=300 avg_us=2100 max_us=9800 slow=1 audio_missing=0
 * drawn = lượt vẽ, run = khung hình lõi đã chạy (tua nhanh thì lớn hơn drawn), avg/max = thời gian làm việc của một lượt
 * (không tính lúc chờ nhịp), slow = lượt lâu hơn một khung hình của game, audio_missing = mẫu âm thanh bị hụt (tiếng rè).
 * show_us, key_us, keys: độ trễ tới lúc hình lên màn, xem presenttracker.h.
 */

#ifndef LIBRETRODROID_PERFSTATS_H
#define LIBRETRODROID_PERFSTATS_H

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <string>

#include "presenttracker.h"

namespace libretrodroid {

class PerfStats {
public:
    typedef std::chrono::steady_clock Clock;

    void reset() { *this = PerfStats(); }

    /** Trả dòng số đo khi đủ một chu kỳ, chuỗi rỗng khi chưa tới. */
    std::string onStep(
        Clock::time_point begin,
        Clock::time_point end,
        unsigned framesRun,
        long long frameBudgetUs,
        unsigned long long audioMissing,
        PresentTracker& present
    ) {
        if (drawn == 0) {
            windowStart = begin;
            audioMissingStart = audioMissing;
        }

        long long workUs = std::chrono::duration_cast<std::chrono::microseconds>(end - begin).count();
        drawn++;
        run += framesRun;
        totalUs += workUs;
        maxUs = std::max(maxUs, workUs);
        if (workUs > frameBudgetUs) slow++;

        if (end - windowStart < PERIOD) return {};

        char line[260];
        auto latency = present.take();
        snprintf(
            line, sizeof(line),
            "perf secs=%.1f drawn=%u run=%u avg_us=%lld max_us=%lld slow=%u audio_missing=%llu show_us=%lld key_us=%lld keys=%u",
            std::chrono::duration<double>(end - windowStart).count(),
            drawn, run, totalUs / drawn, maxUs, slow, audioMissing - audioMissingStart,
            latency.showUs, latency.keyUs, latency.keys
        );
        reset();
        return line;
    }

private:
    static constexpr std::chrono::seconds PERIOD { 5 };

    Clock::time_point windowStart {};
    unsigned long long audioMissingStart = 0;
    unsigned drawn = 0;
    unsigned run = 0;
    unsigned slow = 0;
    long long totalUs = 0;
    long long maxUs = 0;
};

} //namespace libretrodroid

#endif //LIBRETRODROID_PERFSTATS_H
