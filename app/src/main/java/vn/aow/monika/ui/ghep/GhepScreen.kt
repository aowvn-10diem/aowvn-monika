package vn.aow.monika.ui.ghep

import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.GradientProgress
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.SectionHeader
import vn.aow.monika.ui.theme.SoftPillButton
import vn.aow.monika.ui.theme.Spinner
import vn.aow.monika.ui.theme.Tag

/** Chuỗi màn Ghép bản Việt hóa (tiếng Việt; không có link ROM ở đâu cả). */
object GhepText {
    const val TITLE = "Ghép bản Việt hóa"
    const val READING = "Đang đọc gói patch…"
    const val SCANNING = "Đang tìm ROM đúng bản trong máy…"
    const val NEED_TITLE = "Cần ROM gốc đúng bản"
    const val NEED_BODY = "Monika chưa thấy ROM khớp trong máy. Bản Việt hóa chỉ ghép được với đúng bản ROM có mã hash dưới đây. Bạn tự tìm ROM hợp pháp, rồi quay lại quét."
    const val REGION = "Cần ROM bản:"
    const val PICK_FILE = "Chọn tệp ROM"
    const val PICK_FOLDER = "Chọn thư mục để quét"
    const val RESCAN = "Quét lại"
    const val CHOOSE_TITLE = "Có nhiều ROM trùng khớp"
    const val CHOOSE_BODY = "Chọn một tệp để ghép. ROM gốc luôn được giữ nguyên."
    const val READY_TITLE = "Đã thấy ROM đúng bản"
    const val READY_BODY = "Bản Việt hóa sẽ được lưu thành game mới trong Thư viện, ROM gốc giữ nguyên."
    const val APPLY = "Ghép ngay"
    const val PATCHING = "Đang ghép bản Việt hóa…"
    const val DONE_TITLE = "Xong rồi"
    const val FAILED_TITLE = "Chưa ghép được"
    const val INVALID_TITLE = "Không mở được gói patch"
    const val RETRY = "Thử lại"
    const val CLOSE = "Đóng"
    const val WANTED = "ROM cần có"
    const val SIGNED = "Gói do AowVN ký"
    const val UNSIGNED = "Gói không do AowVN ký. Chỉ dùng nếu bạn tin nơi gửi."

    fun hashLine(w: WantedRom): String = buildList {
        w.crc32?.takeIf { it.isNotBlank() }?.let { add("CRC32 ${it.uppercase()}") }
        w.sha1?.takeIf { it.isNotBlank() }?.let { add("SHA-1 ${it.uppercase()}") }
        w.size?.takeIf { it > 0 }?.let { add("$it byte") }
    }.joinToString(" · ")
}

/**
 * Màn toàn trang của luồng ghép. Thuần theo [state]: mọi hành động trả ra qua callback, nên test Robolectric chỉ cần đổi state.
 * [Idle] không vẽ gì.
 */
