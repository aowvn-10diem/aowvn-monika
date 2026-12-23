package vn.aow.monika.pc

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--tu-kiem") exitProcess(selfCheck(File(args[1]), File(args[2])))
    app()
}

/** CI gọi: mở từng game trong [games] bằng đúng đường chạy thật, chụp khung hình cuối vào [out]. */
private fun selfCheck(games: File, out: File): Int {
    out.mkdirs()
    val retroArch = RetroArch(data = PcData())
    val found = GameScanner.scan(games)
    val report = found.mapIndexed { i, game ->
        val shot = File(out, "$i-${game.system.id}.png")
        val result = retroArch.play(game, listOf("--max-frames=300", "--max-frames-ss", "--max-frames-ss-path=${shot.path}"))
        "${game.system.id}\t${game.title}\t$result\t${shot.name}\t${shot.isFile}"
    }
    File(out, "ket-qua.tsv").writeText(report.joinToString("\n", postfix = "\n"))
    return if (found.isNotEmpty() && report.all { "\tPlayed\t" in it && it.endsWith("true") }) 0 else 1
}

private fun app() {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } // hộp chọn thư mục giống Windows
    val data = PcData()
    val retroArch = RetroArch(data = data)
    application {
        val scope = rememberCoroutineScope()
        var state by remember { mutableStateOf(HomeState(folder = data.gameDir?.path)) }

        fun scan() {
            val folder = state.folder ?: return
            state = state.copy(scanning = true, error = null)
            scope.launch {
                val games = withContext(Dispatchers.IO) { GameScanner.scan(File(folder)) }
                // Người dùng có thể đã đổi thư mục trong lúc quét.
                if (state.folder == folder) state = state.copy(games = games, scanning = false)
            }
        }

        Window(
            onCloseRequest = ::exitApplication, title = "AowVN Monika", icon = painterResource("monika_logo.webp"),
            state = rememberWindowState(size = DpSize(1120.dp, 760.dp)),
        ) {
            LaunchedEffect(Unit) { scan() }
            PcTheme {
                HomeScreen(
                    state,
                    onPickFolder = {
                        val chooser = JFileChooser(state.folder).apply {
                            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                            dialogTitle = "Chọn thư mục chứa game"
                        }
                        if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
                            data.gameDir = chooser.selectedFile
                            state = state.copy(folder = chooser.selectedFile.path, games = emptyList())
                            scan()
                        }
                    },
                    onRescan = ::scan,
                    onPlay = { game ->
                        if (state.playing == null) {
                            state = state.copy(playing = game, error = null)
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { retroArch.play(game) }
                                state = state.copy(playing = null, error = (result as? RetroArch.Result.Failed)?.message)
                            }
                        }
                    },
                )
            }
        }
    }
}
