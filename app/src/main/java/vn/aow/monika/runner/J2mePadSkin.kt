package vn.aow.monika.runner

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.*
import ru.playsoftware.j2meloader.AowPadSkin
import vn.aow.monika.diag.MidletDiagnostics
import vn.aow.monika.skin.*

/**
 * Đưa giao diện tay cầm đang dùng sang bàn phím game Java: hình phím và nền. Vị trí, cỡ phím do trình sửa phím của game Java giữ.
 * Nạp lại mỗi lần mở game, trên luồng nền; chưa nạp xong thì bàn phím vẽ kiểu mặc định rồi đổi.
 */
object J2mePadSkin {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun install(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) { if (MidletDiagnostics.isMidletActivity(activity.javaClass.name)) load(activity.applicationContext) }
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })

    // diag: bỏ qua gói lỗi — bàn phím giữ kiểu mặc định, game vẫn chơi được.
    private fun load(context: Context) { scope.launch { AowPadSkin.set(runCatching { PadSkinStore.of(context).loadActive(JavaSkin.KEY)?.let(::JavaSkin) }.getOrNull()) } }
}

/** Phím game Java mượn hình và màu của nhóm nút nào trong gói. Phím gần vuông nên ảnh lấy từ các nút tròn. */
internal enum class JavaKey(val image: String, val color: String) {
    OK(PadIds.FACE_RIGHT, PadIds.FACE_RIGHT), ARROW(PadIds.FACE_TOP, PadIds.DPAD), DIGIT(PadIds.FACE_LEFT, PadIds.PILL), OTHER(PadIds.FACE_BOTTOM, PadIds.SHOULDER);

    companion object {
        /** Mã phím theo `javax.microedition.lcdui.Canvas`: -1…-4 mũi tên, -5 OK, 35/42/48–57 là # * và số. */
        fun of(code: Int) = when (code) { -5 -> OK; in -4..-1 -> ARROW; 35, 42, in 48..57 -> DIGIT; else -> OTHER }
    }
}

internal class JavaSkin(private val loaded: LoadedSkin) : AowPadSkin.Skin {
    private val faces = JavaKey.entries.associateWith(::build)
    private val backdrops = listOf(false, true).associateWith { landscape ->
        loaded.skin.view(KEY, landscape)?.takeIf { it.hasBackdrop }?.let { PadBackdrop(it, loaded.bitmap(it.background)?.asAndroidBitmap()) }
    }

    override fun face(keyCode: Int) = faces[JavaKey.of(keyCode)]
    override fun backdrop(landscape: Boolean): Drawable? = backdrops[landscape]

    private fun build(key: JavaKey): AowPadSkin.Face? {
        val skin = loaded.skin
        fun bitmap(id: String) = loaded.bitmap(skin.images[id])?.asAndroidBitmap()
        bitmap(key.image)?.let { image ->
            val down = bitmap(key.image + PadSkin.DOWN)
            return AowPadSkin.Face(ImageFace(image, false), ImageFace(down ?: image, down == null), Color.WHITE, true)
        }
        val color = Color.parseColor(skin.colors[key.color] ?: skin.colors[PadSkin.ANY] ?: return null)
        val ink = if (Color.luminance(color) > .45f) 0xFF181719.toInt() else Color.WHITE
        return AowPadSkin.Face(ColorFace(color, false), ColorFace(color, true), ink, false)
    }

    companion object { const val KEY = "java" }
}

private abstract class FaceDrawable : Drawable() {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Ảnh nút giữ đúng tỉ lệ, đặt giữa phím. [dim] = tối đi lúc nhấn khi gói không có ảnh nhấn riêng. */
private class ImageFace(private val image: Bitmap, dim: Boolean) : FaceDrawable() {
    private val to = RectF()
    init { if (dim) paint.colorFilter = LightingColorFilter(0xFFB0B0B0.toInt(), 0) }
    override fun draw(canvas: Canvas) {
        val scale = minOf(bounds.width() / image.width.toFloat(), bounds.height() / image.height.toFloat())
        val (w, h) = image.width * scale / 2 to image.height * scale / 2
        to.set(bounds.exactCenterX() - w, bounds.exactCenterY() - h, bounds.exactCenterX() + w, bounds.exactCenterY() + h)
        canvas.drawBitmap(image, null, to, paint)
    }
}

/** Phím màu có cạnh nổi, khớp chỗ đặt nhãn của ảnh phím gốc (mặt cao 65/78, nhấn lún 4). */
private class ColorFace(private val color: Int, private val down: Boolean) : FaceDrawable() {
    private val box = RectF()
    private fun mix(to: Int, part: Float) = androidx.core.graphics.ColorUtils.blendARGB(color, to, part)
    override fun draw(canvas: Canvas) {
        val unit = bounds.height() / 78f
        val face = 65 * unit
        val radius = face * .32f
        val alpha = paint.alpha
        fun part(top: Float, fill: Int) {
            box.set(bounds.left + 2 * unit, bounds.top + top, bounds.right - 2 * unit, bounds.top + top + face)
            paint.color = fill; paint.alpha = alpha
            canvas.drawRoundRect(box, radius, radius, paint)
        }
        part(8 * unit, mix(Color.BLACK, .35f))
        part(if (down) 7 * unit else 3 * unit, if (down) color else mix(Color.WHITE, .1f))
    }
}
