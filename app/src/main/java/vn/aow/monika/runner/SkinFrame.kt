package vn.aow.monika.runner

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.ui.graphics.asAndroidBitmap
import vn.aow.monika.skin.*

/**
 * Áp phần "màn hình" và "nền" của giao diện tay cầm vào màn chơi: khung game đặt đúng chỗ người chơi chọn, nền vẽ ở nền của [root]
 * nên nằm SAU hình game (SurfaceView tự khoét lỗ xuyên qua).
 */
internal class SkinFrame(private val root: FrameLayout, private val ui: InGameState, private val layout: PadLayout) {
    private val plain: Drawable? = root.background
    private var shown: Pair<PadView, Bitmap?>? = null

    /** Khung game cuối cùng; [default] = khung app tự tính. Trả về đúng [default] khi giao diện không dời màn hình. */
    fun apply(default: FrameLayout.LayoutParams): FrameLayout.LayoutParams {
        val dm = root.resources.displayMetrics
        val w = root.width.takeIf { it > 0 } ?: dm.widthPixels
        val h = root.height.takeIf { it > 0 } ?: dm.heightPixels
        val landscape = w > h
        // Ngang mà đang ẩn phím thì hình phủ kín màn như thường lệ.
        val view = if (landscape && !ui.padVisible) null else ui.padView(layout, landscape)
        paint(view)
        val screen = view?.places?.get(PadIds.SCREEN)?.px(w, h)
        val lp = if (screen == null) default else FrameLayout.LayoutParams(screen.width.toInt(), screen.height.toInt(), Gravity.TOP or Gravity.START).apply {
            leftMargin = screen.left.toInt(); topMargin = screen.top.toInt()
        }
        val fw = if (lp.width == MATCH_PARENT) w else lp.width
        val fh = if (lp.height == MATCH_PARENT) h else lp.height
        val left = if (screen != null) lp.leftMargin else (w - fw) / 2
        ui.gameFrame = PxRect(left.toFloat(), lp.topMargin.toFloat(), fw.toFloat(), fh.toFloat())
        return lp
    }

    private fun paint(view: PadView?) {
        val bitmap = ui.skin?.bitmap(view?.background)?.asAndroidBitmap()
        val next = view?.takeIf { it.hasBackdrop }?.copy(places = emptyMap())?.to(bitmap)
        if (next == shown) return
        shown = next
        root.background = next?.let { (v, b) -> PadBackdrop(v, b) } ?: plain
    }
}

/** Nền sau tay cầm: ảnh (phủ kín hoặc kéo giãn) hoặc màu. */
class PadBackdrop(private val view: PadView, private val bitmap: Bitmap?) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val top = view.backgroundColor?.let(Color::parseColor) ?: Color.BLACK
        val bottom = view.backgroundColor2?.let(Color::parseColor) ?: top
        paint.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(b, paint)
        paint.shader = null
        val image = bitmap ?: return
        canvas.drawBitmap(image, if (view.stretch) null else cover(image.width, image.height, b.width(), b.height()), b, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE

    companion object {
        /** Phần giữa của ảnh vừa khít khung, giữ tỉ lệ. */
        fun cover(iw: Int, ih: Int, w: Int, h: Int): Rect {
            val scale = maxOf(w / iw.toFloat(), h / ih.toFloat())
            val cw = (w / scale).toInt().coerceIn(1, iw)
            val ch = (h / scale).toInt().coerceIn(1, ih)
            return Rect((iw - cw) / 2, (ih - ch) / 2, (iw + cw) / 2, (ih + ch) / 2)
        }
    }
}
