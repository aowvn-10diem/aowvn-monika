package vn.aow.monika.runner

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import vn.aow.monika.skin.*
import vn.aow.monika.ui.theme.*

/**
 * Xưởng tay cầm: chỉnh giao diện phím mà không cần mở game (Cài đặt → Tay cầm ảo). Chọn hệ máy, thấy bộ nút thật với hình game mẫu,
 * rồi chỉnh bằng đúng [PadEditor] như trong game.
 */
class PadStudioActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContentView(ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            setContent { MonikaTheme { PadStudio { finish() } } }
        })
    }
}

/** Tỉ lệ hình mẫu theo hệ máy, dọc và ngang (NDS xoay ngang là hai màn cạnh nhau). */
private fun sampleAspect(layout: PadLayout, landscape: Boolean) = when (layout) {
    PadLayout.GB -> 10f / 9f
    PadLayout.GBA -> 3f / 2f
    PadLayout.PSP -> 480f / 272f
    PadLayout.NDS -> if (landscape) DsFrame.ASPECT * 4f else DsFrame.ASPECT
    PadLayout.N3DS -> 400f / 480f
    else -> 4f / 3f
}

@Composable
internal fun PadStudio(onExit: () -> Unit) {
    var layout by remember { mutableStateOf<PadLayout?>(null) }
    val picked = layout
    if (picked == null) { MachinePicker({ layout = it }, onExit); return }
    val state = remember(picked) { InGameState().apply { editing = true } }
    StudioStage(state, picked) { layout = null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MachinePicker(onPick: (PadLayout) -> Unit, onExit: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onExit)
    val c = Monika.colors
    Screen {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.systemBars)).padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Xưởng tay cầm", style = Monika.type.pageTitle, color = c.text)
            Text("Chọn hệ máy muốn làm giao diện. Xoay ngang điện thoại để làm riêng cho màn ngang. Trong game, bạn vào Menu rồi bấm Giao diện phím để chỉnh trên hình thật.",
                style = Monika.type.body, color = c.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PadLayout.entries.forEach { l -> SoftPillButton(padTitle(l), { onPick(l) }) }
            }
            DarkButton("Quay lại", onExit)
        }
    }
}

@Composable
internal fun StudioStage(state: InGameState, layout: PadLayout, onDone: () -> Unit) {
    val density = LocalDensity.current
    val cutout = WindowInsets.displayCutout
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val (w, h) = constraints.maxWidth to constraints.maxHeight
        val landscape = w > h
        val aspect = sampleAspect(layout, landscape)
        val side = maxOf(cutout.getLeft(density, direction), cutout.getRight(density, direction))
        val box = if (landscape) GameFrame.landscape(w, h, density.density, side, layout, aspect, true)
            else GameFrame.portrait(w, h, density.density, cutout.getTop(density), layout, aspect, overlayPad = layout == PadLayout.NDS)
        val view = state.padView(layout, landscape)
        val frame = view?.places?.get(PadIds.SCREEN)?.px(w, h) ?: PxRect(box.left.toFloat(), box.top.toFloat(), box.width.toFloat(), box.height.toFloat())
        SideEffect {
            state.gripWidth = box.grip
            state.gameBottom = if (landscape) 0 else (frame.top + frame.height).toInt()
            state.gameFrame = frame
        }
        Backdrop(state, view)
        // Hình game mẫu: tranh màu trơn, giữ đúng tỉ lệ trong khung như giả lập thật.
        Box(Modifier.offset { IntOffset(frame.left.toInt(), frame.top.toInt()) }.wrapContentSize(Alignment.TopStart, unbounded = true)
            .requiredSize(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() }).background(Color.Black), contentAlignment = Alignment.Center) {
            val pw = minOf(frame.width, frame.height * aspect)
            Box(Modifier.requiredSize(with(density) { pw.toDp() }, with(density) { (pw / aspect).toDp() })
                .background(Brush.linearGradient(listOf(Color(0xFF3F6FB5), Color(0xFF4FA08B)))), contentAlignment = Alignment.Center) {
                Text("Màn hình game", style = Monika.type.bodyStrong, color = Color.White)
            }
        }
        InGameOverlay(state = state, system = padTitle(layout), title = "Xem thử", layout = layout, showPad = true, send = { _, _ -> },
            onBack = onDone, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = onDone, screenEditable = true)
    }
}

@Composable
private fun Backdrop(state: InGameState, view: PadView?) {
    if (view?.hasBackdrop != true) return
    val bitmap = state.skin?.bitmap(view.background)
    val drawable = remember(view.background, view.stretch, view.backgroundColor, view.backgroundColor2, bitmap) {
        PadBackdrop(view, bitmap?.asAndroidBitmap())
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        drawContext.canvas.nativeCanvas.let(drawable::draw)
    }
}
