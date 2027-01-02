/*
 * Aow Monika: phím, cần gạt và chạm đi thẳng từ luồng giao diện vào đây, lõi lấy ra ngay trước mỗi khung hình. Trước đây chúng xếp hàng
 * chung với việc của luồng vẽ nên phím tới lúc luồng vẽ đang chờ nhịp phải đợi thêm một khung.
 *
 * Chạm nhanh hơn một khung hình (bấm rồi nhả ngay) vẫn tới game: phần nhả để sang khung sau, trước đây cả hai cùng mất.
 */
#ifndef LIBRETRODROID_INPUTQUEUE_H
#define LIBRETRODROID_INPUTQUEUE_H

#include <algorithm>
#include <chrono>
#include <deque>
#include <mutex>
#include <vector>

namespace libretrodroid {

struct InputEvent {
    enum class Kind { KEY, MOTION, TOUCH };
    Kind kind;
    int port;
    int code;        // phím: mã phím; cần gạt: nguồn
    bool pressed;    // phím: đang bấm; chạm: ngón tay còn trong khung hình
    float x, y;
    std::chrono::steady_clock::time_point at;
};

class InputQueue {
public:
    void push(InputEvent event) {
        std::lock_guard<std::mutex> lock(mutex);
        if (events.size() >= MAX_EVENTS) events.pop_front(); // game đang đứng: bỏ sự kiện cũ nhất
        events.push_back(event);
    }

    void clear() {
        std::lock_guard<std::mutex> lock(mutex);
        events.clear();
    }

    /** Lấy các sự kiện cho khung sắp chạy. Gặp phím nhả mà chính nó vừa bấm trong khung này thì dừng, để phần còn lại cho khung sau. */
    std::vector<InputEvent> takeForFrame() {
        std::lock_guard<std::mutex> lock(mutex);
        std::vector<InputEvent> taken;
        while (!events.empty()) {
            const InputEvent& next = events.front();
            bool releasesFreshPress = next.kind != InputEvent::Kind::MOTION && !next.pressed
                && std::any_of(taken.begin(), taken.end(), [&](const InputEvent& e) {
                    return e.pressed && e.kind == next.kind && e.port == next.port && e.code == next.code;
                });
            if (releasesFreshPress) break;
            taken.push_back(next);
            events.pop_front();
        }
        return taken;
    }

private:
    static constexpr size_t MAX_EVENTS = 256;
    std::mutex mutex;
    std::deque<InputEvent> events;
};

} // namespace libretrodroid

#endif // LIBRETRODROID_INPUTQUEUE_H
