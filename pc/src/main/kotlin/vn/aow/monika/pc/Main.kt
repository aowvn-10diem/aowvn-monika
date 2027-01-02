package vn.aow.monika.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.library.BoxArts
import vn.aow.monika.library.SavePack
import vn.aow.monika.library.SaveTransferException
import java.awt.Desktop
import java.awt.Dimension
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.concurrent.thread
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--tu-kiem") exitProcess(selfCheck(File(args[1]), File(args[2]), File(args[3]), inFrame = "retroarch" !in args))
    if (args.firstOrNull() == "--tu-kiem-java") exitProcess(selfCheckJava(File(args[1]), File(args[2]), "tay-cam" in args, "khung" in args))
    if (args.firstOrNull() == "--ve-chao") return drawSplashImages(File(args[1])) // Gradle gọi lúc đóng gói
    // JavaPlayer gọi, ở tiến trình riêng: <trình chạy.jar> <game.jar> <thư mục dữ liệu> <rộng> <cao> [khung]
    if (args.firstOrNull() == "--choi-java") return runJavaGame(File(args[1]), File(args[2]), File(args[3]), args[4].toInt(), args[5].toInt(), inFrame = args.getOrNull(6) == "khung")
    app()
}

/** CI gọi: mở từng game trong [games] bằng đúng đường chạy thật, chụp khung hình cuối vào [out]; [config] để kiểm chữ ký; [inFrame] false là qua RetroArch. */
private fun selfCheck(games: File, out: File, config: File, inFrame: Boolean): Int {
    out.mkdirs()
    val data = PcData()
    data.playInside = inFrame
    val retroArch = RetroArch(data = data)
    val found = GameScanner.scan(games)
    val report = found.mapIndexed { i, game ->
        val shot = File(out, "$i-${game.system.id}.png")
        val result = retroArch.play(game, found, RetroArch.Trial(300, shot)).let {
            val folder = game.system.coreFolder
            if (it != RetroArch.Result.Played || data.saves.walk().maxDepth(2).any { dir -> dir.isDirectory && dir.name == folder }) it
            else RetroArch.Result.Failed("Không lưu save vào thư mục $folder")
        }
        "${game.system.id}\t${game.title}\t$result\t${shot.name}\t${shot.isFile}"
    }
    File(out, "chuyen-save.txt").writeText(runCatching { checkSaves(SaveTransfer(data, retroArch), retroArch, found, out) }.fold({ "ĐẠT: $it" }, { "LỖI chuyển save: $it" }))
    File(out, "ban-moi.txt").writeText(UpdateCheck.selfCheck(config))
    File(out, "ket-qua.tsv").writeText(report.joinToString("\n", postfix = "\n"))
    return if (found.isNotEmpty() && report.all { "\tPlayed\t" in it && it.endsWith("true") }) 0 else 1
}

/**
 * CI gọi (kiem-java.py): mở lần lượt từng game Java bằng đúng đường của Thư viện; [pad] thì đóng giả tay cầm bấm lần lượt mọi nút.
 * [inFrame] thì chơi trong khung: bấm lần lượt mọi phím, chạm giữa hình, chụp hình cạnh [out] rồi thoát.
 */
private fun selfCheckJava(games: File, out: File, pad: Boolean, inFrame: Boolean): Int {
    val data = PcData()
    data.playInside = inFrame
    val buttons = Pad.entries.map { PadState(it.mask, 0, 0, if (it == Pad.LT) 255 else 0, if (it == Pad.RT) 255 else 0) }
    val steps = generateSequence(0) { it + 1 }.map { if (it % 20 < 10) buttons[it / 20 % buttons.size] else PadState(0, 0, 0) }.iterator()
    val onSession = { session: CoreSession? ->
        if (session != null) thread(isDaemon = true) {
            while (session.frame == 0) Thread.sleep(50)
            Thread.sleep(2_000)
            session.withPicture { it.image.encodeToData()?.bytes }?.let { File(out.path + "-${session.game.file.parentFile.name}.png").writeBytes(it) }
            for (key in PhoneKey.entries) for (down in listOf(true, false)) { session.phoneKey(key, down); Thread.sleep(40) }
            for (touch in listOf(0.5f to 0.25f, null)) { session.input(0, true, touch); Thread.sleep(40) }
            Thread.sleep(8_000) // game xấu cần thì giờ thử hết cách của nó
            session.quit()
        }
    }
    val retroArch = RetroArch(data = data, onSession = onSession, java = if (pad) JavaPlayer(data, pad = { port -> if (port == 0) steps.next() else null }) else JavaPlayer(data))
    val found = GameScanner.scan(games).sortedBy { it.file.path }
    out.writeText(found.joinToString("") { "${it.system.id}\t${it.file.name}\t${retroArch.play(it, found)}\t${retroArch.slots.filesOf(it)}\n" })
    return 0
}

