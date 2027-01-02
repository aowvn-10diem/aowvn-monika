/*
 * Aow Monika: chờ nhịp quét của màn hình trước khi bắt đầu một khung. Không chờ thì luồng vẽ chạy trước và xếp sẵn hai hình trong hàng
 * đợi của Android: hình nào cũng lên màn trễ thêm hai nhịp (33 ms ở màn 60 Hz) so với lúc đọc phím.
 */
#ifndef LIBRETRODROID_VSYNCGATE_H
#define LIBRETRODROID_VSYNCGATE_H

#include <chrono>
#include <thread>

struct AChoreographer;

namespace libretrodroid {

class VsyncGate {
public:
    /**
     * Chờ nhịp quét đầu tiên kể từ lần gọi trước; nhịp đó đã qua thì về ngay. Chỉ gọi trên luồng vẽ.
     * Sai khi quá hạn hoặc máy không có nhịp quét.
     */
    bool waitNext(std::chrono::microseconds timeout);

private:
    bool prepare();
    void arm();
    static void onFrame(long nanos, void* gate);

    std::thread::id owner;
    AChoreographer* choreographer = nullptr;
    bool armed = false;
    bool fired = false;
    unsigned timeouts = 0;
    long seen = 0; // chỉ bản thử trên máy tính dùng
};

} // namespace libretrodroid

#endif // LIBRETRODROID_VSYNCGATE_H
