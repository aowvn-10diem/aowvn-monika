package vn.aow.monika.ui.ghep

/** Chuỗi màn Ghép bản Việt hóa (tiếng Việt; không có link ROM ở đâu cả). */
object GhepText {
    const val PACKED_MISMATCH = "Tệp bản vá trong gói không khớp mã kiểm tra. Hãy tải lại gói."
    const val TITLE = "Ghép bản Việt hóa"
    const val ANY_OF = "Có một trong các bản dưới đây là ghép được."
    const val WRONG_OUTPUT = "Ghép ra kết quả sai nên Monika đã xóa. Hãy tải lại gói."
    const val READING = "Đang đọc gói patch…"
    const val SCANNING = "Đang tìm ROM đúng bản trong máy…"
    const val PICK_FILE = "Chọn tệp ROM"
    const val PICK_FOLDER = "Chọn thư mục để quét"
    const val RESCAN = "Quét lại"
    const val CHOOSE_TITLE = "Có nhiều ROM trùng khớp"
    const val CHOOSE_BODY = "Chọn một tệp để ghép. ROM gốc luôn được giữ nguyên."
    const val READY_TITLE = "Đã tìm thấy ROM tương thích"
    const val READY_BODY = "Monika sẽ tự lưu game đã ghép Việt hóa trong Thư viện."
    const val APPLY = "Ghép ngay"
    const val PATCHING = "Đang ghép bản Việt hóa…"
    const val DONE_TITLE = "Xong rồi"
    const val FAILED_TITLE = "Chưa ghép được"
    const val INVALID_TITLE = "Không mở được gói patch"
    const val RETRY = "Thử lại"
    const val CLOSE = "Đóng"
    const val STOP_SCAN = "Dừng quét"
    const val WRONG_TITLE = "Chưa phải bản này rồi, vui lòng tìm lại bản game đúng quốc gia và Hash"
    const val WRONG_HASH = "Sai mã hash: khác bản nước hoặc tệp đã bị sửa."
    const val WRONG_SIZE = "Khác dung lượng: khác bản, bị cắt gọn hoặc đã bị sửa."
    const val WRONG_ARCHIVE = "Bên trong không có tệp ROM đúng bản."
    const val WRONG_BODY = "Không đúng phiên bản, Monika không thể ghép Việt hóa cho bạn được."
    const val MAX_WRONG_SHOWN = 3
    const val COPY_CRC = "Chép mã"
    const val COPIED = "Đã chép"
    const val SEND_CRC = "Gửi mã CRC32 này cho người làm gói để họ xem có thêm được bản của bạn không."

    fun crcLine(crc32: String): String = "CRC32 của tệp này: ${crc32.uppercase()}"

    fun wrongReason(r: WrongRom.Reason): String = when (r) {
        WrongRom.Reason.HASH -> WRONG_HASH
        WrongRom.Reason.SIZE -> WRONG_SIZE
        WrongRom.Reason.ARCHIVE -> WRONG_ARCHIVE
    }

    fun wrongShown(all: List<WrongRom>): List<WrongRom> = all.take(MAX_WRONG_SHOWN)

    fun wrongMore(all: List<WrongRom>): String? = (all.size - MAX_WRONG_SHOWN).takeIf { it > 0 }?.let { "và $it tệp khác." }

    const val SIGNED = "Gói do AowVN ký"
    const val UNSIGNED = "Gói không do AowVN ký. Chỉ dùng nếu bạn tin nơi gửi."

    const val HASH_LABEL = "Mã hash"
    const val FOLDER_HINT = "Chưa tìm thấy game. Chuyển tệp game vào một thư mục riêng, rồi chọn thư mục đó để quét."

    /** "Bạn cần tìm bản ROM: Mỹ (USA)" — gói không ghi nước thì dùng tên gợi ý. */
    fun needTitle(w: WantedRom): String {
        val ban = w.region.ifBlank { w.nameHint }
        return if (ban.isBlank()) "Bạn cần tìm bản ROM đúng mã hash" else "Bạn cần tìm bản ROM: $ban"
    }

    fun hashLine(w: WantedRom): String = buildList {
        w.crc32?.takeIf { it.isNotBlank() }?.let { add("CRC32 ${it.uppercase()}") }
        w.sha1?.takeIf { it.isNotBlank() }?.let { add("SHA-1 ${it.uppercase()}") }
    }.joinToString(" · ")
}