private val TRIAL = RetroArch.Trial(300)

/** Xuất save game vừa ghi, sửa một byte, nhập lại, chơi tiếp: game thử tự ghi byte 1 = byte 0 + 1 nên biết nó có đọc save đã nhập không. */
private fun checkSaves(transfer: SaveTransfer, retroArch: RetroArch, found: List<PcGame>, out: File): String {
    val pack = File(out, "save-thu.zip")
    fun exported(game: PcGame): ByteArray {
        transfer.export(game, pack)
        return pack.inputStream().use { SavePack.read(pack.name, it) }.getValue(SavePack.RAM)
    }
    fun next(b: Byte) = (b + 1).toByte()
    // Trong bộ thử còn có game hỏng cùng hệ, chưa từng ghi save.
    fun played(system: String) = found.first { it.system.id == system && retroArch.slots.ramOf(it) != null }
    val sizes = listOf("gba", "nds").map { system ->
        val game = played(system)
        val name = game.system.name
        val first = exported(game)
        check(first[1] == next(first[0])) { "game $name ghi ${first[0]}, ${first[1]}" }
        val mine = first.copyOf().also { it[0] = 65; it[1] = 0 }
        pack.outputStream().use { SavePack.write(it, mapOf(SavePack.RAM to mine), transfer.manifest(game)) }
        val backup = checkNotNull(transfer.import(game, found, pack).backup) { "$name: không sao lưu save cũ" }
        check(backup.listFiles()!!.single().readBytes().contentEquals(first)) { "$name: bản sao lưu khác save cũ" }
        check(retroArch.play(game, found, TRIAL) == RetroArch.Result.Played) { "$name: không chơi tiếp được" }
        val after = exported(game)
        check(after[0] == 65.toByte() && after[1] == 66.toByte()) { "game $name không đọc save đã nhập: ${after[0]}, ${after[1]}" }
        check(after.size == mine.size) { "$name: cỡ save đổi từ ${mine.size} thành ${after.size}" }
        "$name ${after.size} byte"
    }

    val ps1 = played("ps1")
    val card = exported(ps1)
    transfer.import(ps1, found, pack)
    check(retroArch.play(ps1, found, TRIAL) == RetroArch.Result.Played && exported(ps1).contentEquals(card)) { "thẻ nhớ PS1 đổi sau khi nhập" }
    return "${sizes.joinToString()}, thẻ PS1 ${card.size} byte"
}

