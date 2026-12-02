package vn.aow.monika.runner

import java.io.File

/**
 * Đọc tệp save SRAM (`.srm`) của lõi libretro mà không làm chết tiến trình.
 *
 * #714 (phòng ngừa): bản trước đọc thẳng `sramFile.readBytes()` trong `lifecycleScope.launch` không có
 * `CoroutineExceptionHandler`; tệp save mất quyền đọc, đang bị ghi, hoặc bị thay bằng thư mục → IOException
 * thoát ra coroutine → "uncaught exception" giết cả tiến trình ngay khi mở game.
 * Ở đây lỗi được đổi thành một giá trị ([Outcome.Unreadable]) để nơi gọi ghi Diagnostics rồi vào game với
 * bộ nhớ save trống — đúng như máy chưa từng có save.
 */
internal object SramLoad {

    sealed interface Outcome {
        /** Chưa có tệp save (máy mới) — chuyện bình thường, không phải lỗi. */
        data object Absent : Outcome

        /** Nội dung tệp save; so sánh theo nội dung (ByteArray của data class chỉ so tham chiếu). */
        class Loaded(bytes: ByteArray) : Outcome {
            val bytes: ByteArray = bytes.copyOf()

            override fun equals(other: Any?): Boolean = this === other || (other is Loaded && bytes.contentEquals(other.bytes))

            override fun hashCode(): Int = bytes.contentHashCode()
        }

        /** Có tệp nhưng không đọc được — chơi tiếp không có SRAM, cần ghi vệt để lập báo cáo. */
        data class Unreadable(val reason: String) : Outcome
    }

    /** Đọc [file]; mọi lỗi I/O đều trả về [Outcome.Unreadable], không ném ra ngoài. */
    fun read(file: File): Outcome {
        if (!file.exists()) return Outcome.Absent
        return try {
            Outcome.Loaded(file.readBytes())
            // diag: bỏ qua lỗi đọc tệp save tại đây — trả Unreadable để nơi gọi ghi Diagnostics rồi chơi tiếp không SRAM.
        } catch (error: Exception) {
            Outcome.Unreadable(describe(file, error))
        }
    }

    /** Mô tả ngắn để ghi vệt: chỉ tên tệp, không đưa đường dẫn tuyệt đối vào báo cáo. */
    fun describe(file: File, error: Throwable): String =
        file.name + ": " + error.javaClass.simpleName + ": " + error.message.orEmpty().take(120)
}
