package vn.aow.monika.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.ui.ghep.GhepText
import java.awt.Desktop
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/** Màn ghép đang ở bước nào. */
sealed interface PackStep {
    data class Need(val scan: PackScan = PackScan(), val searched: Boolean = false) : PackStep
    data object Scanning : PackStep
    data class Found(val roms: List<PcRom>) : PackStep
    data class Patching(val percent: Int) : PackStep
    data class Done(val out: File) : PackStep
    data class Failed(val message: String) : PackStep
}

/** Các thư mục quen để "Tự động tìm game". */
private fun searchRoots(data: PcData): List<File> {
    val home = File(System.getProperty("user.home"))
    return listOf(PcPack.appDir(), File(home, "Downloads"), File(home, "Desktop"), File(home, "Documents")) + data.gameDirs
}

/**
 * Màn của Monika Pack: tìm hoặc chọn tệp game gốc, ghép, rồi chơi. [onClose] về Thư viện; [play] mở game vừa ghép.
 */
@Composable
fun PackScreen(
    pack: PcPack, data: PcData, onPatched: (File) -> Unit, play: ((File) -> Unit)?, onClose: () -> Unit,
    games: List<PcPack> = emptyList(), onSelect: (PcPack) -> Unit = {},
) {
    var step by remember { mutableStateOf<PackStep>(PackStep.Need()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val stop = remember { AtomicBoolean() }
    val scope = rememberCoroutineScope()

    fun run(block: suspend () -> PackStep) {
        job = scope.launch {
            val next = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                PackStep.Failed(e.message ?: "Ghép không thành công.")
            }
            ensureActive()
            step = next
        }
    }

    fun result(scan: PackScan) = if (scan.found.isEmpty()) PackStep.Need(scan, searched = true) else PackStep.Found(scan.found)

    fun search(roots: List<File>) {
        stop.set(false)
        step = PackStep.Scanning
        run { result(pack.find(roots) { stop.get() }) }
    }

    fun pickFile() {
        val chooser = JFileChooser(data.gameDir).apply { dialogTitle = GhepText.PICK_FILE }
        chooser.fileFilter = FileNameExtensionFilter("Tệp game", *(pack.extensions + "zip").toTypedArray())
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        val file = chooser.selectedFile
        step = PackStep.Scanning
        run { result(pack.check(file)) }
    }

    fun pickFolder() {
        val chooser = JFileChooser(data.gameDir).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = GhepText.PICK_FOLDER
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) search(listOf(chooser.selectedFile))
    }

    fun apply(rom: PcRom) {
        step = PackStep.Patching(0)
        run {
            // Ngoài thư mục app, cùng chỗ với save: thay bản mới hay giải nén lại không mất game đã ghép.
            val games = data.patchedDir
            val out = pack.apply(rom, games) { p -> scope.launch { if (step is PackStep.Patching) step = PackStep.Patching(p) } }
            data.addGameDir(games)
            pack.markDone(data, out)
            onPatched(out)
            PackStep.Done(out)
        }
    }

    PackContent(
        pack, step,
        onSearch = { search(searchRoots(data)) }, onPickFile = ::pickFile, onPickFolder = ::pickFolder,
        onStop = { stop.set(true) }, onApply = ::apply, onRetry = { step = PackStep.Need() },
        onOpenFolder = { runCatching { Desktop.getDesktop().open(it.parentFile) } }, play = play,
        onClose = { job?.cancel(); stop.set(true); onClose() },
        games = games, done = games.filter { it.isDone(data) }, onSelect = onSelect,
    )
}

/** Một chỗ gọi từ Main: true khi đang hiện màn gói (thay cho khung app). */
@Composable
fun PackGate(packs: Result<List<PcPack>>, data: PcData, shell: Shell, play: (PcGame) -> Unit, onPatched: () -> Unit, onClose: () -> Unit): Boolean {
    val error = packs.exceptionOrNull()
    val all = packs.getOrNull().orEmpty()
    if (error == null && all.isEmpty()) return false
    // Như Android: mở mục đầu tiên chưa ghép; người chơi đổi được sang game khác trong gói.
    var selected by remember { mutableStateOf<PcPack?>(null) }
    val loaded = selected ?: all.firstOrNull { !it.isDone(data) } ?: all.firstOrNull()
    if (selected == null) selected = loaded
    // Nút và vòng chọn (bàn phím, tay cầm) cần Shell, giống khi nằm trong ShellFrame.
    val focusManager = LocalFocusManager.current
    SideEffect { shell.focusManager = focusManager }
    CompositionLocalProvider(LocalShell provides shell) {
        if (loaded == null) {
            val c = Monika.colors
            Column(Modifier.fillMaxSize().background(c.bg).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(GhepText.INVALID_TITLE, style = Monika.type.sectionTitle, color = c.danger)
                Text(error?.message ?: "", style = Monika.type.body, color = c.text)
                SoftButton(GhepText.CLOSE, onClick = onClose)
            }
        } else {
        fun gameOf(out: File): PcGame? = PcCatalog.forExtension(out.extension)?.let { PcGame(out.parentFile.name, it, out) }
        val playable = loaded.extensions.any { PcCatalog.forExtension(it) != null }
        key(loaded) {
            PackScreen(
                loaded, data, onPatched = { onPatched() },
                play = if (!playable) null else { out -> gameOf(out)?.let { onClose(); play(it) } },
                onClose = onClose, games = all, onSelect = { selected = it },
            )
        }
        }
    }
    return true
}

