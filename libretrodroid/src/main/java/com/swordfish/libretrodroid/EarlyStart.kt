package com.swordfish.libretrodroid

/**
 * Aow Monika: cho game chạy ngay trên luồng vẽ khi lõi vừa nạp xong, không chờ luồng giao diện. Lúc mở game, luồng giao diện thường
 * đang dựng phím ảo hơn một giây trên máy chậm, nên chờ nó báo "đang hiện" là hình đầu lên trễ đúng chừng ấy.
 * Luồng giao diện đến sau thì nhận lại việc chạy/dừng theo vòng đời như cũ.
 */
internal class EarlyStart {
    private var started = false

    /** Luồng vẽ, lõi vừa nạp xong: true = được chạy ngay. */
    @Synchronized fun begin(resumed: Boolean): Boolean {
        started = resumed
        return resumed
    }

    /** Luồng giao diện báo màn chơi đang hiện: true = game đã chạy sẵn, đừng khởi động lại. */
    @Synchronized fun consume(): Boolean = started.also { started = false }

    /** Ngay sau khi gắn vòng đời: true = game đã chạy sẵn mà người chơi rời màn trước đó, phải dừng lại. */
    @Synchronized fun leftBehind(resumed: Boolean): Boolean = (started && !resumed).also { started = false }
}
