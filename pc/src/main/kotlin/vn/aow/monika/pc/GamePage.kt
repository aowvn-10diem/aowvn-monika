package vn.aow.monika.pc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Trang một game: chơi, xem save, mở thư mục. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GamePage(game: PcGame, played: PlayLog.Played, savesOf: (PcGame) -> List<File>, error: String?, onBack: () -> Unit, onPlay: () -> Unit, onOpenFolder: (File) -> Unit) {
    val c = Monika.colors
    val saves by produceState<List<File>?>(null, game, played) { value = withContext(Dispatchers.IO) { runCatching { savesOf(game).filterNot { it.extension == "png" } }.getOrDefault(emptyList()) } }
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
        MonikaCard {
            Text("Save của game này", style = Monika.type.cardTitle, color = c.text)
            val list = saves
            when {
                list == null -> Text("Đang xem", style = Monika.type.body, color = c.textSecondary)
                list.isEmpty() -> Text("Chưa có save nào.", style = Monika.type.body, color = c.textSecondary)
                else -> {
                    list.take(MAX_SAVES).forEach { InfoRow(saveKind(it), dayAndTime(it.lastModified()) + " · " + sizeText(it.length())) }
                    SoftButton("Mở thư mục save") { onOpenFolder(list.first().parentFile) }
                }
            }
        }
        MonikaCard {
            Text("Tệp game", style = Monika.type.cardTitle, color = c.text)
            InfoRow("Tên tệp", game.file.name)
            InfoRow("Thư mục", game.file.parent.orEmpty())
            InfoRow("Dung lượng", sizeText(game.file.length()))
            SoftButton("Mở thư mục chứa game") { game.file.parentFile?.let(onOpenFolder) }
        }
    }
}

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
