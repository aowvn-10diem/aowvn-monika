package vn.aow.monika.cheats

import java.io.File

/**
 * Đọc bộ nhớ đệm `.cht` đã tải về (thư mục `files/cheats-db`).
 *
 * #714 (phòng ngừa): bản trước đọc thẳng `cache.readText()`; đệm bị thay bằng thư mục, mất quyền đọc hoặc
 * đang bị ghi → IOException thoát ra coroutine của [CheatController.prepare] (không có
 * `CoroutineExceptionHandler`) → "uncaught exception" giết tiến trình khi mở game.
 * Ở đây lỗi đọc = "chưa có đệm": trả null để [CheatDb.fetch] tải lại, người chơi vẫn vào game bình thường.
 */
internal object CheatCache {

    /** Nội dung đệm, hoặc null khi chưa có đệm / không đọc được (lỗi báo qua [onError]). */
    fun read(file: File, onError: (String) -> Unit = {}): String? {
        if (!file.isFile) return null
        return try {
            file.readText()
            // diag: bỏ qua lỗi đọc đệm tại đây — báo onError (nơi gọi ghi Diagnostics) và tải lại như chưa có đệm.
        } catch (error: Exception) {
            onError(file.name + ": " + error.javaClass.simpleName + ": " + error.message.orEmpty().take(120))
            null
        }
    }
}
