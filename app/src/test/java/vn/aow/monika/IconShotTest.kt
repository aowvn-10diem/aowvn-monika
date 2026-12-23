package vn.aow.monika

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.ui.TestApp
import java.io.File

/** Vẽ icon app (nền + cáo sau tay cầm) ra PNG để soát bằng mắt: app/build/screenshots/icon-*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class IconShotTest {
    @Test fun renderIcon() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val size = 432
        fun draw(vararg ids: Int): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            ids.forEach { id -> ContextCompat.getDrawable(ctx, id)!!.apply { setBounds(0, 0, size, size) }.draw(c) }
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        val full = draw(R.drawable.monika_adaptive_background, R.drawable.monika_adaptive_foreground)
        File(dir, "icon-adaptive.png").outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val mono = draw(R.drawable.monika_monochrome)
        File(dir, "icon-mono.png").outputStream().use { mono.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val splash = draw(R.drawable.monika_splash_icon)
        File(dir, "icon-splash.png").outputStream().use { splash.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val stat = draw(R.drawable.ic_stat_monika)
        File(dir, "icon-stat.png").outputStream().use { stat.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Tọa độ gốc 512, tâm (256,262), co 0.118 về 108dp rồi vẽ ở 432px (x4).
        fun at(x: Int, y: Int) = android.graphics.Color.alpha(mono.getPixel((x - 256).times(0.472).plus(216).toInt(), (y - 262).times(0.472).plus(216).toInt()))
        assertTrue("trán cáo có nét", at(256, 160) > 200)
        assertTrue("mắt cáo trống", at(178, 256) < 40)
        assertTrue("khe giữa cáo và tay cầm trống", at(256, 313) < 40)
        assertTrue("thân tay cầm có nét", at(256, 370) > 200)
        assertTrue("nút điều hướng trống", at(154, 370) < 40)
        // Không nét nào ra ngoài vòng 36dp mà máy cắt tròn vẫn cho nhìn thấy.
        for (y in 0 until size step 4) for (x in 0 until size step 4) {
            val dx = x - 216.0; val dy = y - 216.0
            if (dx * dx + dy * dy > 144.0 * 144.0) assertTrue("nét ra ngoài vùng nhìn thấy: $x,$y", android.graphics.Color.alpha(mono.getPixel(x, y)) < 40)
        }
    }
}
