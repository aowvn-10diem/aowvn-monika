package vn.aow.monika.runner

/**
 * Khung đặt hình game trong màn chơi (px). Chỉ tính số, không phụ thuộc Android, để [RetroActivity] và test giao diện
 * dùng chung một phép tính: test biết đúng chỗ hình game nằm khi kiểm nút nào đè lên game.
 */
internal object GameFrame {
    /** Dải trên cùng (dp) dành cho thanh tên game và nút ẩn/hiện phím ở màn dọc; khung game bắt đầu ngay dưới dải này. */
    const val TOP_BAR_DP = 76
    /**
     * Màn ngang không có tay cầm: nút ẩn/hiện phím nằm sát góc trái dưới, cần một góc trống rộng [CORNER_SIDE_DP] (viền đen
     * bên trái) hoặc cao [CORNER_BOTTOM_DP] (viền đen dưới). Không có viền nào đủ thì khung game nhường dải đáy cao chừng đó.
     */
    const val CORNER_SIDE_DP = 62
    const val CORNER_BOTTOM_DP = 31
    /** Hình NDS khi xoay ngang: hai màn cạnh nhau, hoặc một màn lớn kèm hai màn nhỏ. */
    private val NDS_WIDE = listOf(DsFrame.ASPECT * 4f, 2f)
    /** Màn dọc: khung game cao tối đa bấy nhiêu phần chiều cao màn, phần còn lại cho phím ảo. */
    private const val PORTRAIT_MAX = 0.58f

    /** [scale] > 0 = khung đúng bội số nguyên điểm ảnh gốc; [grip] = bề ngang mỗi tay cầm ở màn ngang (0 = phím đè lên game). */
    data class Box(val left: Int, val top: Int, val width: Int, val height: Int, val scale: Int = 0, val grip: Int = 0)

    /**
     * Ngang: khung cao hết màn (trừ dải đáy khi hình phủ kín, xem [CORNER_BOTTOM_DP]), nằm giữa; đủ chỗ và [padVisible] thì thu vào giữa hai tay cầm. [cutoutPx] = camera/tai thỏ
     * lớn nhất ở hai cạnh bên. [native] = cỡ gốc (rộng, cao) khi kiểu hiển thị cần phóng theo bội số nguyên.
     */
    fun landscape(widthPx: Int, heightPx: Int, density: Float, cutoutPx: Int, layout: PadLayout, aspect: Float, padVisible: Boolean, native: List<Int>? = null): Box {
        val grip = if (padVisible && GripFrame.allows(layout)) GripFrame.gripPx(widthPx, heightPx, density, cutoutPx, aspect) else 0
        val avail = widthPx - 2 * grip
        val shapes = if (layout == PadLayout.NDS) NDS_WIDE else listOf(aspect)
        val room = if (grip == 0 && shapes.any { !cornerFree(widthPx, heightPx, density, it) })
            heightPx - (CORNER_BOTTOM_DP * density).toInt() else heightPx
        val n = native?.let { DisplayStyles.integerScale(avail, room, it[0], it[1]) } ?: 0
        if (n <= 0 || native == null) return Box(grip, 0, avail, room, 0, grip)
        val w = n * native[0]
        val h = n * native[1]
        return Box((widthPx - w) / 2, (room - h) / 2, w, h, n, grip)
    }

    /** Hình tỉ lệ [aspect] nằm giữa màn có chừa đủ góc trái dưới cho nút ẩn/hiện phím không. */
    private fun cornerFree(widthPx: Int, heightPx: Int, density: Float, aspect: Float): Boolean {
        val w = minOf(widthPx.toFloat(), heightPx * aspect)
        return (widthPx - w) / 2 >= CORNER_SIDE_DP * density || (heightPx - w / aspect) / 2 >= CORNER_BOTTOM_DP * density
    }

    /** Dọc: khung ngay dưới dải trên cùng; NDS sát mép trên, rộng hết màn (xem [DsFrame]). [insetTopPx] = thanh trạng thái/camera. */
    fun portrait(widthPx: Int, heightPx: Int, density: Float, insetTopPx: Int, layout: PadLayout, aspect: Float, overlayPad: Boolean, native: List<Int>? = null): Box {
        val ds = layout == PadLayout.NDS
        val top = ((if (ds) DsFrame.TOP_GAP_DP else TOP_BAR_DP) * density).toInt() + insetTopPx
        val maxH = if (ds) DsFrame.portraitHeight(widthPx, heightPx, top, (DsFrame.padReserveDp(overlayPad) * density).toInt(), aspect)
            else (heightPx * PORTRAIT_MAX).toInt()
        val n = native?.let { DisplayStyles.integerScale(widthPx, maxH, it[0], it[1]) } ?: 0
        if (n > 0 && native != null) return Box((widthPx - n * native[0]) / 2, top, n * native[0], n * native[1], n)
        return Box(0, top, widthPx, (widthPx / aspect).toInt().coerceAtMost(maxH))
    }
}
