package vn.aow.monika.ui

/** Chữ ở mã dùng chung mà hai bản phải viết khác nhau. Bản Play có tệp cùng tên trong src/play ([A65]). */
object FlavorText {
    const val PASSWORD_AT_END = " (thường ghi cuối bài viết)"
    const val PASSWORD_IN_POST = " (thường ghi trong bài viết)"
    const val ROM_SOURCE = " (thường ghi trong bài viết)"

    /** Nhãn mục game trong Cài đặt dung lượng; null = bản này không có loại game đó nên ẩn. */
    val downloadedGames: String? = "Game tải từ aow.vn"
    const val MEDIA = "Ảnh & bài viết"
    const val STORAGE_NOTE = "Dọn tự động chỉ xóa ảnh, bài viết và lõi. Game tải từ aow.vn chỉ bị dọn khi bạn bấm Dọn ngay bên dưới. Save game và game bạn tự thêm từ máy KHÔNG bao giờ bị xóa."
    const val AUTO_DELETE_NOTE = "Ảnh, bài viết và lõi không được mở trong khoảng thời gian này sẽ bị dọn tự động. Game được giữ nguyên."
    const val LIMIT_NOTE = "Dọn tự động áp dụng giới hạn cho ảnh, bài viết và lõi. Bấm Dọn ngay mới tính cả game và dọn game lâu không chơi sau cùng."
}
