package vn.aow.monika.ui.theme

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import vn.aow.monika.AppGraph
import vn.aow.monika.runner.GamepadInput

/** V211: chế độ tay cầm trong app: khung chọn quanh ô đang trỏ và thanh gợi ý nút. Trong game chỉ hiện ở menu. */
val LocalGamepadMode = staticCompositionLocalOf { false }

/** Chiều cao thanh gợi ý nút, danh sách phải chừa thêm chừng này. */
val GamepadHintHeight = 40.dp

/** Cài đặt → "Chế độ tay cầm": bật tay thì luôn hiện, kể cả khi chưa cắm tay cầm. */
object GamepadUiSetting {
    val forced = mutableStateOf(AppGraph.prefs.gamepadUi)
    fun set(value: Boolean) {
        AppGraph.prefs.gamepadUi = value
        forced.value = value
    }
}

private fun gamepadConnected(): Boolean = GamepadInput.hasPadSource(
    InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filterNot { it.isVirtual }.map { it.sources },
)

/** Bật khi đang cắm tay cầm (kể cả nút sẵn trên máy cầm tay) hoặc người dùng bật trong Cài đặt. */
@Composable
fun rememberGamepadMode(): Boolean {
    val context = LocalContext.current
    var connected by remember { mutableStateOf(gamepadConnected()) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) { connected = gamepadConnected() }
            override fun onInputDeviceRemoved(deviceId: Int) { connected = gamepadConnected() }
            override fun onInputDeviceChanged(deviceId: Int) { connected = gamepadConnected() }
        }
        manager?.registerInputDeviceListener(listener, null)
        connected = gamepadConnected()
        onDispose { manager?.unregisterInputDeviceListener(listener) }
    }
    return connected || GamepadUiSetting.forced.value
}

/** Ô được chọn gần nhất trong một vùng, để trả khung chọn về đúng đó sau khi đóng menu. */
class FocusMemory {
    var last: FocusRequester? = null
    /** Tăng mỗi khi chính ô đang nhớ bị gỡ khỏi màn (vd. game vừa bị xóa). */
    var lost by mutableIntStateOf(0)
}

val LocalFocusMemory = compositionLocalOf<FocusMemory?> { null }

/**
 * Khung chọn cho tay cầm. Đặt TRƯỚC `clickable` trong chuỗi modifier để thấy được trạng thái chọn của nó.
 * Hai viền (tối ngoài, sáng trong) để nhìn rõ trên cả nền sáng lẫn ảnh bìa tối.
 */
@Composable
fun Modifier.focusRing(shape: Shape): Modifier {
    if (!LocalGamepadMode.current) return this
    var focused by remember { mutableStateOf(false) }
    val outer = Monika.colors.accentCoral
    val memory = LocalFocusMemory.current
    val own = remember { FocusRequester() }
    // Ô bị gỡ khỏi màn thì quên đi, không giữ yêu cầu chọn tới chỗ không còn.
    DisposableEffect(memory) {
        onDispose {
            if (memory?.last === own) {
                memory.last = null
                memory.lost++
            }
        }
    }
    return focusRequester(own)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) memory?.last = own
        }
        .then(if (focused) Modifier.border(3.dp, outer, shape).border(5.dp, Color.White, shape) else Modifier)
}

/** Thanh gợi ý nút ở đáy Thư viện, ví dụ "A Chọn · B Quay lại". */
@Composable
fun GamepadHintBar(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(
        modifier.height(GamepadHintHeight).padding(vertical = 4.dp).clip(Radius.pill).background(Color(0xE6232227))
            .horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { (key, label) ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(Radius.pill).background(Color.White).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(key, style = Monika.type.caption, color = Color(0xFF232227), maxLines = 1) }
                Text(label, style = Monika.type.caption, color = Color.White, maxLines = 1)
            }
        }
    }
}

/** Mục chỉnh trong Cài đặt của cả hai bản. */
@Composable
fun GamepadModeSetting() {
    Text("Chế độ tay cầm", style = Monika.type.bodyStrong, color = Monika.colors.text, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    ChipBar(
        listOf(false, true), GamepadUiSetting.forced.value, { if (it) "Luôn bật" else "Tự động" },
        { GamepadUiSetting.set(it) }, accent = true, contentPadding = PaddingValues(0.dp),
    )
    Text(
        "Khung chọn và gợi ý nút trong Thư viện. Tự động: bật khi máy có tay cầm.",
        style = Monika.type.caption, color = Monika.colors.textSecondary,
    )
}
