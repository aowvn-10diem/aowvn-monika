package vn.aow.monika.runner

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
