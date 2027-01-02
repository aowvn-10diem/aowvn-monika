@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
package vn.aow.monika.pc
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import org.junit.Test
class TamDoTest {
    @Test fun t() {
        val shape = RoundedCornerShape(14.dp)
        val cases = linkedMapOf<String, Pair<Modifier, Modifier>>(
            "tron" to (Modifier.padding(14.dp) to Modifier),
            "clip" to (Modifier.padding(14.dp) to Modifier.clip(shape)),
            "shadow" to (Modifier.padding(14.dp).shadow(11.dp, shape, clip = false) to Modifier),
            "ca hai" to (Modifier.padding(14.dp).shadow(11.dp, shape, clip = false) to Modifier.clip(shape)),
            "ca hai + vien" to (Modifier.padding(14.dp).shadow(11.dp, shape, clip = false) to Modifier.clip(shape).border(1.dp, androidx.compose.ui.graphics.Color.White, shape)),
        )
        for ((name, m) in cases) {
            var n by mutableStateOf(0)
            ImageComposeScene(928, 668, Density(1f)) {
                Box(Modifier.fillMaxSize().then(m.first)) { Box(Modifier.fillMaxSize().then(m.second).background(androidx.compose.ui.graphics.Color.Black)) { Canvas(Modifier.fillMaxSize()) { n; drawRect(androidx.compose.ui.graphics.Color.Red, size = size / 2f) } } }
            }.use { s ->
                var t = 0L
                for (i in 0 until 80) { if (i == 40) t = System.nanoTime(); n++; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); s.render(i * 16_000_000L).close() }
                System.err.println("DO $name ${(System.nanoTime() - t) / 40e6} ms")
            }
        }
    }

    @Test fun p() {
        for ((w, h) in listOf(240 to 160, 640 to 480, 1280 to 960)) for (sharp in listOf(true, false)) for (clip in listOf(false, true)) {
            val px = ByteArray(w * h * 4) { (it * 7).toByte() }
            for (i in 3 until px.size step 4) px[i] = -1
            val image = org.jetbrains.skia.Image.makeRaster(org.jetbrains.skia.ImageInfo(w, h, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.OPAQUE), px, w * 4)
            val pic = Picture(image, 0, w.toFloat() / h)
            val surf = org.jetbrains.skia.Surface.makeRasterN32Premul(928, 668)
            if (clip) surf.canvas.clipRRect(org.jetbrains.skia.RRect.makeXYWH(14f, 14f, 900f, 640f, 14f), true)
            val at = fitPicture(androidx.compose.ui.geometry.Size(900f, 604f), h, pic.shape, ScreenFit.ORIGINAL).translate(androidx.compose.ui.geometry.Offset(14f, 50f))
            val soft = Enlarger()
            var t = 0L
            for (i in 0 until 60) { if (i == 30) t = System.nanoTime(); drawPicture(surf.canvas, pic, at, sharp, soft) }
            System.err.println("DO hinh $w net=$sharp clip=$clip ${(System.nanoTime() - t) / 30e6} ms")
        }
    }

    @Test fun k() {
        for (round in listOf(false, true)) for (active in listOf(true, false)) {
            var n by mutableStateOf(0)
            val frame = if (round) WindowFrame::class.java.declaredConstructors.first().apply { isAccessible = true }.newInstance(com.sun.jna.Pointer(1)) as WindowFrame else null
            ImageComposeScene(928, 668, Density(1f)) {
                MonikaTheme(dark = true) { MonikaFrame(frame, onArt = true) { Canvas(Modifier.fillMaxSize()) { n; drawRect(androidx.compose.ui.graphics.Color.Red, size = size / 2f) } } }
            }.use { s ->
                var t = 0L
                for (i in 0 until 80) { if (i == 40) t = System.nanoTime(); n++; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); s.render(i * 16_000_000L).close() }
                System.err.println("DO khung round=$round ${(System.nanoTime() - t) / 40e6} ms")
            }
        }
    }
}
