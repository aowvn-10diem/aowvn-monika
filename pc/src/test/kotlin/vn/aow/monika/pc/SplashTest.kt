@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package vn.aow.monika.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.imageio.ImageIO

class SplashTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun Image.hash() = Bitmap.makeFromImage(this).readPixels().contentHashCode()

    /** Chạy màn chào thật theo đồng hồ giả, trả về mili giây mà nó tự đóng. */
    private fun play(motion: Boolean, seenFor: Long = 0, slow: Boolean = false, each: (Int, Image) -> Unit = { _, _ -> }): Int {
        var done = -1
        var now = 0
        val scene = ImageComposeScene(600, 400, Density(1f)) { MonikaTheme(true) { Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalSlowGraphics provides slow) { Splash(motion, seenFor = seenFor) { if (done < 0) done = now } }
        } } }
        try {
            val start = System.nanoTime()
            while (done < 0 && now < 5_000) {
                now = ((System.nanoTime() - start) / 1_000_000).toInt()
                each(now, scene.render(now * 1_000_000L))
                Thread.sleep(15)
            }
        } finally { scene.close() }
        return done
    }

    @Test fun leavesByItselfQuickly() {
        assertTrue("có hiệu ứng", play(motion = true) in 1_000..3_000)
        assertTrue("máy mở chậm, tranh đã hiện đủ lâu thì chỉ thoáng qua", play(motion = true, seenFor = 3_000) in 400..1_200)
        assertTrue("giảm chuyển động", play(motion = false) in 500..2_000)
        assertTrue("vẽ bằng CPU mà tranh đã hiện đủ lâu thì vào thẳng", play(motion = false, seenFor = 3_000, slow = true) in 0..400)
    }

    @Test fun standsStillWhenWindowsReducesMotion() {
        val seen = mutableSetOf<Int>()
        play(motion = false) { ms, image -> if (ms < 450 || seen.isEmpty()) seen += image.hash() }
        assertEquals("tranh phải đứng yên", 1, seen.size)
        seen.clear()
        play(motion = true) { _, image -> seen += image.hash() } // máy dựng chậm chỉ vẽ được vài hình
        assertTrue("bình thường thì tranh có chuyển động", seen.size > 2)
    }

    @Test fun startPicturesMatchWindowsScalesAndHaveRoundCorners() {
        val dir = tmp.newFolder("chao")
        drawSplashImages(dir)
        for ((name, width) in listOf("chao.png" to 720, "chao@125pct.png" to 900, "chao@150pct.png" to 1080, "chao@200pct.png" to 1440)) {
            val image = ImageIO.read(File(dir, name))
            assertEquals(name, width, image.width)
            assertEquals(name, width * 450 / 720, image.height)
            for (x in listOf(0, image.width - 1)) for (y in listOf(0, image.height - 1)) assertEquals("$name: góc phải trong suốt", 0, image.getRGB(x, y) ushr 24)
            assertEquals("$name: giữa tranh phải đặc", 255, image.getRGB(image.width / 2, image.height / 2) ushr 24)
            val colors = (0 until image.width step 9).flatMap { x -> (0 until image.height step 9).map { image.getRGB(x, it) } }.toSet()
            assertTrue("$name: tranh trống", colors.size > 200)
        }
    }

    @Test fun titleStaysReadableInSmallAndLargeWindows() {
        for ((w, h) in listOf(1120 to 760, 560 to 420, 560 to 900, 1920 to 1032)) {
            fun draw(rise: Float) = ImageComposeScene(w, h, Density(1f)) { MonikaTheme(true) { SplashScene(rise, 0f, Modifier.fillMaxSize()) } }.let { s ->
                try { s.render(0); s.render(0) } finally { s.close() }
            }
            val image = draw(1f)
            File(System.getProperty("anhChup")).apply { mkdirs() }.resolve("chao-${w}x$h.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            val bitmap = Bitmap.makeFromImage(image)
            val white = (0 until w).sumOf { x -> (h / 2 until h).count { bitmap.getColor(x, it) == -1 } }
            assertTrue("$w x $h: không thấy tên app", white > 300)
            val edge = (0 until h).count { bitmap.getColor(0, it) == -1 || bitmap.getColor(w - 1, it) == -1 }
            assertEquals("$w x $h: chữ chạm mép", 0, edge)
            assertNotEquals(draw(0f).hash(), image.hash())
        }
    }

    @Test fun windowsGetsTheRightEdgeForResizing() {
        fun at(x: Int, y: Int) = WindowFrame.edgeAt(Offset(x.toFloat(), y.toFloat()), 400f, 300f, 17f)
        assertEquals("trái", 10, at(5, 150)); assertEquals("phải", 11, at(395, 150)); assertEquals("trên", 12, at(200, 5)); assertEquals("dưới", 15, at(200, 295))
        assertEquals(13, at(5, 20)); assertEquals(14, at(380, 5)); assertEquals(16, at(20, 295)); assertEquals(17, at(395, 295))
        assertNull("trong lòng cửa sổ", at(200, 150))
        assertNull("góc trong vẫn là nội dung", at(30, 30))
        assertNull("phóng to thì không có mép", WindowFrame.edgeAt(Offset(0f, 0f), 400f, 300f, 0f))
    }

    @Test fun shadowMarginIsNotSavedAsWindowSize() {
        val place = WindowPlace(100, 80, 1120, 760, false)
        assertEquals(WindowPlace(86, 66, 1148, 788, false), place.grow(FRAME_MARGIN))
        assertEquals(place, place.grow(FRAME_MARGIN).grow(-FRAME_MARGIN))
    }

    @Test fun frameChoiceIsRemembered() {
        val dir = tmp.newFolder("dl")
        assertTrue("mặc định bo góc", PcData(dir).roundFrame)
        PcData(dir).roundFrame = false
        assertEquals(false, PcData(dir).roundFrame)
        PcData(dir).roundFrame = true
        assertEquals(true, PcData(dir).roundFrame)
    }
}
