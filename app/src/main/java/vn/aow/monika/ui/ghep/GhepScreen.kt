package vn.aow.monika.ui.ghep

import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.GradientProgress
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaDialog
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.SoftPillButton
import vn.aow.monika.ui.theme.Spinner
import vn.aow.monika.ui.theme.Tag
import vn.aow.monika.ui.theme.primaryGradient

/** Chuỗi màn Ghép bản Việt hóa (tiếng Việt; không có link ROM ở đâu cả). */
object GhepText {
    const val TITLE = "Ghép bản Việt hóa"
    const val READING = "Đang đọc gói patch…"
    const val SCANNING = "Đang tìm ROM đúng bản trong máy…"
    const val PICK_FILE = "Chọn tệp ROM"
    const val PICK_FOLDER = "Chọn thư mục để quét"
    const val RESCAN = "Quét lại"
    const val CHOOSE_TITLE = "Có nhiều ROM trùng khớp"
    const val CHOOSE_BODY = "Chọn một tệp để ghép. ROM gốc luôn được giữ nguyên."
    const val READY_TITLE = "Đã tìm thấy ROM tương thích"
    const val READY_BODY = "Monika sẽ tự lưu game đã ghép Việt hóa trong Thư viện."
    const val APPLY = "Ghép ngay"
    const val PATCHING = "Đang ghép bản Việt hóa…"
    const val DONE_TITLE = "Xong rồi"
    const val FAILED_TITLE = "Chưa ghép được"
    const val INVALID_TITLE = "Không mở được gói patch"
    const val RETRY = "Thử lại"
    const val CLOSE = "Đóng"
    const val STOP_SCAN = "Dừng quét"
    const val WRONG_TITLE = "Chưa phải bản này rồi, vui lòng tìm lại bản game đúng quốc gia và Hash"
    const val WRONG_HASH = "Sai mã hash: khác bản nước hoặc tệp đã bị sửa."
    const val WRONG_SIZE = "Khác dung lượng: khác bản, bị cắt gọn hoặc đã bị sửa."
    const val WRONG_ARCHIVE = "Bên trong không có tệp ROM đúng bản."
    const val WRONG_BODY = "Không đúng phiên bản, Monika không thể ghép Việt hóa cho bạn được."
    private const val MAX_WRONG_SHOWN = 3

    fun wrongReason(r: WrongRom.Reason): String = when (r) {
        WrongRom.Reason.HASH -> WRONG_HASH
        WrongRom.Reason.SIZE -> WRONG_SIZE
        WrongRom.Reason.ARCHIVE -> WRONG_ARCHIVE
    }

    fun wrongShown(all: List<WrongRom>): List<WrongRom> = all.take(MAX_WRONG_SHOWN)

    fun wrongMore(all: List<WrongRom>): String? = (all.size - MAX_WRONG_SHOWN).takeIf { it > 0 }?.let { "và $it tệp khác." }

    const val SIGNED = "Gói do AowVN ký"
    const val UNSIGNED = "Gói không do AowVN ký. Chỉ dùng nếu bạn tin nơi gửi."

    const val HASH_LABEL = "Mã hash"
    const val FOLDER_HINT = "Chưa tìm thấy game. Chuyển tệp game vào một thư mục riêng, rồi chọn thư mục đó để quét."

    /** "Bạn cần tìm bản ROM: Mỹ (USA)" — gói không ghi nước thì dùng tên gợi ý. */
    fun needTitle(w: WantedRom): String {
        val ban = w.region.ifBlank { w.nameHint }
        return if (ban.isBlank()) "Bạn cần tìm bản ROM đúng mã hash" else "Bạn cần tìm bản ROM: $ban"
    }

