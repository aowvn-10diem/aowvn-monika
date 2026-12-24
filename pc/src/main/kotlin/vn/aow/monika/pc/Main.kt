package vn.aow.monika.pc

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.library.BoxArts
import java.awt.Desktop
import java.awt.Dimension
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--tu-kiem") exitProcess(selfCheck(File(args[1]), File(args[2]), File(args[3])))
    app()
}

/** CI gọi: mở từng game trong [games] bằng đúng đường chạy thật, chụp khung hình cuối vào [out]; [config] để kiểm chữ ký. */
private fun selfCheck(games: File, out: File, config: File): Int {
    out.mkdirs()
    val retroArch = RetroArch(data = PcData())
    val found = GameScanner.scan(games)
    val report = found.mapIndexed { i, game ->
        val shot = File(out, "$i-${game.system.id}.png")
        val result = retroArch.play(game, found, listOf("--max-frames=300", "--max-frames-ss", "--max-frames-ss-path=${shot.path}"))
        "${game.system.id}\t${game.title}\t$result\t${shot.name}\t${shot.isFile}"
    }
    File(out, "ban-moi.txt").writeText(UpdateCheck.selfCheck(config))
    File(out, "ket-qua.tsv").writeText(report.joinToString("\n", postfix = "\n"))
    return if (found.isNotEmpty() && report.all { "\tPlayed\t" in it && it.endsWith("true") }) 0 else 1
}

