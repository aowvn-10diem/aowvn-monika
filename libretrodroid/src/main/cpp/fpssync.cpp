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

#include <algorithm>
#include <cmath>
#include "fpssync.h"
#include "log.h"

namespace libretrodroid {

// Aow Monika: bản gốc có hai chỗ làm giật.
// - Khớp vsync (màn 60 Hz): mỗi lượt vẽ luôn chạy đúng một khung, nên mỗi lần Android chen ngang là game chậm hẳn đi chừng đó và
//   loa hụt tiếng. Nay game đuổi lại giờ thật bằng cách chạy thêm khung không lên màn.
// - Theo đồng hồ (màn 90, 120 Hz): máy quá tải thì mỗi lượt vẽ chạy hai khung, tốc độ game không tăng mà hình còn một nửa. Nay chỉ
//   chạy thêm khung khi máy dư sức.
unsigned FPSSync::advanceFrames() {
    auto now = std::chrono::steady_clock::now();

    if (lastFrame == MIN_TIME) {
        start();
        if (useVSync) return 1;
    }

    if (useVSync) return advanceWithVSync(now);

    long frames = std::max<long>((now - lastFrame) / sampleInterval, 1);
    if (frames > 1 && !canCatchUp()) {
        lastFrame = now;
        return 1;
    }
    lastFrame = lastFrame + sampleInterval * frames;

    return frames;
}

unsigned FPSSync::advanceWithVSync(TimePoint now) {
    double interval = 1000000.0 / screenRefreshRate;
    double elapsed = std::chrono::duration<double, std::micro>(now - lastFrame).count();
    lastFrame = now;
    watchLateSteps(elapsed, interval);

    // Máy tự đổi 60 → 90, 120 Hz khi chạm: mọi lượt đều đến sớm. Hàng đợi hình trả nhịp thì chỉ sớm vài lượt liền.
    earlySteps = elapsed < interval * 0.8 ? earlySteps + 1 : 0;

    // Tần số màn khai báo lệch thật một chút nên phải quên dần, không thì vài chục giây lại thừa một khung.
    // Trần ba khung: khựng dài (nạp cảnh, mở menu) thì bỏ qua, không tua vọt một đoạn.
    lag = std::clamp(lag * 0.98 + elapsed - interval, -interval, 3 * interval);

    // Hàng đợi hình của Android tự nuốt được một khung trễ rồi trả lại ngay ở các lượt sau: chờ xem có còn trễ thật không.
    lateSteps = lag > interval * 0.85 ? lateSteps + 1 : 0;
    bool cheapFrame = !gpuWorkHidden && averageCost < 0.5 * sampleInterval.count();
    spareFrames = std::min(spareFrames + (cheapFrame ? 1 : 0.1), MAX_SPARE_FRAMES);
    if (lateSteps < 3 || spareFrames < 1 || !canCatchUp()) return 1;

    spareFrames -= 1;
    lag -= interval;
    return 2;
}

bool FPSSync::canCatchUp() const {
    return averageCost < 0.8 * sampleInterval.count();
}

void FPSSync::reportFrameCost(Duration cost, bool hiddenGpuWork) {
    gpuWorkHidden = hiddenGpuWork;
    averageCost = averageCost == 0 ? cost.count() : averageCost * 0.9 + cost.count() * 0.1;
}

FPSSync::FPSSync(double contentRefreshRate, double screenRefreshRate) {
    this->contentRefreshRate = contentRefreshRate;
    this->screenRefreshRate = screenRefreshRate;
    this->useVSync = std::abs(contentRefreshRate - screenRefreshRate) < FPS_TOLERANCE;
    this->sampleInterval = std::chrono::microseconds((long) ((1000000L / contentRefreshRate)));
    reset();
}

void FPSSync::start() {
    LOGI("Starting game with fps %f on a screen with refresh rate %f. Using vsync: %d", contentRefreshRate, screenRefreshRate, useVSync);
    lastFrame = std::chrono::steady_clock::now();
}

void FPSSync::reset() {
    lastFrame = MIN_TIME;
    lag = 0;
    lateSteps = 0;
    earlySteps = 0;
    spareFrames = MAX_SPARE_FRAMES;
    missScore = 0;
    vsyncSteps = 0;
}

double FPSSync::getTimeStretchFactor() {
    return useVSync ? contentRefreshRate / screenRefreshRate : 1.0;
}

FPSSync::Start FPSSync::nextStart(bool pictureQueued) {
    if (lastFrame == MIN_TIME) return { Start::Kind::NOW, MIN_TIME };
    if (!useVSync) return { Start::Kind::AT_TIME, lastFrame };
    if (!pictureQueued) return { Start::Kind::AT_VSYNC, MIN_TIME };

    bool loose = averageCost > 0.75 * sampleInterval.count() || std::chrono::steady_clock::now() < looseUntil;
    if (wasLoose && !loose) queueDrain = true;
    wasLoose = loose;
    return { loose ? Start::Kind::NOW : Start::Kind::AT_VSYNC, MIN_TIME };
}

void FPSSync::watchLateSteps(double elapsed, double interval) {
    if (++vsyncSteps < 120 || wasLoose) return; // lúc mới vào game lõi và shader còn đang khởi động
    missScore = missScore * 0.99 + (elapsed > interval * 1.7 ? 1 : 0);
    if (missScore < 5) return;
    LOGI("Too many late frames, queueing pictures for %lld s", (long long) loosePeriod.count());
    missScore = 0;
    looseUntil = std::chrono::steady_clock::now() + loosePeriod;
    loosePeriod = std::min(loosePeriod * 2, std::chrono::seconds(240));
}

} //namespace libretrodroid
