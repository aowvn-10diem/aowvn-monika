package vn.aow.monika.config

import kotlinx.serialization.Serializable

/**
 * V135: đoán độ phân giải màn hình game Java (J2ME) khi mở lần đầu.
 * Chỉ dùng cho cấu hình MỚI của J2ME Loader — game đã có `config.json` (kể cả sếp đã chỉnh tay) thì không ghi đè.
 */
@Serializable
data class J2meScreenConfig(
    /** Thuộc tính trong JAD/manifest chứa kích thước game được thiết kế, theo thứ tự ưu tiên. */
    val attributes: List<String> = emptyList(),
    /** Độ phân giải điện thoại J2ME thường gặp ([rộng, cao]); dùng khi jar không khai báo mà có ảnh trùng khớp. */
    val presets: List<List<Int>> = emptyList(),
    /** Số tệp ảnh tối đa đọc trong jar khi đoán. */
    val maxImages: Int = 200,
    /** Số byte đầu mỗi tệp ảnh được đọc (đủ cho header PNG/GIF/JPEG); <= 0 = không đoán theo ảnh. */
    val maxImageBytes: Int = 128 * 1024,
    /** Không đoán được thì dùng kích thước này (mặc định cũ của J2ME Loader). */
    val defaultWidth: Int = 240,
    val defaultHeight: Int = 320,
)
