package vn.aow.monika.pc

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tranh của màn chào, vẽ bằng mã nên nét ở mọi cỡ cửa sổ: mèo tay cầm của Monika mọc lên như trăng sau núi đá vôi và ruộng bậc
 * thang, đèn trời mang hình nút bấm. Toàn bộ là hình gốc của dự án.
 */
internal object SplashArt {
    /** Khung vẽ gốc; cửa sổ tỉ lệ khác thì phóng cho phủ kín rồi cắt bớt mép. */
    const val WIDTH = 1200f
    const val HEIGHT = 750f

    private val SKY = arrayOf(0f to Color(0xFF1B0F33), 0.30f to Color(0xFF4A1C66), 0.52f to Color(0xFFB2387F), 0.70f to Color(0xFFFF6E72), 0.86f to Color(0xFFFFB067))
    private val NIGHT = Color(0xFF1A0E2B)
    private val GLOW = Color(0xFFFFE0B8)

    private class Star(val x: Float, val y: Float, val size: Float, val phase: Float)
    private class Lantern(val x: Float, val y: Float, val size: Float, val phase: Float, val sign: Int)

    private val stars = Random(7).let { r -> List(90) { Star(r.nextFloat() * WIDTH, r.nextFloat().pow(1.4f) * 400f, if (r.nextInt(6) == 0) 4f else 2f, r.nextFloat()) } }
    private val lanterns = listOf(
        Lantern(196f, 236f, 50f, 0.0f, 0), Lantern(1010f, 196f, 56f, 0.35f, 1), Lantern(330f, 116f, 32f, 0.6f, 2), Lantern(884f, 92f, 28f, 0.15f, 3),
        Lantern(96f, 402f, 30f, 0.8f, 3), Lantern(1112f, 372f, 34f, 0.5f, 2), Lantern(84f, 130f, 22f, 0.25f, 1), Lantern(1128f, 90f, 20f, 0.7f, 0),
    )

    /**
     * @param rise 0 tới 1: mèo và đèn nổi lên. @param time giây, cho đèn đung đưa và sao nhấp nháy. @param mascot hình mèo tay cầm.
     */
    fun DrawScope.splashArt(mascot: Painter, rise: Float = 1f, time: Float = 0f) {
        val s = max(size.width / WIDTH, size.height / HEIGHT)
        drawRect(Brush.verticalGradient(*SKY, startY = 0f, endY = size.height))
        translate((size.width - WIDTH * s) / 2, (size.height - HEIGHT * s) / 2) {
            scale(s, s, Offset.Zero) {
                for (star in stars) {
                    val twinkle = 0.45f + 0.55f * abs(sin((time * 0.5f + star.phase) * PI.toFloat() * 2))
                    drawRect(Color.White.copy(alpha = twinkle * (1f - star.y / 420f)), Offset(star.x, star.y), Size(star.size, star.size))
                }
                moon(rise)
                karst()
                mascot(mascot, rise, time)
                fields()
                lanterns.forEach { lantern(it, rise, time) }
                bamboo(Offset(-14f, HEIGHT + 10f), 1f)
                scale(-1f, 1f, Offset(WIDTH / 2, 0f)) { bamboo(Offset(-34f, HEIGHT + 24f), 0.9f) }
            }
        }
    }

    private fun DrawScope.moon(rise: Float) {
        val center = Offset(600f, 312f + 40f * (1 - rise))
        drawCircle(Brush.radialGradient(0f to GLOW.copy(alpha = 0.55f), 0.45f to Color(0xFFFF9A7A).copy(alpha = 0.28f), 1f to Color.Transparent, center = center, radius = 470f), 470f, center)
        drawCircle(Brush.verticalGradient(0f to Color(0xFFFFE9C4), 0.55f to Color(0xFFFFB57E), 1f to Color(0xFFFF7E86), startY = center.y - 214f, endY = center.y + 214f), 214f, center)
        drawCircle(Color.White.copy(alpha = 0.16f), 236f, center, style = Stroke(1.5f))
        drawCircle(Color.White.copy(alpha = 0.09f), 268f, center, style = Stroke(1.2f))
    }