private fun app() {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } // hộp chọn thư mục giống Windows
    val data = PcData()
    val retroArch = RetroArch(data = data)
    val config = PcCatalog.config
    val boxArt = config.boxArt
    // Ảnh bìa có nhiều nguồn: nguồn đầu hỏng thì thử nguồn kế theo config.
    val images = Images(File(data.cache, "anh")) { url ->
        val urls = BoxArts.alternatives(boxArt.imageSources, url) ?: listOf(url)
        urls.dropLast(1).firstNotNullOfOrNull { runCatching { Images.fetch(it) }.getOrNull() } ?: Images.fetch(urls.last())
    }
    val plays = PlayLog(data)
    val screens = WindowPlace.screens()
    val place = WindowPlace.fit(data.window, screens)
    application {
        val scope = rememberCoroutineScope()
        val windowState = rememberWindowState(
            placement = if (place.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = WindowPosition(place.x.dp, place.y.dp), size = DpSize(place.width.dp, place.height.dp),
        )
        var window by remember { mutableStateOf<ComposeWindow?>(null) }
        var state by remember { mutableStateOf(LibraryState(folders = data.gameDirs.map { it.path })) }
        var appearance by remember { mutableStateOf(data.appearance) }
        var update by remember { mutableStateOf<PcAppInfo?>(null) }

        val actions = remember {
            object : ShellActions {
                private var beforeFullscreen = WindowPlacement.Floating

                override fun pickFolder() {
                    if (state.playing != null) return
                    val chooser = JFileChooser(state.folders.lastOrNull()).apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        dialogTitle = "Chọn thư mục chứa game"
                    }
                    if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return
                    useFolders(state.folders + chooser.selectedFile.absolutePath)
                }

                fun useFolders(folders: List<String>) {
                    val kept = folders.distinct()
                    data.gameDirs = kept.map(::File)
                    state = state.copy(folders = kept, games = if (kept.isEmpty()) emptyList() else state.games, scanning = false)
                    rescan()
                }

                override fun rescan() {
                    val folders = state.folders
                    if (folders.isEmpty() || state.scanning || state.playing != null) return
                    state = state.copy(scanning = true, error = null)
                    scope.launch {
                        val games = withContext(Dispatchers.IO) { GameScanner.scan(folders.map(::File)) }
                        // Người dùng có thể đã đổi thư mục trong lúc quét.
                        if (state.folders == folders) state = state.copy(games = games, scanning = false)
                    }
                }

                override fun toggleFullscreen() {
                    if (leaveFullscreen()) return
                    beforeFullscreen = windowState.placement
                    windowState.placement = WindowPlacement.Fullscreen
                }

                override fun leaveFullscreen(): Boolean {
                    if (windowState.placement != WindowPlacement.Fullscreen) return false
                    windowState.placement = beforeFullscreen
                    return true
                }
            }
        }
        val shell = remember { Shell(actions) }
        // Monika Pack: cạnh app có gói thì mở thẳng màn ghép, tới khi ghép xong hoặc người chơi đóng.
        var packs by remember { mutableStateOf(runCatching { PcPack.loadAll(PcPack.appDir()).takeUnless { all -> all.all { it.isDone(data) } }.orEmpty() }) }
        val library = remember { LibraryView() }
        val feed = remember { HomeFeed(Feed(config.feed.url, data.cache), scope, onError = { File(data.logs, "bai-viet.txt").writeText("$it\n") }) }
        var feedOn by remember { mutableStateOf(data.feedOn(config.feed.enabled)) }
        val covers = remember { Covers(File(data.dir, "anh-bia.json"), BoxArts(Covers.web, File(data.cache, "ten-anh-bia"), { boxArt }), config.systems, posts = Feed(config.feed.url, data.cache)::index) }
        fun turnFeed(on: Boolean) { feedOn = on; data.feedChoice = on }

        fun play(game: PcGame) {
            if (state.playing != null) return
            state = state.copy(playing = game, error = null)
            shell.page = Page.LIBRARY // chỗ hiện "Đang chơi" và lỗi nếu game không mở được
            scope.launch {
                val result = withContext(Dispatchers.IO) { retroArch.play(game, state.games) }
                if (result == RetroArch.Result.Played) withContext(Dispatchers.IO) { plays.mark(game) }
                state = state.copy(playing = null, error = (result as? RetroArch.Result.Failed)?.message)
            }
        }

        Window(
            onCloseRequest = ::exitApplication, title = "AowVN Monika", icon = painterResource("monika_logo.webp"),
            state = windowState, onPreviewKeyEvent = shell::onPreviewKey, onKeyEvent = shell::onKey,
        ) {
            val dark = appearance.isDark()
            LaunchedEffect(Unit) {
                window = this@Window.window.apply {
                    // Màn nhỏ hoặc tỉ lệ 200% có thể hẹp hơn mức tối thiểu.
                    minimumSize = Dimension(minOf(WindowPlace.MIN_WIDTH, screens[0].width), minOf(WindowPlace.MIN_HEIGHT, screens[0].height))
                }
                actions.rescan()
                withContext(Dispatchers.IO) { images.trim() }
            }
            LaunchedEffect(dark) {
                val colors = if (dark) DarkColors else LightColors
                this@Window.window.background = java.awt.Color(colors.bg.toArgb()) // không chớp trắng khi kéo giãn cửa sổ
                Windows.paintTitleBar(this@Window.window.windowHandle, colors)
            }
            LaunchedEffect(Unit) { rememberPlace(windowState, place) { withContext(Dispatchers.IO) { data.window = it } } }
            LaunchedEffect(Unit) {
                watchPads({ this@Window.window.isFocused && state.playing == null }, { shell.padConnected = it }, shell::onPad)
            }
            LaunchedEffect(Unit) {
                update = withContext(Dispatchers.IO) { runCatching { UpdateCheck(data.dir).find() }.getOrNull() }
                shell.newVersion = update?.latestVersionName
            }
            LaunchedEffect(state.games, feedOn) { covers.resolve(state.games, feedOn) }
            MonikaTheme(dark) {
                if (PackGate(packs, data, shell, ::play, onPatched = { state = state.copy(folders = data.gameDirs.map { it.path }); actions.rescan() }) { packs = Result.success(emptyList()) }) return@MonikaTheme
                CompositionLocalProvider(LocalImages provides images, LocalCovers provides covers) {
                    ShellFrame(shell) { page ->
                        when (page) {
                            Page.HOME -> HomePage(config, state, plays, feed, feedOn, turnOnFeed = { turnFeed(true) }, openLibrary = { library.open = it?.file?.path; shell.page = Page.LIBRARY }, play = ::play)
                            Page.LIBRARY -> LibraryScreen(state, library, plays, retroArch.slots::filesOf, actions::pickFolder, actions::rescan, ::play, ::openFolder)
                            Page.KEYS -> KeysScreen()
                            Page.SETTINGS -> SettingsScreen(
                                state.folders, appearance, feedOn, VERSION, actions::pickFolder,
                                onRemoveFolder = { actions.useFolders(state.folders - it) },
                                onAppearance = { appearance = it; data.appearance = it }, onFeed = ::turnFeed,
                                onOpenSaves = { openFolder(data.saves) }, checksDaily = UpdateCheck.OFFICIAL, update = update, onUpdate = { update?.let { Web.browse(it.url) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openFolder(dir: File) { runCatching { Desktop.getDesktop().open(dir) } }

/** jpackage tự đặt; chạy từ Gradle thì không có. */
private val VERSION = System.getProperty("jpackage.app-version") ?: "dev"

/** Ghi lại chỗ và cỡ cửa sổ nửa giây sau lần đổi cuối. Lúc phóng to hay toàn màn hình thì giữ cỡ của cửa sổ thường. */
private suspend fun rememberPlace(state: WindowState, start: WindowPlace, save: suspend (WindowPlace) -> Unit) {
    var last = start
    snapshotFlow { Triple(state.placement, state.position, state.size) }.collectLatest { (placement, position, size) ->
        delay(500)
        val now = when (placement) {
            WindowPlacement.Floating -> WindowPlace(
                position.x.value.toInt(), position.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt(), maximized = false,
            )
            WindowPlacement.Maximized -> last.copy(maximized = true)
            WindowPlacement.Fullscreen -> last
        }
        if (now != last) save(now)
        last = now
    }
}
