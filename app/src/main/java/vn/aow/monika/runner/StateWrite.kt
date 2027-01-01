package vn.aow.monika.runner

import java.io.File

/**
 * Kết quả lưu một ô state. Tách "lõi không cho lưu" khỏi "không ghi được ra máy" để người chơi biết phải làm gì:
 * trước đây máy hết chỗ cũng báo "Lõi này chưa hỗ trợ lưu trạng thái".
 */
internal enum class StateWrite {
    SAVED, UNSUPPORTED, NOT_WRITTEN;

    fun text(slot: Int): String = when (this) {
        SAVED -> "Đã lưu vào ô $slot"
        UNSUPPORTED -> "Lõi này chưa hỗ trợ lưu trạng thái"
        NOT_WRITTEN -> "Chưa lưu được ô $slot, bản lưu cũ còn nguyên. Kiểm tra chỗ trống của máy rồi thử lại."
    }

    companion object {
        /** Ghi nguyên tử: hỏng hay app bị tắt giữa chừng thì ô cũ vẫn nạp được. */
        fun store(file: File, bytes: ByteArray): StateWrite = when {
            bytes.isEmpty() -> UNSUPPORTED
            SramWriter.writeAtomic(file, bytes) -> SAVED
            else -> NOT_WRITTEN
        }
    }
}
