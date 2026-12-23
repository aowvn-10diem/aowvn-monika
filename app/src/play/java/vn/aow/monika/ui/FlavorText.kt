package vn.aow.monika.ui

/** Bản Google Play ([A65]): không nhắc nơi lấy game, mật khẩu hay ROM. Cùng tên trường với tệp ở src/github. */
object FlavorText {
    const val PASSWORD_AT_END = ""
    const val PASSWORD_IN_POST = ""
    const val ROM_SOURCE = ""

    /** Bản Play chỉ có game người chơi tự thêm (không bao giờ bị dọn) nên ẩn mục game. */
    val downloadedGames: String? = null
    const val MEDIA = "Ảnh tạm"
    const val STORAGE_NOTE = "Dọn tự động chỉ xóa ảnh tạm và lõi. Save game và game bạn thêm từ máy KHÔNG bao giờ bị xóa."
    const val AUTO_DELETE_NOTE = "Ảnh tạm và lõi không được mở trong khoảng thời gian này sẽ bị dọn tự động. Game được giữ nguyên."
    const val LIMIT_NOTE = "Dọn tự động áp dụng giới hạn cho ảnh tạm và lõi."
}
