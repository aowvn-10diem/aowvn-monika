package vn.aow.monika.pc

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation

/*
 * Màu, chữ, bo góc theo đúng app/ui/theme/Theme.kt. Tệp đó gắn với Android nên chưa dùng thẳng được;
 * bước 1 (tách phần chung) sẽ gộp hai bên làm một và xóa tệp này.
 */
@Immutable
data class PcColors(
    val bg: Color, val surface: Color, val chip: Color, val chipText: Color,
    val text: Color, val textSecondary: Color, val track: Color, val isDark: Boolean,
    val danger: Color = Color(0xFFF25962),
)

private val Light = PcColors(
    bg = Color(0xFFF4F5F2), surface = Color.White, chip = Color(0xFFECEDEA), chipText = Color(0xFF353337),
    text = Color(0xFF181719), textSecondary = Color(0xFF737077), track = Color(0xFFE1E1DE), isDark = false,
)
private val Dark = PcColors(
    bg = Color(0xFF141315), surface = Color(0xFF1E1D1F), chip = Color(0xFF29272A), chipText = Color(0xFFE6E3E8),
    text = Color.White, textSecondary = Color(0xFFC8C5CB), track = Color(0xFF343236), isDark = true,
)

/** Manrope là font biến thiên; Compose Desktop không nhận độ đậm nên tạo sẵn từng bản bằng Skia. */
private fun manrope(weight: Float): FontFamily {
    val bytes = checkNotNull(PcType::class.java.getResourceAsStream("/manrope.ttf")) { "Thiếu manrope.ttf" }.use { it.readBytes() }
    val base = checkNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(bytes))) { "manrope.ttf hỏng" }
    return FontFamily(Typeface(base.makeClone(FontVariation("wght", weight))))
}

object PcType {
    private val normal = manrope(400f)
    private val semiBold = manrope(600f)
    private val bold = manrope(700f)

    val sectionTitle = TextStyle(fontFamily = bold, fontSize = 22.sp, lineHeight = 28.sp)
    val cardTitle = TextStyle(fontFamily = semiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = normal, fontSize = 15.sp, lineHeight = 21.sp)
    val caption = TextStyle(fontFamily = normal, fontSize = 13.sp, lineHeight = 18.sp) // 12 ở Android; màn PC xa mắt hơn
    val button = TextStyle(fontFamily = semiBold, fontSize = 16.sp, lineHeight = 20.sp)
}

object PcRadius {
    val medium = RoundedCornerShape(20.dp)
    val thumb = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(percent = 50)
}

fun primaryGradient(): Brush = Brush.linearGradient(
    0f to Color(0xFFFFB052), 0.5f to Color(0xFFFF7F78), 1f to Color(0xFFE95CC8),
    start = Offset(0f, 0f), end = Offset(500f, 180f),
)

val LocalPcColors = staticCompositionLocalOf { Light }

@Composable
fun PcTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(0xFFFF806E), background = c.bg, onBackground = c.text, surface = c.surface, onSurface = c.text, error = c.danger,
    )
    CompositionLocalProvider(LocalPcColors provides c) { MaterialTheme(colorScheme = scheme, content = content) }
}
