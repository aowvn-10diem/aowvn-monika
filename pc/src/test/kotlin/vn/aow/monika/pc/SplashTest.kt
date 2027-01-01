@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package vn.aow.monika.pc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.io.File

class SplashTest {
    @Test fun ve() {
        for ((w, h, n) in listOf(Triple(1120, 760, "a"), Triple(560, 800, "b"))) {
            val s = ImageComposeScene(w, h, Density(1f)) { MonikaTheme(true) { SplashScene(1f, 0f, Modifier.fillMaxSize()) } }
            s.render(0); File("/tmp/art/$n.png").writeBytes(s.render(0).encodeToData(EncodedImageFormat.PNG)!!.bytes); s.close()
        }
    }
}
