package vn.aow.monika.ui.ghep

/* Kiểu thuần Kotlin của màn ghép, Monika PC dùng chung. */

/** Tệp đúng game nhưng không phải bản ROM gói cần. Monika không ghép vào tệp này. */
data class WrongRom(val name: String, val reason: Reason, /** CRC32 của tệp người chơi, để gửi người làm gói. */ val crc32: String? = null) {
    enum class Reason {
        /** Đúng dung lượng, sai mã hash. */
        HASH,
        /** Khác dung lượng nên không cần băm. */
        SIZE,
        /** Tệp nén mang tên game nhưng bên trong không có tệp nào đúng. */
        ARCHIVE,
    }
}

/** ROM tìm thấy trong máy (khớp hash). */
data class FoundRom(val uri: String, val name: String, val size: Long = 0)

/** Lỗi người chơi đọc được (gói hỏng, cần cập nhật Monika, patch sai hash…). */
class GhepException(message: String) : Exception(message)

/** Một ROM gốc mà gói patch chấp nhận (đã được lõi chuẩn hóa hash về chữ thường). */
data class WantedRom(
    val nameHint: String,
    val crc32: String? = null,
    val sha1: String? = null,
    val size: Long? = null,
    /** Số thứ tự đĩa (game nhiều đĩa); 1 = mặc định. */
    val disc: Int = 1,
    /** Nước phát hành cần dùng, đã viết cho người đọc (vd "Mỹ (USA)"); rỗng = gói không ghi. */
    val region: String = "",
)