@OptIn(ExperimentalComposeUiApi::class) // WindowDecoration
private fun app() {
    if (System.getProperty(RENDER_API) == null && !Windows.hasGraphicsCard()) System.setProperty(RENDER_API, "SOFTWARE_FAST") // trước khi có cửa sổ nào
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } // hộp chọn thư mục giống Windows
    val data = PcData()
    // Ván đang chơi trong khung; đặt từ luồng mở game, Compose đọc được ngay.
    var playing by mutableStateOf<PlayControl?>(null)
    var openPlay: (CoreSession) -> PlayControl? = { null }
    val retroArch = RetroArch(data = data, onSession = { session -> java.awt.EventQueue.invokeLater { playing = session?.let(openPlay) } })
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
    val motion = Windows.animations()
    application {
        val scope = rememberCoroutineScope()
        // Cửa sổ tự vẽ góc bo; người dùng tắt được trong Cài đặt, và tự về khung gốc khi máy không cho dựng.
        var round by remember { mutableStateOf(onWindows && data.roundFrame) }
        val windowState = remember(round) {
            val place = WindowPlace.fit(data.window, screens)
            val outer = if (round) place.grow(FRAME_MARGIN) else place
            WindowState(
                placement = if (place.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
                position = WindowPosition(outer.x.dp, outer.y.dp), size = DpSize(outer.width.dp, outer.height.dp),
            )
        }
        var frame by remember { mutableStateOf<WindowFrame?>(null) }
        var ready by remember { mutableStateOf(false) }
        var splash by remember { mutableStateOf(true) }
        var skipSplash by remember { mutableStateOf(false) }
        var inside by remember { mutableStateOf(data.playInside) }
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
                    frame?.let { it.toggleFullscreen(true); return }
                    beforeFullscreen = windowState.placement
                    windowState.placement = WindowPlacement.Fullscreen
                }

                override fun leaveFullscreen(): Boolean {
                    frame?.let { if (!it.fullscreen) return false; it.toggleFullscreen(false); return true }
                    if (windowState.placement != WindowPlacement.Fullscreen) return false
                    windowState.placement = beforeFullscreen
                    return true
                }
            }
        }
        openPlay = { PlayControl(it, data, actions) }
        fun close() {
            // Game đang chạy phải kịp ghi save rồi mới tắt Monika.
            playing?.session?.quitAndWait(3_000)
            exitApplication()
        }
        val transfer = remember { SaveTransfer(data, retroArch) }
        val saveButtons = remember { saveButtons(transfer, { window }) { state.games } }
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

        key(round) { Window(
            onCloseRequest = ::close, title = "AowVN Monika", icon = painterResource("monika_logo.webp"),
            state = windowState, visible = ready || !round, decoration = if (round) WindowDecoration.Undecorated(0.dp) else WindowDecoration.SystemDefault, transparent = round,
            onPreviewKeyEvent = { if (splash && it.type == KeyEventType.KeyDown) skipSplash = true; playing?.onPreviewKey(it) ?: shell.onPreviewKey(it) },
            onKeyEvent = { playing?.onKey(it) ?: shell.onKey(it) },
        ) {
            val dark = appearance.isDark()
            val focus = LocalWindowInfo.current
            LaunchedEffect(Unit) {
                // Dựng khung trước khi cửa sổ hiện, để không lóe lên cửa sổ không khung.
                if (round) {
                    frame = WindowFrame.install(this@Window.window)
                    if (frame == null) { round = false; return@LaunchedEffect }
                    ready = true
                } else frame = null
                window = this@Window.window.apply {
                    val margin = if (round) 2 * FRAME_MARGIN else 0
                    // Màn nhỏ hoặc tỉ lệ 200% có thể hẹp hơn mức tối thiểu.
                    minimumSize = Dimension(minOf(WindowPlace.MIN_WIDTH, screens[0].width) + margin, minOf(WindowPlace.MIN_HEIGHT, screens[0].height) + margin)
                }
                actions.rescan()
                withContext(Dispatchers.IO) { images.trim() }
            }
            LaunchedEffect(dark) {
                if (round) return@LaunchedEffect // tự vẽ cả thanh tiêu đề
                val colors = if (dark) DarkColors else LightColors
                this@Window.window.background = java.awt.Color(colors.bg.toArgb()) // không chớp trắng khi kéo giãn cửa sổ
                Windows.paintTitleBar(this@Window.window.windowHandle, colors)
            }
            LaunchedEffect(Unit) {
                rememberPlace(windowState, place, margin = { if (round && frame?.flat != true) FRAME_MARGIN else 0 }, fullscreen = { frame?.fullscreen == true }) { withContext(Dispatchers.IO) { data.window = it } }
            }
            LaunchedEffect(Unit) {
                watchPads({ this@Window.window.isFocused && state.playing == null }, { shell.padConnected = it }, shell::onPad)
            }
            val play = playing
            val inGame = play != null && play.sheet == null
            LaunchedEffect(inGame) { if (System.getProperty("skiko.vsync.enabled") == null) waitForScreen(this@Window.window, !inGame) }
            LaunchedEffect(play) { if (play != null) snapshotFlow { focus.isWindowFocused }.collectLatest { play.onFocus(it) } }
            var slowGraphics by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(3_000) // cách vẽ chỉ chốt sau khung hình đầu
                val card = graphicsCard(this@Window.window)
                slowGraphics = isSlow(card)
                val how = "Vẽ bằng ${this@Window.window.renderApi}${if (slowGraphics) " (bằng CPU)" else ""}, ${card.lines().joinToString("; ") { it.trim() }}, khung ${if (frame == null) "của Windows" else "tự vẽ"}, ${System.getProperty("os.name")} ${System.getProperty("os.version")}\n"
                withContext(Dispatchers.IO) { runCatching { File(data.logs, "cua-so.txt").writeText(how) } }
            }
            LaunchedEffect(Unit) {
                update = withContext(Dispatchers.IO) { runCatching { UpdateCheck(data.dir).find() }.getOrNull() }
                shell.newVersion = update?.latestVersionName
            }
            LaunchedEffect(state.games, feedOn) { covers.resolve(state.games, feedOn) }
            MonikaTheme(dark) { MonikaFrame(frame, onArt = splash || play != null) {
                if (play != null) {
                    CompositionLocalProvider(LocalSlowGraphics provides slowGraphics) { PlayScreen(play, frame, fullscreen = frame?.fullscreen ?: (windowState.placement == WindowPlacement.Fullscreen)) }
                    return@MonikaFrame
                }
                val packing = packs.getOrNull()?.isNotEmpty() != false
                if (packing) Box(Modifier.fillMaxSize().padding(top = LocalTitleBar.current)) { PackGate(packs, data, shell, ::play, onPatched = { state = state.copy(folders = data.gameDirs.map { it.path }); actions.rescan() }) { packs = Result.success(emptyList()) } }
                if (!packing) CompositionLocalProvider(LocalImages provides images, LocalCovers provides covers) {
                    ShellFrame(shell) { page ->
                        when (page) {
                            Page.HOME -> HomePage(config, state, plays, feed, feedOn, turnOnFeed = { turnFeed(true) }, openLibrary = { library.open = it?.file?.path; shell.page = Page.LIBRARY }, play = ::play)
                            Page.LIBRARY -> LibraryScreen(state, library, plays, retroArch.slots::filesOf, { saveButtons.takeIf { _ -> transfer.supports(it) } }, actions::pickFolder, actions::rescan, ::play, ::openFolder)
                            Page.KEYS -> KeysScreen()
                            Page.SETTINGS -> SettingsScreen(
                                state.folders, appearance, feedOn, VERSION, actions::pickFolder,
                                onRemoveFolder = { actions.useFolders(state.folders - it) },
                                onAppearance = { appearance = it; data.appearance = it }, onFeed = ::turnFeed,
                                onOpenSaves = { openFolder(data.saves) }, checksDaily = UpdateCheck.OFFICIAL, update = update, onUpdate = { update?.let { Web.browse(it.url) } },
                                playInside = inside, onPlayInside = { inside = it; data.playInside = it },
                                roundFrame = round, onRoundFrame = { data.roundFrame = it; round = it && onWindows; ready = false },
                            )
                        }
                    }
                }
                if (splash) Splash(motion, skipSplash) { splash = false }
            } }
        } }
    }
}

