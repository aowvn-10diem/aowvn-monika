// Nhịp quét của màn giả thay cho Choreographer của Android.
#include "gia.h"
#include "vsyncgate.h"

namespace libretrodroid {
bool VsyncGate::waitNext(std::chrono::microseconds timeout) { return gia::screen.on && gia::screen.waitTick(seen, timeout.count()); }
} // namespace libretrodroid
