package vn.aow.monika.runner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.skin.*
import vn.aow.monika.ui.TestApp

/** Gói giao diện áp lên bàn phím game Java. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class J2mePadSkinTest {
    @Test fun keysMapToGroups() {
        assertEquals(JavaKey.OK, JavaKey.of(-5))
        (-4..-1).forEach { assertEquals(JavaKey.ARROW, JavaKey.of(it)) }
        ("0123456789*#").forEach { assertEquals(JavaKey.DIGIT, JavaKey.of(it.code)) }
        listOf(-6, -7, -8, 0).forEach { assertEquals(JavaKey.OTHER, JavaKey.of(it)) }
    }

    private fun paint(d: android.graphics.drawable.Drawable) = Bitmap.createBitmap(76, 78, Bitmap.Config.ARGB_8888)
        .also { d.setBounds(0, 0, 76, 78); d.alpha = 255; d.draw(Canvas(it)) }

    @Test fun colorsBackdropAndInk() {
        val skin = JavaSkin(LoadedSkin(PadSkin(colors = mapOf("*" to "#202020", "face-right" to "#FFE000"),
            views = mapOf("*/doc" to PadView(backgroundColor = "#112233"))), emptyMap()))
        assertEquals(Color.WHITE, skin.face(53)!!.ink)
        assertEquals(0xFF181719.toInt(), skin.face(-5)!!.ink)
        assertEquals(0xFFFFE000.toInt(), paint(skin.face(-5)!!.pressed).getPixel(38, 40))
        assertEquals(0xFF112233.toInt(), paint(skin.backdrop(false)!!).getPixel(5, 5))
        assertNull(skin.backdrop(true))
    }

    @Test fun imagesWinAndDimWhenPressed() {
        val red = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val skin = JavaSkin(LoadedSkin(PadSkin(images = mapOf("face-left" to "n.png")), mapOf("n.png" to red.asImageBitmap())))
        val digit = skin.face(49)!!
        assertTrue(digit.outlined)
        assertEquals(Color.RED, paint(digit.normal).getPixel(38, 39))
        assertEquals(0xB0, Color.red(paint(digit.pressed).getPixel(38, 39)))
        assertNull(skin.face(-5)) // Gói không có hình cho phím này thì giữ phím mặc định.
    }
}
