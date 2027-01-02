package vn.aow.monika.pc

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Ô game chưa có bìa phải cùng màu theo hệ trên điện thoại và máy tính: hai bên cùng bảng màu, cùng thứ tự. */
class SystemColorsTest {
    @Test fun paletteMatchesAndroid() {
        val theme = File(System.getProperty("themeAndroid"))
        val colors = Regex("""val (accent\w+): Color = Color\(0x(\w{8})\)""").findAll(theme.readText()).associate { it.groupValues[1] to it.groupValues[2] }
        val android = theme.parentFile.parentFile.resolve("screens/GamePlaceholder.kt").readText().substringAfter("val palettes = listOf(").substringBefore("\n    )")
        val theirs = Regex("""c\.(accent\w+)""").findAll(android).map { colors.getValue(it.groupValues[1]) }.toList()
        val mine = SYSTEM_COLORS.flatMap { listOf(it.first, it.second) }.map { "%08X".format(it.toArgb()) }
        assertEquals(8, theirs.size)
        assertEquals(theirs, mine)
    }

    @Test fun inkReadsOnEverySystemColor() {
        fun contrast(face: androidx.compose.ui.graphics.Color) = (face.lum() + 0.05) / (LightColors.controlInk.lum() + 0.05)
        for ((a, b) in SYSTEM_COLORS) for (face in listOf(a, b)) assertTrue("$face ${contrast(face)}", contrast(face) >= 4.5)
    }

    private fun androidx.compose.ui.graphics.Color.lum(): Double {
        fun f(x: Float) = if (x <= 0.03928f) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
        return 0.2126 * f(red) + 0.7152 * f(green) + 0.0722 * f(blue)
    }
}
