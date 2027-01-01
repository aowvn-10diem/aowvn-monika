package vn.aow.monika.runner

/**
 * Nhịp ghi SRAM định kỳ. Chụp chạy trên luồng dựng hình nên lượt nào lâu hơn [SLOW_NANOS] (nửa khung hình ở 60 fps,
 * quá mức đó dễ rớt khung) thì giãn gấp đôi, tối đa [MAX_MS]; nhanh lại thì rút dần về [BASE_MS]. Không dừng hẳn: vẫn
 * phải giữ được save khi lõi văng.
 */
internal object SramPacing {
    const val BASE_MS = 5_000L
    const val MAX_MS = 60_000L
    const val SLOW_NANOS = 8_000_000L

    fun next(current: Long, captureNanos: Long): Long =
        if (captureNanos > SLOW_NANOS) minOf(current * 2, MAX_MS) else maxOf(current / 2, BASE_MS)
}