@Composable
fun GhepScreen(
    state: GhepState,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onChoose: (FoundRom) -> Unit,
    onApply: () -> Unit,
    onClose: () -> Unit,
    onPickFile: () -> Unit = {},
    onRetry: () -> Unit = {},
    /** Null khi đã có quyền đọc Tải về, hoặc bản app không xin quyền này. */
    onAllowDownloads: (() -> Unit)? = null,
) {
    if (state is GhepState.Idle) return
    val c = Monika.colors
    val busy = state is GhepState.Reading || state is GhepState.Scanning || state is GhepState.Patching
    // Cửa sổ riêng phủ kín: chạm, focus và phím tay cầm không lọt xuống màn dưới. Đang chạy thì nút quay lại không đóng.
    // Nền đặc ở cửa sổ chính: che cả thanh trạng thái và mọi chỗ cửa sổ Dialog không phủ tới.
    Screen {}
    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        PageWindow(lightBars = c.bg.luminance() > 0.5f)
        Screen {
            Column(
                // Chừa thanh trạng thái vì đây là màn đầu người mới thấy.
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(GhepText.TITLE, style = Monika.type.pageTitle, color = c.text)
                when (state) {
                    GhepState.Idle -> Unit
                    is GhepState.Reading -> Busy(GhepText.READING, null, state.fileName)
                    is GhepState.Scanning -> { Header(state.info); Busy(GhepText.SCANNING, state.percent / 100f, null) }
                    is GhepState.Patching -> { Header(state.info); Busy(GhepText.PATCHING, null, null) }
                    is GhepState.NeedRom -> {
                        Header(state.info)
                        Message(GhepText.NEED_TITLE, GhepText.NEED_BODY)
                        state.note?.let { Text(it, style = Monika.type.body, color = c.danger) }
                        Wanted(state.info.wanted)
                        Text(DownloadsText.ARCHIVE_HINT, style = Monika.type.caption, color = c.textSecondary)
                        if (onAllowDownloads != null) {
                            Text(DownloadsText.HINT, style = Monika.type.caption, color = c.textSecondary)
                            GradientButton(DownloadsText.ALLOW, onAllowDownloads, Modifier.fillMaxWidth())
                        }
                        // Android 11+ không cho chọn cả thư mục Tải về, nên người mới cần chọn thẳng được tệp.
                        GradientButton(GhepText.PICK_FILE, onPickFile, Modifier.fillMaxWidth())
                        DarkButton(GhepText.PICK_FOLDER, onPickFolder, Modifier.fillMaxWidth())
                        SoftPillButton(GhepText.RESCAN, onRescan)
                    }
                    is GhepState.Choose -> {
                        Header(state.info)
                        Message(GhepText.CHOOSE_TITLE, GhepText.CHOOSE_BODY)
                        state.candidates.forEach { rom ->
                            MonikaCard(Modifier.fillMaxWidth(), onClick = { onChoose(rom) }) {
                                Text(rom.name, style = Monika.type.bodyStrong, color = c.text)
                                if (rom.size > 0) Text("${rom.size} byte", style = Monika.type.caption, color = c.textSecondary)
                            }
                        }
                    }
                    is GhepState.Ready -> {
                        Header(state.info)
                        Message(GhepText.READY_TITLE, GhepText.READY_BODY)
                        MonikaCard(Modifier.fillMaxWidth()) { Text(state.rom.name, style = Monika.type.bodyStrong, color = c.text) }
                        GradientButton(GhepText.APPLY, onApply, Modifier.fillMaxWidth())
                    }
                    is GhepState.Done -> { Header(state.info); Message(GhepText.DONE_TITLE, state.message) }
                    is GhepState.Failed -> { Header(state.info); Message(GhepText.FAILED_TITLE, state.message, error = true) }
                    is GhepState.Invalid -> {
                        Message(GhepText.INVALID_TITLE, state.message, error = true)
                        if (state.retry) GradientButton(GhepText.RETRY, onRetry, Modifier.fillMaxWidth())
                    }
                }
                if (!busy) DarkButton(GhepText.CLOSE, onClose, Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Cửa sổ Dialog dùng như một trang: bỏ cờ làm tối phía sau (còn cờ thì Android 11 đổi biểu tượng thanh trạng thái
 * sang trắng, mất chữ trên nền sáng) và đặt biểu tượng thanh hệ thống theo nền trang.
 */
@Composable
private fun PageWindow(lightBars: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
}

@Composable
private fun Header(info: PatchInfo) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth()) {
        Text(info.game, style = Monika.type.cardTitle, color = c.text)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (info.system.isNotBlank()) Tag(info.system.uppercase())
            if (info.version.isNotBlank()) Tag("v${info.version}")
        }
        info.signed?.let { signed ->
            Text(
                if (signed) GhepText.SIGNED else GhepText.UNSIGNED,
                Modifier.padding(top = 6.dp), style = Monika.type.caption, color = if (signed) c.textSecondary else c.danger,
            )
        }
    }
}

@Composable
private fun Busy(text: String, progress: Float?, sub: String?) {
    val c = Monika.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spinner()
            Text(text, style = Monika.type.body, color = c.text)
        }
        if (!sub.isNullOrBlank()) Text(sub, style = Monika.type.caption, color = c.textSecondary)
        if (progress != null) GradientProgress(progress, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Message(title: String, body: String, error: Boolean = false) {
    val c = Monika.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Monika.type.sectionTitle, color = if (error) c.danger else c.text)
        Text(body, style = Monika.type.body, color = c.textSecondary)
    }
}

@Composable
private fun Wanted(list: List<WantedRom>) {
    val c = Monika.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(GhepText.WANTED, modifier = Modifier.padding(horizontal = 0.dp))
        list.forEach { w ->
            MonikaCard(Modifier.fillMaxWidth()) {
                if (w.region.isNotBlank()) Text("${GhepText.REGION} ${w.region}", style = Monika.type.sectionTitle, color = c.text)
                if (w.nameHint.isNotBlank()) Text(w.nameHint, style = Monika.type.bodyStrong, color = c.text)
                if (list.size > 1) Text("Đĩa ${w.disc}", style = Monika.type.caption, color = c.textSecondary)
                Text(GhepText.hashLine(w), style = Monika.type.caption, color = c.textSecondary)
            }
        }
    }
}
