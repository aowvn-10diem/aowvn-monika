package vn.aow.monika.config

import kotlinx.serialization.Serializable

/** Trang chủ bản APK: các mục và thứ tự từ trên xuống. Bản Play không dùng. */
@Serializable
data class HomeConfig(
    /** Số bài ở thẻ lớn (vuốt ngang). */
    val heroCount: Int = 5,
    /** Số bài (hoặc game) tối đa mỗi kệ. */
    val shelfSize: Int = 10,
    /** Số kệ hệ máy tối đa; còn lại mở bằng nút "Xem tất cả hệ máy". */
    val maxShelves: Int = 6,
    /** Mỗi danh sách bài chỉ tải lại sau chừng này phút. */
    val refreshMinutes: Int = 15,
    val sections: List<HomeSection> = DEFAULT_HOME_SECTIONS,
)

/**
 * Một mục của Trang chủ. [type]: hero, notify, continue, latest, support, checkin, chips, shelf, daily, unplayed, community.
 * Loại app chưa biết thì bỏ qua.
 */
@Serializable
data class HomeSection(
    val type: String,
    /** Tên hiện trên màn; trống = tên mặc định (kệ: rút gọn từ [label]). */
    val title: String = "",
    /** Kệ (type = shelf): nhãn bài trên aow.vn. */
    val label: String = "",
    /** Kệ: hệ máy trong Thư viện tính là "hay chơi"; trống = các hệ khai [label] trong `systems`. */
    val systems: List<String> = emptyList(),
    /** Kệ: kiểu thẻ "cover" (bìa dọc), "wide" (ngang 16:9), "grid" (hai hàng thẻ nhỏ); trống = tự xen kẽ. */
    val style: String = "",
)

private fun shelf(title: String, label: String, vararg systems: String, style: String = "") =
    HomeSection("shelf", title, label, systems.toList(), style)

/** Mặc định khi config không có mục `home`. Nhãn kiểm với feed aow.vn ngày 22/12/2026. */
val DEFAULT_HOME_SECTIONS: List<HomeSection> = listOf(
    HomeSection("hero"),
    HomeSection("chips"),
    HomeSection("notify"),
    HomeSection("continue", "Tiếp tục chơi"),
    HomeSection("checkin"),
    HomeSection("latest", "Mới đăng"),
    HomeSection("daily", "Hôm nay chơi gì"),
    // Vị trí kệ đầu tiên thuộc về hệ hay chơi nhất, xem orderSections.
    shelf("Nintendo DS", "Game NDS Việt Hóa", "nds"),
    HomeSection("unplayed", "Có trong máy, chưa chơi"),
    shelf("Nintendo 3DS", "Game 3DS Việt Hoá", "3ds"),
    shelf("PSP", "Game PS & PSP Việt Hóa", "psp", "ps1"),
    shelf("Game Boy Advance", "Game GBA Việt Hóa", "gba"),
    shelf("Java", "Game Java Việt Hóa", "java", style = "grid"),
    shelf("PC", "Game PC Việt Hóa"),
    shelf("Android", "Game Android Việt Hóa", "apk"),
    shelf("RPG Maker", "RPGmaker Việt Hoá", "rpg2k", "rpgmv", "rgss"),
    shelf("Visual Novel", "Visual Novel Việt Hóa", "tyrano", "renpy", "onscripter"),
    HomeSection("support"),
    HomeSection("community", "Cộng đồng AowVN"),
)
