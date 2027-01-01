package vn.aow.monika.runner

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

/**
 * Màn ngang của bộ nút "Máy cầm tay Monika": hai tay cầm hai bên, khung game thu vào giữa.
 * Chỉ tính số (không phụ thuộc Android) để kiểm bằng JUnit.
 */
internal object GripFrame {
    /** Bề ngang tay cầm (dp): đủ cho D-pad 150 dp / cụm nút 156 dp, không rộng quá mức cần. */
    const val MIN_DP = 150
    const val MAX_DP = 200
    /** Game còn tối thiểu bấy nhiêu chiều cao so với khi phủ màn; thấp hơn thì để nút đè lên game. */
    private const val MIN_KEEP = .8f

    /**
     * NDS giữ kiểu đè: xoay ngang là hai màn cạnh nhau, không còn chỗ hai bên. 3DS chỉ có tay cầm khi hai màn xếp chồng
     * ([stacked], bố cục mặc định của lõi); bố cục khác đổi dáng hình nên cũng giữ kiểu đè.
     */
    fun allows(layout: PadLayout, stacked: Boolean = true) = layout != PadLayout.NDS && (layout != PadLayout.N3DS || stacked)

    /** Tùy chọn bố cục hai màn của lõi citra và giá trị mặc định (hai màn xếp chồng). */
    const val N3DS_LAYOUT_OPTION = "citra_layout_option"
    private const val N3DS_STACKED = "Default Top-Bottom Screen"

    /** Chưa chọn gì ([value] null) = mặc định của lõi. */
    fun isStacked(value: String?) = value == null || value == N3DS_STACKED

    /**
     * Giới hạn độ dời để cụm phím cỡ [content] (đã phóng [scale]), vốn đặt giữa khoảng [area], không vượt ra ngoài khoảng đó.
     */
    fun keepInside(offset: Offset, content: IntSize, scale: Float, area: IntSize): Offset {
        val x = ((area.width - content.width * scale) / 2f).coerceAtLeast(0f)
        val y = ((area.height - content.height * scale) / 2f).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    /**
     * Bề ngang (px) mỗi tay cầm; 0 = không đủ chỗ. [cutoutPx] = phần camera/tai thỏ lớn nhất ở hai cạnh bên,
     * cộng thêm vào tay cầm để game vẫn ở chính giữa. [aspect] = rộng/cao của hình game.
     */
    fun gripPx(widthPx: Int, heightPx: Int, density: Float, cutoutPx: Int, aspect: Float): Int {
        if (widthPx <= heightPx || heightPx <= 0 || aspect <= 0f) return 0
        val spare = (widthPx - (heightPx * aspect).toInt()) / 2 - cutoutPx
        val grip = spare.coerceIn((MIN_DP * density).toInt(), (MAX_DP * density).toInt()) + cutoutPx
        val inner = widthPx - 2 * grip
        if (inner <= 0) return 0
        val full = minOf(heightPx.toFloat(), widthPx / aspect)
        val framed = minOf(heightPx.toFloat(), inner / aspect)
        return if (framed >= full * MIN_KEEP) grip else 0
    }
}
