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
import kotlin.math.cos
import kotlin.math.sin

/*
 * Token Monika.* của bản PC: cùng tên, cùng giá trị với app/ui/theme/Theme.kt (PcThemeTest so từng màu).
 * Tệp đó gắn với Android nên chưa dùng thẳng được; bước tách phần chung sẽ gộp hai bên làm một và xóa tệp này.
 */
@Immutable
data class MonikaColors(
    val bg: Color, val surface: Color, val surfaceSoft: Color, val chip: Color, val chipText: Color,
    val text: Color, val textSecondary: Color, val track: Color, val isDark: Boolean,
    val accentCoral: Color = Color(0xFFFF806E),
    val danger: Color = Color(0xFFF25962),
    /** Chữ trên nền gradient cam hồng: mực đậm để đủ tương phản. */
    val controlInk: Color = Color(0xFF181719),
)

internal val LightColors = MonikaColors(
    bg = Color(0xFFF4F5F2), surface = Color(0xFFFFFFFF), surfaceSoft = Color(0xFFF1F2EF),
    chip = Color(0xFFECEDEA), chipText = Color(0xFF353337),
    text = Color(0xFF181719), textSecondary = Color(0xFF69666D), track = Color(0xFFE1E1DE), isDark = false,
)
internal val DarkColors = MonikaColors(
    bg = Color(0xFF141315), surface = Color(0xFF1E1D1F), surfaceSoft = Color(0xFF29272A),
    chip = Color(0xFF29272A), chipText = Color(0xFFE6E3E8),
    text = Color.White, textSecondary = Color(0xFFC8C5CB), track = Color(0xFF343236), isDark = true,
)

/** Manrope là font biến thiên; Compose Desktop không nhận độ đậm nên tạo sẵn từng bản bằng Skia. */
private fun manrope(weight: Float): FontFamily {
    val bytes = checkNotNull(MonikaType::class.java.getResourceAsStream("/manrope.ttf")) { "Thiếu manrope.ttf" }.use { it.readBytes() }
    val base = checkNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(bytes))) { "manrope.ttf hỏng" }
    // Phải đặt tên riêng: trùng tên "Manrope" thì Compose lấy một bản cho cả ba độ đậm.
    return FontFamily(Typeface(base.makeClone(FontVariation("wght", weight)), "manrope-${weight.toInt()}"))
}

object MonikaType {
    private val normal = manrope(400f)
    private val semiBold = manrope(600f)
    private val bold = manrope(700f)

    val pageTitle = TextStyle(fontFamily = bold, fontSize = 30.sp, lineHeight = 36.sp)
    val sectionTitle = TextStyle(fontFamily = bold, fontSize = 22.sp, lineHeight = 28.sp)
    val cardTitle = TextStyle(fontFamily = semiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = normal, fontSize = 15.sp, lineHeight = 21.sp)
    val bodyStrong = TextStyle(fontFamily = semiBold, fontSize = 15.sp, lineHeight = 21.sp)
    val caption = TextStyle(fontFamily = normal, fontSize = 13.sp, lineHeight = 18.sp) // 12 ở Android; màn PC xa mắt hơn
    val button = TextStyle(fontFamily = semiBold, fontSize = 16.sp, lineHeight = 20.sp)
}

/** Thời lượng chuyển động, bằng mức FULL của Android. */
object MonikaMotion {
    const val fast = 140
    const val normal = 220
}

object Radius {
    val hero = RoundedCornerShape(28.dp)
    val large = RoundedCornerShape(24.dp)
    val medium = RoundedCornerShape(20.dp)
    val small = RoundedCornerShape(16.dp)
    val thumb = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(percent = 50)
}

object Monika {
    val colors: MonikaColors @Composable get() = LocalMonikaColors.current
    val type = MonikaType
    val motion = MonikaMotion
}

/** Gradient chính cam, san hô, hồng ở góc 110°, cùng công thức với Android. */
fun primaryGradient(): Brush = angled(110.0, 0f to Color(0xFFFFB052), 0.5f to Color(0xFFFF7F78), 1f to Color(0xFFE95CC8))

/** Màu ô game chưa có bìa: mỗi hệ một màu cố định, cùng cách chọn với Android nên cùng hệ là cùng màu trên hai máy. Không dùng cam vì trùng nút "Chơi". */
fun systemGradient(systemId: String): Brush {
    val (from, to) = SYSTEM_COLORS[(systemId.hashCode() and 0x7fffffff) % SYSTEM_COLORS.size]
    return angled(135.0, 0f to from, 1f to to)
}

internal val SYSTEM_COLORS = listOf(
    Color(0xFF9975FF) to Color(0xFF638EFF), // tím, lam
    Color(0xFF63D68A) to Color(0xFF66CFF3), // lục, lam nhạt
    Color(0xFF638EFF) to Color(0xFF66CFF3), // lam, lam nhạt
    Color(0xFF9975FF) to Color(0xFFED62B7), // tím, hồng
)

fun secondaryGradient(): Brush = angled(135.0, 0f to Color(0xFF8076FF), 1f to Color(0xFF628DF4))

private fun angled(degrees: Double, vararg stops: Pair<Float, Color>): Brush {
    val rad = Math.toRadians(degrees - 90)
    val dx = cos(rad).toFloat() * 500f
    val dy = sin(rad).toFloat() * 500f
    return Brush.linearGradient(*stops, start = Offset(250f - dx, 250f - dy), end = Offset(250f + dx, 250f + dy))
}

/** Lớp phủ tối để chữ trên ảnh luôn đọc được. */
fun artworkScrim(): Brush = Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color(0x14000000), 1f to Color.Black.copy(alpha = 0.85f))

private val LocalMonikaColors = staticCompositionLocalOf { LightColors }

/** Người dùng chọn trong Cài đặt; mặc định theo Windows. */
enum class Appearance(val label: String) { SYSTEM("Theo Windows"), LIGHT("Sáng"), DARK("Tối") }

@Composable
fun Appearance.isDark(): Boolean = when (this) {
    Appearance.SYSTEM -> isSystemInDarkTheme()
    Appearance.LIGHT -> false
    Appearance.DARK -> true
}

@Composable
fun MonikaTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accentCoral, background = c.bg, onBackground = c.text, surface = c.surface, onSurface = c.text, error = c.danger,
    )
    CompositionLocalProvider(LocalMonikaColors provides c) { MaterialTheme(colorScheme = scheme, content = content) }
}
