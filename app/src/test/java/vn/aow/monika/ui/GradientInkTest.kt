package vn.aow.monika.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.ui.theme.GradientInk
import vn.aow.monika.ui.theme.PrimaryStops

/** Chữ trên nút cam hồng (sếp chọn mực đen, 02/01): đọc được ở mọi điểm của dải màu, không chỉ ở hai đầu. */
class GradientInkTest {
    @Test fun inkIsReadableAlongTheWholeGradient() {
        PrimaryStops.toList().zipWithNext().forEach { (a, b) ->
            for (i in 0..10) {
                val face = lerp(a.second, b.second, i / 10f)
                val ratio = (face.luminance() + 0.05f) / (GradientInk.luminance() + 0.05f)
                assertTrue("điểm $i giữa ${a.first} và ${b.first}: $ratio", ratio >= 4.5f)
            }
        }
    }
}