private const val RENDER_API = "skiko.renderApi"

private fun skia(c: java.awt.Component): org.jetbrains.skiko.SkiaLayer? =
    c as? org.jetbrains.skiko.SkiaLayer ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull(::skia)

/** Skia kể: cách vẽ và tên card đồ họa. */
private fun graphicsCard(c: java.awt.Component): String = skia(c)?.renderInfo.orEmpty()

/**
 * Chờ nhịp màn hình mỗi lần vẽ hay không. Lúc chơi thì không chờ: hình đã đến đều theo nhịp của game, chờ thêm thì mỗi hình xếp hàng tới gần một
 * nhịp, bấm phím thấy trễ. Cửa sổ do Windows ghép nên không bị xé hình. Lúc khác phải chờ, không thì hiệu ứng chuyển động vẽ liên tục hết sức máy.
 * Skiko không cho đổi giữa chừng nên sửa thẳng ô nhớ của nó; không sửa được thì như cũ.
 */
internal fun waitForScreen(window: java.awt.Component, on: Boolean) = runCatching {
    val layer = checkNotNull(skia(window))
    val settings = org.jetbrains.skiko.SkiaLayer::class.java.getDeclaredField("properties").apply { isAccessible = true }.get(layer)
    settings.javaClass.getDeclaredField("isVsyncEnabled").apply { isAccessible = true }.setBoolean(settings, on)
}.isSuccess

