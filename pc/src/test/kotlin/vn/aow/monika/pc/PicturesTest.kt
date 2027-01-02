package vn.aow.monika.pc

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class PicturesTest {
    private fun pixels(painter: @Composable () -> Painter): IntArray = ImageComposeScene(96, 96) { Image(painter(), null, Modifier.size(96.dp)) }.let { scene ->
        try { scene.render(0); Bitmap.makeFromImage(scene.render(0)).let { b -> IntArray(96 * 96) { b.getColor(it % 96, it / 96) ushr 24 } } } finally { scene.close() }
    }

    /** So độ đặc từng điểm ảnh, không so màu: màu do nơi dùng tô. */
    @Test fun `mọi biểu tượng vẽ giống hệt bộ đọc của Compose`() {
        val icons = File(PicturesTest::class.java.getResource("/icon")!!.toURI()).list()!!.toList() + "toan_man_hinh.xml"
        assertTrue("thiếu biểu tượng: $icons", icons.size > 15)
        for (name in icons.distinct()) {
            val drawn = pixels { picture("icon/$name") }
            assertTrue("$name trống", drawn.any { it == 255 })
            @Suppress("DEPRECATION")
            val compose = pixels { painterResource("icon/$name") }
            assertTrue("$name vẽ khác", drawn.indices.all { abs(drawn[it] - compose[it]) <= 1 }) // màu gốc khác đen nên có chỗ làm tròn lệch một nấc
        }
    }
}
