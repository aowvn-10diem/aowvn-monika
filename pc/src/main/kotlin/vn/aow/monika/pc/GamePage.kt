package vn.aow.monika.pc

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Trang một game: chơi, xem save, mở thư mục. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun GamePage(game: PcGame, played: PlayLog.Played, savesOf: (PcGame) -> List<File>, transfer: SaveButtons?, error: String?, onBack: () -> Unit, onPlay: () -> Unit, onOpenFolder: (File) -> Unit, engines: EngineChoice? = null) {
    val c = Monika.colors
    var note by remember(game) { mutableStateOf<SaveNote?>(null) }
    var working by remember(game) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(action: suspend (PcGame) -> SaveNote?) {
        if (working) return
        working = true
        scope.launch { try { note = action(game) ?: note } finally { working = false } }
    }
    val saves by produceState<List<File>?>(null, game, played, note) { value = withContext(Dispatchers.IO) { runCatching { savesOf(game).filterNot { it.extension == "png" } }.getOrDefault(emptyList()) } }
    // Vào trang là đứng sẵn ở nút Chơi: phím Enter hoặc nút A lần nữa là chơi.
    val play = remember { FocusRequester() }
    LaunchedEffect(game.file) { runCatching { play.requestFocus() } }
    ScrollPage(game.title) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            SystemArt(game, Modifier.size(132.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    listOf(game.system.name, if (played.count == 0) "Chưa chơi" else "Đã chơi ${played.count} lần, lần cuối ${dayAndTime(played.last)}").joinToString(" · "),
                    style = Monika.type.body, color = c.textSecondary,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (played.count == 0) "Chơi" else "Chơi tiếp", Modifier.focusRequester(play), onPlay)
                    SoftButton("Quay lại", onClick = onBack)
                }
                error?.let { Text(it, style = Monika.type.body, color = c.danger) }
            }
        }
        SavesCard(saves, transfer, working, note, run = ::run, onOpenFolder)
        if (engines != null && game.system.isJava) EngineCard(game, played, engines)
        MonikaCard {
            Text("Tệp game", style = Monika.type.cardTitle, color = c.text)
            InfoRow("Tên tệp", game.file.name)
            InfoRow("Thư mục", game.file.parent.orEmpty())
            InfoRow("Dung lượng", sizeText(game.file.length()))
            SoftButton("Mở thư mục chứa game") { game.file.parentFile?.let(onOpenFolder) }
        }
    }
}

/** Xem và đổi trình chạy của một game Java. */
internal class EngineChoice(val of: (PcGame) -> JavaEngine?, val change: (PcGame, JavaEngine) -> Unit)

@Composable
private fun EngineCard(game: PcGame, played: PlayLog.Played, engines: EngineChoice) {
    val scope = rememberCoroutineScope()
    var turn by remember(game) { mutableStateOf(0) }
    val engine by produceState<JavaEngine?>(null, game, played, turn) { value = withContext(Dispatchers.IO) { runCatching { engines.of(game) }.getOrNull() } }
    val now = engine ?: return
    MonikaCard {
        Text("Cách chạy game Java", style = Monika.type.cardTitle, color = Monika.colors.text)
        InfoRow("Đang dùng", now.label)
        SoftButton("Đổi sang ${now.other.label.replaceFirstChar(Char::lowercase)}") { scope.launch { withContext(Dispatchers.IO) { runCatching { engines.change(game, now.other) } }; turn++ } }
        Text(
            if (now == JavaEngine.NANO) "Game vào không được, sai hình hoặc sai tiếng thì đổi thử. Save đi theo khi đổi." else "Trình chạy nhẹ tốn ít bộ nhớ hơn và vào game nhanh hơn. Save đi theo khi đổi.",
            style = Monika.type.caption, color = Monika.colors.textSecondary,
        )
    }
}

/** Các tệp save đang có và nút chuyển save. [list] null là còn đang xem. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavesCard(list: List<File>?, transfer: SaveButtons?, working: Boolean, note: SaveNote?, run: (suspend (PcGame) -> SaveNote?) -> Unit, onOpenFolder: (File) -> Unit) {
    val c = Monika.colors
    MonikaCard {
        Text("Save của game này", style = Monika.type.cardTitle, color = c.text)
        when {
            list == null -> Text("Đang xem", style = Monika.type.body, color = c.textSecondary)
            list.isEmpty() -> Text("Chưa có save nào.", style = Monika.type.body, color = c.textSecondary)
            else -> list.take(MAX_SAVES).forEach { InfoRow(saveKind(it), dayAndTime(it.lastModified()) + " · " + sizeText(it.length())) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!list.isNullOrEmpty()) SoftButton("Mở thư mục save") { onOpenFolder(list.first().parentFile) }
            if (transfer != null) {
                if (list.orEmpty().any { it.extension.equals("srm", ignoreCase = true) }) SoftButton("Xuất save") { run(transfer.export) }
                SoftButton("Nhập save") { run(transfer.import) }
            }
        }
        if (transfer != null) Text(
            if (working) "Đang làm, chờ một chút" else "Chuyển save giữa máy tính và điện thoại: xuất ở máy này, chép tệp sang máy kia, mở đúng game đó rồi nhập.",
            style = Monika.type.caption, color = c.textSecondary,
        )
        if (note != null) SaveResult(note, onOpenFolder)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SaveResult(n: SaveNote, onOpenFolder: (File) -> Unit) {
    // Cửa sổ thấp thì kết quả nằm dưới mép: tự cuộn tới.
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(n) { withFrameNanos {}; seen.bringIntoView() } // chờ dòng này có chỗ rồi mới cuộn
    Column(Modifier.bringIntoViewRequester(seen), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(n.text, style = Monika.type.body, color = if (n.failed) Monika.colors.danger else Monika.colors.text)
        n.folder?.let { SoftButton(n.folderLabel) { onOpenFolder(it) } }
    }
}

/** Hai nút chuyển save; hàm trả về null khi người dùng đóng hộp chọn tệp. */
internal class SaveButtons(val export: suspend (PcGame) -> SaveNote?, val import: suspend (PcGame) -> SaveNote?)

/** Kết quả một lần xuất hay nhập, kèm thư mục để mở xem. Mỗi lần là một đối tượng mới nên danh sách save được đọc lại. */
internal class SaveNote(val text: String, val failed: Boolean = false, val folder: File? = null, val folderLabel: String = "")

private const val MAX_SAVES = 8

@Composable
private fun InfoRow(label: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.width(150.dp), style = Monika.type.body, color = Monika.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, Modifier.weight(1f), style = Monika.type.body, color = Monika.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** "Zelda.state2" thành "Save nhanh 2". */
internal fun saveKind(file: File): String {
    val tail = file.name.lowercase().substringAfterLast(".state", "?")
    return when {
        tail == "?" -> "Save trong game"
        tail == ".auto" -> "Save tự động"
        else -> "Save nhanh ${tail.ifEmpty { "0" }}"
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")

internal fun dayAndTime(ms: Long): String = TIME.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

internal fun sizeText(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble()).replace('.', ',')
    bytes >= 1L shl 20 -> "${bytes shr 20} MB"
    else -> "${maxOf(1, bytes shr 10)} KB"
}