/** Không có card dùng được thì Skia tự vẽ, hoặc Windows đóng giả card bằng CPU ("Microsoft Basic Render Driver"). */
internal fun isSlow(card: String) = "SOFTWARE" in card || "Basic Render" in card

private fun saveButtons(transfer: SaveTransfer, window: () -> ComposeWindow?, library: () -> List<PcGame>): SaveButtons {
    suspend fun attempt(work: () -> SaveNote): SaveNote = withContext(Dispatchers.IO) {
        try { work() } catch (e: Exception) {
            SaveNote(if (e is SaveTransferException) e.message!! else "Không ghi được tệp: ${e.message}. Save cũ vẫn còn nguyên.", failed = true)
        }
    }
    return SaveButtons(
        export = { game ->
            val chooser = JFileChooser().apply {
                dialogTitle = "Xuất save của ${game.title}"
                selectedFile = File(currentDirectory, SavePack.filename(game.title, game.system.id))
            }
            if (chooser.showSaveDialog(window()) != JFileChooser.APPROVE_OPTION) return@SaveButtons null
            val to = chooser.selectedFile.let { if (it.extension.equals("zip", ignoreCase = true)) it else File(it.path + ".zip") }
            if (to.exists() && JOptionPane.showConfirmDialog(window(), "${to.name} đã có. Ghi đè?", "Xuất save", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return@SaveButtons null
            attempt { transfer.export(game, to); SaveNote("Đã xuất ${to.name}. Chép tệp này sang điện thoại, mở đúng game đó rồi nhập save.", folder = to.absoluteFile.parentFile, folderLabel = "Mở thư mục vừa xuất") }
        },
        import = { game ->
            val chooser = JFileChooser().apply {
                dialogTitle = "Nhập save cho ${game.title}"
                fileFilter = FileNameExtensionFilter("Tệp save", *transfer.extensions(game).toTypedArray())
            }
            if (chooser.showOpenDialog(window()) != JFileChooser.APPROVE_OPTION) return@SaveButtons null
            attempt {
                val done = transfer.import(game, library(), chooser.selectedFile)
                val kept = if (done.backup == null) "" else " Save cũ đã được cất lại; muốn quay về thì nhập tệp trong thư mục sao lưu."
                SaveNote(done.message + kept, folder = done.backup, folderLabel = "Mở thư mục sao lưu")
            }
        },
    )
}

private val onWindows = System.getProperty("os.name").startsWith("Windows")

private fun openFolder(dir: File) { runCatching { Desktop.getDesktop().open(dir) } }

/** jpackage tự đặt; chạy từ Gradle thì không có. */
private val VERSION = System.getProperty("jpackage.app-version") ?: "dev"

/** Ghi lại chỗ và cỡ cửa sổ nửa giây sau lần đổi cuối. Lúc phóng to hay toàn màn hình thì giữ cỡ của cửa sổ thường. */
private suspend fun rememberPlace(state: WindowState, start: WindowPlace, margin: () -> Int, fullscreen: () -> Boolean, save: suspend (WindowPlace) -> Unit) {
    var last = start
    snapshotFlow { Triple(state.placement, state.position, state.size) }.collectLatest { (placement, position, size) ->
        delay(500)
        val now = if (fullscreen()) last else when (placement) {
            WindowPlacement.Floating -> WindowPlace(
                position.x.value.toInt(), position.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt(), maximized = false,
            ).grow(-margin())
            WindowPlacement.Maximized -> last.copy(maximized = true)
            WindowPlacement.Fullscreen -> last
        }
        if (now != last) save(now)
        last = now
    }
}