    /** Núi đá vôi: nhiều chóp tròn đứng cạnh nhau, xa thì nhạt. */
    private fun DrawScope.karst() {
        fun range(peaks: List<Triple<Float, Float, Float>>, color: Color, base: Float) {
            val path = Path()
            for ((x, height, width) in peaks) {
                path.moveTo(x - width, base)
                path.cubicTo(x - width * 0.72f, base - height * 0.55f, x - width * 0.55f, base - height, x, base - height)
                path.cubicTo(x + width * 0.55f, base - height, x + width * 0.68f, base - height * 0.5f, x + width, base)
                path.close()
            }
            drawPath(path, Brush.verticalGradient(listOf(color, lerp(color, Color(0xFFFF9C7C), 0.55f)), startY = base - 250f, endY = base))
        }
        range(listOf(Triple(60f, 190f, 110f), Triple(190f, 130f, 90f), Triple(310f, 168f, 84f), Triple(905f, 176f, 92f), Triple(1020f, 128f, 96f), Triple(1140f, 214f, 112f)), Color(0xFFA23A84), 560f)
        range(listOf(Triple(-10f, 120f, 130f), Triple(240f, 92f, 100f), Triple(400f, 70f, 90f), Triple(820f, 78f, 100f), Triple(960f, 104f, 100f), Triple(1210f, 132f, 130f)), Color(0xFF7C2B78), 580f)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFFFC08A).copy(alpha = 0.55f), Color.Transparent), startY = 450f, endY = 610f), Offset(0f, 450f), Size(WIDTH, 160f))
    }

    private fun DrawScope.mascot(painter: Painter, rise: Float, time: Float) {
        // Hình gốc chừa lề rộng: con mèo chỉ chiếm khoảng 47% bề ngang ảnh.
        val side = 700f
        val bob = sin(time * 1.6f) * 5f
        translate(600f - side / 2, 306f - side / 2 + 190f * (1 - rise) + bob) { with(painter) { draw(Size(side, side), alpha = (rise * 1.6f).coerceAtMost(1f)) } }
    }

    /** Ruộng bậc thang: mỗi bậc một dải sẫm dần, mép nước bắt sáng. */
    private fun DrawScope.fields() {
        val steps = 7
        for (i in 0 until steps) {
            val k = i / (steps - 1f)
            val y = 540f + 190f * k.pow(1.25f)
            val sway = 26f + 20f * k
            val side = if (i % 2 == 0) 1f else -1f
            val path = Path().apply {
                moveTo(-20f, y + sway * side * 0.7f)
                cubicTo(250f, y - sway * 0.9f - 20f * (1 - k), 420f, y + sway * 1.3f, 640f, y + sway * 0.5f)
                cubicTo(850f, y - sway * 0.4f, 960f, y + sway * side, WIDTH + 20f, y - sway * side * 0.8f)
            }
            val ground = Path().apply { addPath(path); lineTo(WIDTH + 20f, HEIGHT + 60f); lineTo(-20f, HEIGHT + 60f); close() }
            drawPath(ground, lerp(Color(0xFF8E2F74), NIGHT, 0.25f + 0.75f * k))
            drawPath(path, Brush.horizontalGradient(0f to Color(0x22FFB98A), 0.5f to Color(0xFFFFCF9B).copy(alpha = 0.85f * (1 - k).pow(1.2f) + 0.10f), 1f to Color(0x22FFB98A)), style = Stroke(3.2f - 1.6f * k, cap = StrokeCap.Round))
        }
        house(Offset(246f, 566f), 1f)
        house(Offset(930f, 590f), 0.8f)
    }

    private fun DrawScope.house(at: Offset, k: Float) = translate(at.x, at.y) {
        scale(k, k, Offset.Zero) {
            val dark = Color(0xFF2A1238)
            for (x in listOf(-20f, -4f, 14f)) drawRect(dark, Offset(x, 0f), Size(4f, 20f))
            drawRect(dark, Offset(-24f, -18f), Size(46f, 20f))
            drawPath(Path().apply { moveTo(-36f, -16f); cubicTo(-20f, -24f, -14f, -40f, -8f, -44f); lineTo(8f, -44f); cubicTo(12f, -38f, 18f, -24f, 34f, -16f); close() }, dark)
            drawRoundRect(Color(0xFFFFD27D), Offset(-15f, -13f), Size(10f, 11f), CornerRadius(2f))
            drawRoundRect(Color(0xFFFFD27D), Offset(3f, -13f), Size(10f, 11f), CornerRadius(2f))
            drawCircle(Brush.radialGradient(listOf(Color(0x66FFD27D), Color.Transparent), Offset(0f, -8f), 46f), 46f, Offset(0f, -8f))
        }
    }

    /** Đèn trời; mặt đèn là nút của tay cầm. */
    private fun DrawScope.lantern(l: Lantern, rise: Float, time: Float) {
        val t = time * 0.9f + l.phase * 6.28f
        val w = l.size
        val h = w * 1.22f
        val y = l.y + 150f * (1 - rise) * (0.6f + l.phase) + sin(t) * 6f
        val a = (rise * 1.4f).coerceAtMost(1f)
        translate(l.x + sin(t * 0.7f) * 4f, y) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB35C).copy(alpha = 0.50f * a), Color.Transparent), Offset.Zero, w * 1.9f), w * 1.9f, Offset.Zero)
            rotate(sin(t * 0.7f) * 3f, Offset.Zero) {
                val body = Path().apply {
                    moveTo(-w * 0.36f, -h / 2)
                    cubicTo(-w * 0.20f, -h * 0.60f, w * 0.20f, -h * 0.60f, w * 0.36f, -h / 2)
                    cubicTo(w * 0.60f, -h * 0.20f, w * 0.52f, h * 0.20f, w * 0.34f, h / 2)
                    lineTo(-w * 0.34f, h / 2)
                    cubicTo(-w * 0.52f, h * 0.20f, -w * 0.60f, -h * 0.20f, -w * 0.36f, -h / 2)
                    close()
                }
                drawPath(body, Brush.verticalGradient(0f to Color(0xFFFF7A6B), 0.55f to Color(0xFFFFB45A), 1f to Color(0xFFFFF0BF), startY = -h * 0.56f, endY = h / 2), alpha = a)
                clipPath(body) { drawRect(Color(0xFFB63B52).copy(alpha = 0.55f * a), Offset(-w, h * 0.43f), Size(w * 2, h * 0.07f)) }
                sign(l.sign, w * 0.19f, Color(0xFF5B1B4B).copy(alpha = 0.85f * a))
            }
        }
    }

    private fun DrawScope.sign(kind: Int, r: Float, color: Color) {
        val line = Stroke(r * 0.42f, cap = StrokeCap.Round)
        when (kind) {
            0 -> { // phím hướng
                drawRoundRect(color, Offset(-r, -r * 0.34f), Size(r * 2, r * 0.68f), CornerRadius(r * 0.2f))
                drawRoundRect(color, Offset(-r * 0.34f, -r), Size(r * 0.68f, r * 2), CornerRadius(r * 0.2f))
            }
            1 -> drawCircle(color, r * 0.85f, Offset.Zero, style = line)
            2 -> { // hai nút nghiêng của máy cầm tay
                drawCircle(color, r * 0.46f, Offset(-r * 0.55f, r * 0.35f))
                drawCircle(color, r * 0.46f, Offset(r * 0.55f, -r * 0.35f))
            }
            else -> drawPath(Path().apply { moveTo(-r * 0.55f, -r * 0.8f); lineTo(r * 0.85f, 0f); lineTo(-r * 0.55f, r * 0.8f); close() }, color) // nút chạy
        }
    }

    private fun DrawScope.bamboo(root: Offset, k: Float) = translate(root.x, root.y) {
        scale(k, k, Offset.Zero) {
            val dark = Color(0xFF120921)
            fun stalk(x: Float, height: Float, lean: Float, width: Float) {
                val top = Offset(x + lean, -height)
                drawLine(dark, Offset(x, 0f), top, width, StrokeCap.Round)
                val joints = (height / 62f).toInt()
                for (j in 1..joints) {
                    val p = Offset(x + lean * j / (joints + 1f), -height * j / (joints + 1f))
                    drawLine(Color(0xFF4A2260), p - Offset(width * 0.6f, 0f), p + Offset(width * 0.6f, 0f), 2f)
                    if (j < joints / 2) continue
                    for ((angle, long) in if (j % 2 == 0) listOf(18f to 80f, 46f to 62f) else listOf(-34f to 62f, 158f to 52f, 134f to 44f)) leaf(p, angle + j * 4f, long, dark)
                }
                for (angle in listOf(-62f, -24f, 12f, 44f, 78f)) leaf(top, angle, 74f, dark)
            }
            stalk(18f, 470f, 34f, 13f)
            stalk(58f, 330f, 46f, 10f)
            stalk(-6f, 590f, 20f, 11f)
            stalk(104f, 210f, 40f, 8f)
        }
    }

    private fun DrawScope.leaf(at: Offset, angle: Float, long: Float, color: Color) = rotate(angle, at) {
        drawPath(Path().apply {
            moveTo(at.x, at.y)
            quadraticTo(at.x + long * 0.4f, at.y - long * 0.14f, at.x + long, at.y + long * 0.10f)
            quadraticTo(at.x + long * 0.4f, at.y + long * 0.10f, at.x, at.y)
            close()
        }, color)
    }
}