@Composable
internal fun PackContent(
    pack: PcPack, step: PackStep,
    onSearch: () -> Unit, onPickFile: () -> Unit, onPickFolder: () -> Unit, onStop: () -> Unit,
    onApply: (PcRom) -> Unit, onRetry: () -> Unit, onOpenFolder: (File) -> Unit, play: ((File) -> Unit)?, onClose: () -> Unit,
    games: List<PcPack> = emptyList(), done: List<PcPack> = emptyList(), onSelect: (PcPack) -> Unit = {},
) {
    val c = Monika.colors
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).verticalScroll(scroll).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(pack.entry.title, style = Monika.type.pageTitle, color = c.text)
            val version = pack.entry.version.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            Text(GhepText.TITLE + version, style = Monika.type.body, color = c.textSecondary)
            if (pack.entry.note.isNotBlank()) Text(pack.entry.note, style = Monika.type.body, color = c.text)

            when (step) {
                is PackStep.Need -> {
                    if (games.size > 1) MonikaCard {
                        Text("Gói này có ${games.size} game, chọn game muốn ghép", style = Monika.type.bodyStrong, color = c.text)
                        games.forEach { g ->
                            val name = g.entry.title + if (g in done) " · đã ghép" else ""
                            if (g === pack) PrimaryButton(name) {} else SoftButton(name, onClick = { onSelect(g) })
                        }
                    }
                    Need(pack, step, onSearch, onPickFile, onPickFolder)
                }
                PackStep.Scanning -> MonikaCard {
                    Text(GhepText.SCANNING, style = Monika.type.bodyStrong, color = c.text)
                    LinearProgressIndicator()
                    SoftButton(GhepText.STOP_SCAN, onClick = onStop)
                }
                is PackStep.Found -> MonikaCard {
                    Text(GhepText.READY_TITLE, style = Monika.type.sectionTitle, color = c.text)
                    Text(GhepText.READY_BODY, style = Monika.type.body, color = c.text)
                    step.roms.forEach { rom ->
                        Text(rom.name, style = Monika.type.caption, color = c.textSecondary)
                        PrimaryButton(GhepText.APPLY) { onApply(rom) }
                    }
                }
                is PackStep.Patching -> MonikaCard {
                    Text(GhepText.PATCHING, style = Monika.type.bodyStrong, color = c.text)
                    LinearProgressIndicator({ step.percent / 100f })
                }
                is PackStep.Done -> MonikaCard {
                    Text(GhepText.DONE_TITLE, style = Monika.type.sectionTitle, color = c.text)
                    val where = if (PcCatalog.forExtension(step.out.extension) != null)
                        "Game \"${step.out.parentFile.name}\" đã có trong Thư viện" else "Bản ghép nằm ở đường dẫn dưới đây"
                    Text("Đã ghép bản Việt hóa. $where, ROM gốc giữ nguyên.", style = Monika.type.body, color = c.text)
                    Text(step.out.path, style = Monika.type.caption, color = c.textSecondary)
                    if (play != null) PrimaryButton("Chơi ngay") { play(step.out) }
                    SoftButton("Mở thư mục") { onOpenFolder(step.out) }
                }
                is PackStep.Failed -> MonikaCard {
                    Text(GhepText.FAILED_TITLE, style = Monika.type.sectionTitle, color = c.danger)
                    Text(step.message, style = Monika.type.body, color = c.text)
                    PrimaryButton(GhepText.RETRY, onClick = onRetry)
                }
            }
            SoftButton(GhepText.CLOSE, onClick = onClose)
        }
        MonikaScrollbar(rememberScrollbarAdapter(scroll))
    }
}

@Composable
private fun Need(pack: PcPack, step: PackStep.Need, onSearch: () -> Unit, onPickFile: () -> Unit, onPickFolder: () -> Unit) {
    val c = Monika.colors
    if (step.scan.wrong.isNotEmpty()) MonikaCard {
        Text(GhepText.WRONG_TITLE, style = Monika.type.sectionTitle, color = c.danger)
        val clipboard = LocalClipboardManager.current
        var copied by remember(step.scan.wrong) { mutableStateOf<String?>(null) }
        GhepText.wrongShown(step.scan.wrong).forEach { w ->
            Text("${w.name}: ${GhepText.wrongReason(w.reason)}", style = Monika.type.caption, color = c.textSecondary)
            w.crc32?.let { crc ->
                Text(GhepText.crcLine(crc), style = Monika.type.caption, color = c.text)
                SoftButton(if (copied == w.name) GhepText.COPIED else GhepText.COPY_CRC) {
                    clipboard.setText(AnnotatedString(crc.uppercase()))
                    copied = w.name
                }
            }
        }
        GhepText.wrongMore(step.scan.wrong)?.let { Text(it, style = Monika.type.caption, color = c.textSecondary) }
        Text(GhepText.WRONG_BODY, style = Monika.type.body, color = c.text)
        if (GhepText.wrongShown(step.scan.wrong).any { it.crc32 != null }) {
            Text(GhepText.SEND_CRC, style = Monika.type.body, color = c.text)
        }
    }
    MonikaCard {
        if (pack.wanted.size > 1) Text(GhepText.ANY_OF, style = Monika.type.body, color = c.text)
        pack.wanted.forEach { w ->
            Text(GhepText.needTitle(w), style = Monika.type.sectionTitle, color = c.text)
            Text(GhepText.HASH_LABEL, style = Monika.type.bodyStrong, color = c.text)
            Text(GhepText.hashLine(w), style = Monika.type.caption, color = c.textSecondary)
        }
        if (step.searched && step.scan.wrong.isEmpty()) Text(GhepText.FOLDER_HINT, style = Monika.type.body, color = c.text)
        PrimaryButton("Tự động tìm game", onClick = onSearch)
        SoftButton(GhepText.PICK_FILE, onClick = onPickFile)
        if (step.searched) SoftButton(GhepText.PICK_FOLDER, onClick = onPickFolder)
    }
}
