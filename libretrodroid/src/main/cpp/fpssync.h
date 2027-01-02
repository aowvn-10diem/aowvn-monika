/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */


#ifndef LIBRETRODROID_FPSSYNC_H
#define LIBRETRODROID_FPSSYNC_H

#include <chrono>
#include <thread>

namespace libretrodroid {

typedef std::chrono::steady_clock::time_point TimePoint;
typedef std::chrono::duration<long, std::micro> Duration;

class FPSSync {
public:
    FPSSync(double contentRefreshRate, double screenRefreshRate);
    ~FPSSync() { }

    void reset();
    unsigned advanceFrames();

    // Aow Monika: khung kế tiếp nên bắt đầu lúc nào. Chờ TRƯỚC khi đọc phím chứ không chờ giữa lúc vẽ xong và lúc đưa hình đi.
    struct Start {
        enum class Kind { NOW, AT_TIME, AT_VSYNC } kind;
        TimePoint at;
    };
    /** pictureQueued: lượt trước có đưa hình đi; không đưa thì hàng đợi hình không giữ nhịp hộ, phải tự chờ nhịp quét. */
    Start nextStart(bool pictureQueued);
    Duration getScreenInterval() const { return std::chrono::microseconds((long) (1000000 / screenRefreshRate)); }
    /** Đúng một lần sau khi đổi từ xếp hàng sang không xếp hàng: cần bỏ vài nhịp để hàng đợi vơi. */
    bool takeQueueDrain() { bool drain = queueDrain; queueDrain = false; return drain; }
    double getTimeStretchFactor();
    long long getFrameMicros() const { return sampleInterval.count(); }
    // Aow Monika: màn hình đang quét nhanh hơn hẳn mức máy khai báo, khớp vsync sẽ làm game chạy nhanh gấp rưỡi, gấp đôi.
    bool isScreenFasterThanDeclared() const { return earlySteps >= 30; }

    // Aow Monika: một khung của lõi vừa tốn bao lâu, để biết máy có dư sức chạy thêm khung đuổi hay không.
    // hiddenGpuWork: lõi vẽ bằng GPU, phần việc GPU của một khung không nằm trong số đo này.
    void reportFrameCost(Duration cost, bool hiddenGpuWork);

private:
    unsigned advanceWithVSync(TimePoint now);
    void watchLateSteps(double elapsed, double interval);
    bool canCatchUp() const;

    double screenRefreshRate;
    double contentRefreshRate;
    bool useVSync;
    const double FPS_TOLERANCE = 5;

    const TimePoint MIN_TIME = TimePoint::min();
    void start();

    TimePoint lastFrame = MIN_TIME;
    Duration sampleInterval;

    double averageCost = 0; // µs một khung, trung bình trượt
    bool gpuWorkHidden = true;

    // Chỉ dùng khi khớp vsync: game đang chậm hơn giờ thật bao nhiêu µs, và đã chậm bao nhiêu lượt liền.
    double lag = 0;
    unsigned lateSteps = 0;
    unsigned earlySteps = 0;
    // Số khung được chạy thêm, hồi 0,1 mỗi lượt: đủ xóa các lần khựng lẻ, nhưng lõi vẽ bằng GPU trên máy nghẽn GPU thì không bị
    // bắt vẽ gấp đôi mãi. Lõi vẽ bằng CPU mà nhẹ thì hồi đủ mỗi lượt: màn lên hình chậm, game vẫn giữ đúng tốc độ và đủ tiếng.
    double spareFrames = MAX_SPARE_FRAMES;
    static constexpr double MAX_SPARE_FRAMES = 4;

    // Máy trễ nhịp nhiều thì cho xếp sẵn hình như cũ: trễ tay hơn nhưng không giật. Sau một quãng thì thử lại, quãng sau dài gấp đôi.
    double missScore = 0;
    unsigned vsyncSteps = 0;
    TimePoint looseUntil = MIN_TIME;
    std::chrono::seconds loosePeriod { 30 };
    bool wasLoose = false;
    bool queueDrain = false;
};

}


#endif //LIBRETRODROID_FPSSYNC_H
