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
    /** Hình 3DS khi người chơi đổi bố cục khác hai màn xếp chồng: một màn (trên/dưới), màn lớn kèm màn nhỏ, cạnh nhau. */
    private val N3DS_OTHER = listOf(5f / 3f, 4f / 3f, 2f, 3f)
    /** 3DS dọc: dải trên cùng thấp hơn vì hình hai màn rất cao; vẫn vừa thanh tên game (10 + 52 dp). */
    const val N3DS_TOP_BAR_DP = 66
    /** 3DS dọc: chiều cao (dp) cụm phím cỡ thường, để hàng nút vai nằm dưới màn cảm ứng. */
    const val N3DS_PAD_DP = 330
    /** 3DS dọc: nhường chỗ cho phím thì hình vẫn giữ ít nhất bấy nhiêu cỡ thường. */
    const val N3DS_MIN_KEEP = .9f
    /** NDS dọc: chiều cao (dp) cụm phím cỡ thường kể cả thanh tên sát đáy, để không phím nào nằm trên màn cảm ứng. */
    const val NDS_PAD_DP = 300 + NDS_BOTTOM_BAR_DP
    /** NDS dọc trên máy thấp: hình vẫn giữ ít nhất bấy nhiêu cỡ thường, phần thiếu thì phím đè lên như trước. */
    const val NDS_MIN_KEEP = .75f
    /** Màn dọc: khung game cao tối đa bấy nhiêu phần chiều cao màn, phần còn lại cho phím ảo. */
    private const val PORTRAIT_MAX = 0.58f

    /** [scale] > 0 = khung đúng bội số nguyên điểm ảnh gốc; [grip] = bề ngang mỗi tay cầm ở màn ngang (0 = phím đè lên game). */
    data class Box(val left: Int, val top: Int, val width: Int, val height: Int, val scale: Int = 0, val grip: Int = 0)

    /**
     * Ngang: khung cao hết màn, nằm giữa; phím đang hiện ([padVisible]) thì thu vào giữa hai tay cầm nếu đủ chỗ, không thì
     * nhường dải đáy khi hình phủ kín (xem [CORNER_BOTTOM_DP]). Phím đang ẩn: phủ kín, nút hiện phím tự mờ.
     * [cutoutPx] = camera/tai thỏ lớn nhất ở hai cạnh bên. [native] = cỡ gốc (rộng, cao) khi kiểu hiển thị cần phóng theo
     * bội số nguyên. [stacked] = 3DS đang để hai màn xếp chồng (bố cục mặc định).
     */
    fun landscape(widthPx: Int, heightPx: Int, density: Float, cutoutPx: Int, layout: PadLayout, aspect: Float, padVisible: Boolean, native: List<Int>? = null, stacked: Boolean = true): Box {
        val grip = if (padVisible && GripFrame.allows(layout, stacked)) GripFrame.gripPx(widthPx, heightPx, density, cutoutPx, aspect) else 0
        val avail = widthPx - 2 * grip
        val shapes = when {
            layout == PadLayout.NDS -> NDS_WIDE
            layout == PadLayout.N3DS && !stacked -> N3DS_OTHER
            else -> listOf(aspect)
        }
        val room = if (padVisible && grip == 0 && shapes.any { !cornerFree(widthPx, heightPx, density, it) })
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

    /** Dọc: khung ngay dưới dải trên cùng; NDS sát mép trên, rộng hết màn (xem [DsFrame]). [insetTopPx] = thanh trạng thái/camera.
     * 3DS đang hiện phím: hình nhỏ đi vừa đủ (không quá 10%) để hàng nút vai không che màn cảm ứng.
     * NDS đang hiện phím: hình thu lại để phím nằm hẳn dưới màn cảm ứng (không quá 25%); ẩn phím là rộng hết màn. */
    fun portrait(widthPx: Int, heightPx: Int, density: Float, insetTopPx: Int, layout: PadLayout, aspect: Float, overlayPad: Boolean, native: List<Int>? = null, padVisible: Boolean = true): Box {
        val ds = layout == PadLayout.NDS
        val top = ((if (ds) DsFrame.TOP_GAP_DP else if (layout == PadLayout.N3DS) N3DS_TOP_BAR_DP else TOP_BAR_DP) * density).toInt() + insetTopPx
        val maxH = if (ds) {
            val whole = DsFrame.portraitHeight(widthPx, heightPx, top, (DsFrame.padReserveDp(overlayPad) * density).toInt(), aspect)
            if (overlayPad && padVisible) (heightPx - top - (NDS_PAD_DP * density).toInt()).coerceIn((whole * NDS_MIN_KEEP).toInt(), whole) else whole
        } else (heightPx * PORTRAIT_MAX).toInt()
        val n = native?.let { DisplayStyles.integerScale(widthPx, maxH, it[0], it[1]) } ?: 0
        if (n > 0 && native != null) return Box((widthPx - n * native[0]) / 2, top, n * native[0], n * native[1], n)
        val full = (widthPx / aspect).toInt().coerceAtMost(maxH)
        if (layout != PadLayout.N3DS || !padVisible) return Box(0, top, widthPx, full)
        return Box(0, top, widthPx, (heightPx - top - (N3DS_PAD_DP * density).toInt()).coerceIn((full * N3DS_MIN_KEEP).toInt(), full))
    }
}
