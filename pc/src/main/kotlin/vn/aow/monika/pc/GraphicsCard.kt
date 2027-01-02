package vn.aow.monika.pc

internal const val RENDER_API = "skiko.renderApi"
internal const val SOFTWARE = "SOFTWARE_FAST"

private fun skia(c: java.awt.Component): org.jetbrains.skiko.SkiaLayer? =
    c as? org.jetbrains.skiko.SkiaLayer ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull(::skia)

/** Skia kể: cách vẽ và tên card đồ họa. */
internal fun graphicsCard(c: java.awt.Component): String = skia(c)?.renderInfo.orEmpty()

/**
 * Chờ nhịp màn hình mỗi lần vẽ hay không. Lúc chơi thì không chờ: hình đã đến đều theo nhịp của game, chờ thêm thì mỗi hình xếp hàng tới gần một
 * nhịp, bấm phím thấy trễ. Cửa sổ do Windows ghép nên không bị xé hình. Lúc khác phải chờ, không thì hiệu ứng chuyển động vẽ liên tục hết sức máy.
 * Skiko không cho đổi giữa chừng nên sửa thẳng ô nhớ của nó; không sửa được thì như cũ.
 */
internal fun waitForScreen(window: java.awt.Component, on: Boolean) = runCatching {
    val layer = checkNotNull(skia(window))
    val settings = org.jetbrains.skiko.SkiaLayer::class.java.getDeclaredField("properties").apply { isAccessible = true }.get(layer)
    settings.javaClass.getDeclaredField("isVsyncEnabled").apply { isAccessible = true }.setBoolean(settings, on)
}.isSuccess

/** Không có card dùng được thì Skia tự vẽ, hoặc Windows đóng giả card bằng CPU ("Microsoft Basic Render Driver"). */
internal fun isSlow(card: String) = "SOFTWARE" in card || "Basic Render" in card