    fun hashLine(w: WantedRom): String = buildList {
        w.crc32?.takeIf { it.isNotBlank() }?.let { add("CRC32 ${it.uppercase()}") }
        w.sha1?.takeIf { it.isNotBlank() }?.let { add("SHA-1 ${it.uppercase()}") }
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
    /** Null khi đã có quyền quét cả máy, hoặc bản app không xin quyền này. */
    onAllowStorage: (() -> Unit)? = null,
    onStopScan: () -> Unit = {},
) {
    if (state is GhepState.Idle) return
    val c = Monika.colors
    val busy = state is GhepState.Reading || state is GhepState.Scanning || state is GhepState.Patching
    // Mỗi lần mở màn cài hỏi quyền một lần; "Để sau" thì còn nút ở màn "Cần ROM".
    var asked by rememberSaveable { mutableStateOf(false) }
    // Cửa sổ riêng phủ kín: chạm, focus và phím tay cầm không lọt xuống màn dưới. Đang chạy thì nút quay lại không đóng.
    // Nền đặc ở cửa sổ chính: che cả thanh trạng thái và mọi chỗ cửa sổ Dialog không phủ tới.
    Screen {}
    Dialog(
        onDismissRequest = { if (state is GhepState.Scanning) onStopScan() else if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        PageWindow(lightBars = c.bg.luminance() > 0.5f)
        GhepPage(state, onPickFolder, onRescan, onChoose, onApply, onClose, onPickFile, onRetry, onAllowStorage, onStopScan)
        val worthAsking = state !is GhepState.Patching && state !is GhepState.Done && state !is GhepState.Invalid
        if (onAllowStorage != null && !asked && worthAsking) {
            StoragePrompt(onAllow = { asked = true; onAllowStorage() }, onLater = { asked = true })
        }
    }
}

/** Giải thích trước khi mở trang cấp quyền của Android. */
@Composable
internal fun StoragePrompt(onAllow: () -> Unit, onLater: () -> Unit) {
    val c = Monika.colors
    MonikaDialog(
        onDismissRequest = onLater,
        title = DownloadsText.DIALOG_TITLE,
        confirm = { GradientButton(DownloadsText.ALLOW_SHORT, onAllow, height = 48.dp) },
        dismiss = { SoftPillButton(DownloadsText.LATER, onLater) },
    ) {
        Text(DownloadsText.DIALOG_BODY, style = Monika.type.body, color = c.textSecondary)
    }
}

/** Nội dung trang, tách khỏi cửa sổ để chụp ảnh kiểm giao diện. */
@Composable
internal fun GhepPage(
    state: GhepState,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onChoose: (FoundRom) -> Unit,
    onApply: () -> Unit,
    onClose: () -> Unit,
    onPickFile: () -> Unit,
    onRetry: () -> Unit,
    onAllowStorage: (() -> Unit)?,
    onStopScan: () -> Unit,
) {
    val c = Monika.colors
    val busy = state is GhepState.Reading || state is GhepState.Scanning || state is GhepState.Patching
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
                is GhepState.Scanning -> {
                    Header(state.info)
                    Busy(GhepText.SCANNING, state.percent / 100f, null)
                    SoftPillButton(GhepText.STOP_SCAN, onStopScan)
                }
                is GhepState.Patching -> { Header(state.info); Busy(GhepText.PATCHING, null, null) }
                is GhepState.NeedRom -> {
                    Header(state.info)
                    if (state.wrong.isNotEmpty()) Wrong(state.wrong)
                    state.note?.let { Text(it, style = Monika.type.body, color = c.danger) }
                    Wanted(state.info.wanted)
                    if (onAllowStorage != null) GradientButton(DownloadsText.ALLOW, onAllowStorage, Modifier.fillMaxWidth())
                    // Android 11+ không cho chọn cả thư mục Tải về, nên người mới cần chọn thẳng được tệp.
                    GradientButton(GhepText.PICK_FILE, onPickFile, Modifier.fillMaxWidth())
                    // Chỉ gợi ý chọn thư mục sau khi đã quét được cả máy mà không thấy (bản Play không quét cả máy được).
                    if (onAllowStorage == null) {
                        Text(GhepText.FOLDER_HINT, style = Monika.type.body, color = c.textSecondary)
                        DarkButton(GhepText.PICK_FOLDER, onPickFolder, Modifier.fillMaxWidth())
                    }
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

/** Ảnh bìa, icon, tên game và bản nước cần dùng. */
@Composable
private fun Header(info: PatchInfo) {
    val c = Monika.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Cover(info)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GameIcon(info)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(info.game, style = Monika.type.cardTitle, color = c.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info.system.isNotBlank()) Tag(info.system.uppercase())
                    info.wanted.firstOrNull()?.region?.takeIf { it.isNotBlank() }?.let { Tag(it, accent = true) }
                    if (info.version.isNotBlank()) Tag("v${info.version}")
                }
            }
        }
        info.signed?.let { signed ->
            Text(
                if (signed) GhepText.SIGNED else GhepText.UNSIGNED,
                style = Monika.type.caption, color = if (signed) c.textSecondary else c.danger,
            )
        }
    }
}

