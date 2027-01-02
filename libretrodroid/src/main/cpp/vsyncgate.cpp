#include "vsyncgate.h"

#include <android/choreographer.h>
#include <android/looper.h>

#include "log.h"

namespace libretrodroid {

static constexpr unsigned MAX_TIMEOUTS = 30;

// Mỗi luồng có Choreographer riêng. Android dựng lại luồng vẽ thì nhịp đã hẹn ở luồng cũ không bao giờ tới.
bool VsyncGate::prepare() {
    if (owner == std::this_thread::get_id()) return choreographer != nullptr;
    owner = std::this_thread::get_id();
    armed = fired = false;
    timeouts = 0;
    choreographer = ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS) ? AChoreographer_getInstance() : nullptr;
    LOGI("vsync-gate ready=%d", choreographer != nullptr);
    return choreographer != nullptr;
}

void VsyncGate::onFrame(long, void* gate) {
    auto self = static_cast<VsyncGate*>(gate);
    self->armed = false;
    self->fired = true;
}

void VsyncGate::arm() {
    if (armed) return;
    armed = true;
    AChoreographer_postFrameCallback(choreographer, &VsyncGate::onFrame, this);
}

bool VsyncGate::waitNext(std::chrono::microseconds timeout) {
    if (!prepare() || timeouts >= MAX_TIMEOUTS) return false;
    auto deadline = std::chrono::steady_clock::now() + timeout;
    arm();
    while (!fired) {
        auto left = std::chrono::duration_cast<std::chrono::milliseconds>(deadline - std::chrono::steady_clock::now()).count();
        if (left <= 0) break;
        ALooper_pollOnce((int) left, nullptr, nullptr, nullptr);
    }
    bool ok = fired;
    fired = false;
    timeouts = ok ? 0 : timeouts + 1;
    arm(); // hẹn ngay nhịp kế: khung này chạy quá một nhịp thì lần chờ sau về liền
    return ok;
}

} // namespace libretrodroid
