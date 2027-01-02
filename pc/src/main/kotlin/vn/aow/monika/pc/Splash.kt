package vn.aow.monika.pc

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Màn chào lúc mở app. Trang chủ đã dựng sẵn ở dưới nên không bắt chờ: tranh ở trên màn hình chừng [HOLD] mili giây, tính từ lúc bấm mở, vì ảnh y hệt
 * đã hiện trước khi có cửa sổ ([drawSplashImages]). Máy mở chậm thì tranh động chỉ thoáng qua rồi vào luôn; bấm chuột hay
 * phím bất kỳ thì vào luôn. [seenFor] là tranh đã hiện được bao lâu. [motion] tắt (Windows đặt giảm chuyển động) thì tranh đứng yên rồi mờ đi;
 * máy vẽ bằng CPU thì vào thẳng, vì mỗi hình của đoạn chuyển mất tới 85 mili giây.
 */
@Composable
fun BoxScope.Splash(motion: Boolean, skip: Boolean = false, seenFor: Long = 0, onDone: () -> Unit) {
    val slow = LocalSlowGraphics.current
    if (slow && seenFor >= HOLD) return LaunchedEffect(Unit) { onDone() }
    val rise = remember { Animatable(if (motion) START else 1f) }
    val leave = remember { Animatable(0f) }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        coroutineScope {
            if (motion) {
                val clock = launch { val start = withFrameNanos { it }; while (true) withFrameNanos { time = (it - start) / 1e9f } }
                launch { rise.animateTo(1f, tween(RISE, easing = SOFT)) }
                delay((HOLD - seenFor).coerceAtLeast(HOLD_LEAST))
                leave.animateTo(1f, tween(LEAVE, easing = SOFT))
                clock.cancel()
            } else {
                delay(HOLD - seenFor)
                if (!slow) leave.animateTo(1f, tween(MonikaMotion.normal))
            }
        }
        onDone()
    }
    LaunchedEffect(skip) { if (skip) onDone() }
    val zoom = if (motion) 0.06f else 0f
    SplashScene(
        rise.value, time,
        Modifier.matchParentSize().graphicsLayer { alpha = 1f - leave.value; scaleX = 1f + zoom * leave.value; scaleY = scaleX }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDone),
    )
}

/** Tranh và tên app. Ảnh hiện trước khi máy Java chạy xong cũng chụp từ hàm này ([drawSplashImages]). */
@Composable
fun SplashScene(rise: Float, time: Float, modifier: Modifier = Modifier) {
    val mascot = painterResource("monika_splash_icon.webp")
    BoxWithConstraints(modifier) {
        Canvas(Modifier.fillMaxSize()) { with(SplashArt) { splashArt(mascot, rise, time) } }
        // Cửa sổ thấp hoặc hẹp thì chữ nhỏ theo.
        val k = minOf(maxWidth / SplashArt.WIDTH.dp, maxHeight / SplashArt.HEIGHT.dp).coerceIn(0.66f, 1.4f)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.offset(y = (-52).dp * k + 18.dp * (1 - rise)).graphicsLayer { alpha = ((rise - 0.25f) / 0.6f).coerceIn(0f, 1f) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val glow = Shadow(Color(0xCC1A0E2B), blurRadius = 24f)
                Text("Monika", style = Monika.type.pageTitle.copy(fontSize = 64.sp * k, lineHeight = 70.sp * k, letterSpacing = (-1.5).sp * k, shadow = glow), color = Color.White, maxLines = 1)
                Text(TAGLINE, style = Monika.type.bodyStrong.copy(fontSize = 17.sp * k, lineHeight = 24.sp * k, shadow = glow), color = Color(0xFFFFD9B0), maxLines = 1)
            }
        }
    }
}

private const val TAGLINE = "Game Việt hóa, chơi ngay trên máy tính"
private val SOFT = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
/** Ảnh hiện trước cửa sổ đã là tranh hoàn chỉnh, nên ở đây chỉ nhô thêm một chút cho khỏi giật lùi. */
private const val START = 0.7f
private const val RISE = 450
private const val HOLD = 750L
private const val HOLD_LEAST = 250L
private const val LEAVE = 250

/** Mili giây từ lúc tiến trình này được mở. */
internal fun sinceOpened(): Long = ProcessHandle.current().info().startInstant().map { System.currentTimeMillis() - it.toEpochMilli() }.orElse(0L)

/**
 * Gradle gọi lúc đóng gói (tác vụ anhChao): vẽ ảnh mà máy Java hiện ngay khi vừa bấm mở, trước cả khi nạp xong app. Mỗi tỉ lệ màn hình
 * một ảnh, tên theo quy ước của java.awt.SplashScreen.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun drawSplashImages(dir: File) {
    dir.mkdirs()
    for ((scale, tail) in listOf(1f to "", 1.25f to "@125pct", 1.5f to "@150pct", 2f to "@200pct")) {
        val scene = ImageComposeScene((720 * scale).toInt(), (450 * scale).toInt(), Density(scale)) {
            MonikaTheme(dark = true) { SplashScene(1f, 0f, Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))) }
        }
        try {
            scene.render(0)
            File(dir, "chao$tail.png").writeBytes(checkNotNull(scene.render(0).encodeToData(EncodedImageFormat.PNG)).bytes)
        } finally { scene.close() }
    }
}