/** Ảnh bìa; chưa tải được (không mạng, kho không có) thì là khung màu với icon hoặc tên game. */
@Composable
private fun Cover(info: PatchInfo) {
    var index by remember(info.covers) { mutableIntStateOf(0) }
    var loaded by remember(info.covers) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().height(200.dp).clip(Radius.large)
            .background(if (loaded) SolidColor(Monika.colors.surface) else primaryGradient()),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            val icon = info.icon
            if (icon != null) Image(icon, null, Modifier.size(96.dp), filterQuality = FilterQuality.None)
            else Text(info.game, Modifier.padding(24.dp), style = Monika.type.pageTitle, color = Color.White, textAlign = TextAlign.Center)
        }
        info.covers.getOrNull(index)?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = "Ảnh bìa ${info.game}",
                modifier = Modifier.fillMaxSize().padding(10.dp),
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { index++ },
            )
        }
    }
}

@Composable
private fun GameIcon(info: PatchInfo) {
    val c = Monika.colors
    Box(Modifier.size(56.dp).clip(Radius.medium).background(c.surface), contentAlignment = Alignment.Center) {
        val icon = info.icon
        // Icon trong ROM chỉ 32×32: phóng nguyên điểm ảnh cho nét.
        if (icon != null) Image(icon, "Icon ${info.game}", Modifier.size(48.dp), filterQuality = FilterQuality.None)
        else Text(info.game.take(1).uppercase(), style = Monika.type.cardTitle, color = c.text)
    }
}

/** Cảnh báo "đúng game nhưng sai bản": chỉ để người chơi biết vì sao, không có nút ghép. */
@Composable
private fun Wrong(wrong: List<WrongRom>) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(GhepText.WRONG_TITLE, style = Monika.type.sectionTitle, color = c.danger)
            GhepText.wrongShown(wrong).forEach { w ->
                Column {
                    Text(w.name, style = Monika.type.bodyStrong, color = c.text)
                    Text(GhepText.wrongReason(w.reason), style = Monika.type.caption, color = c.textSecondary)
                }
            }
            GhepText.wrongMore(wrong)?.let { Text(it, style = Monika.type.caption, color = c.textSecondary) }
            Text(GhepText.WRONG_BODY, style = Monika.type.body, color = c.text)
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
        list.forEach { w ->
            MonikaCard(Modifier.fillMaxWidth()) {
                Text(GhepText.needTitle(w), style = Monika.type.sectionTitle, color = c.text)
                if (list.size > 1) Text("Đĩa ${w.disc}", style = Monika.type.caption, color = c.textSecondary)
                Text(GhepText.HASH_LABEL, style = Monika.type.bodyStrong, color = c.text)
                Text(GhepText.hashLine(w), style = Monika.type.caption, color = c.textSecondary)
            }
        }
    }
}
