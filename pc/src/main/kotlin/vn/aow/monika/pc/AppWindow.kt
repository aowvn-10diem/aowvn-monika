package vn.aow.monika.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Dimension
import java.io.File
import kotlin.system.exitProcess

/** Mở cửa sổ Monika và giữ tới khi người dùng đóng. */
@OptIn(ExperimentalComposeUiApi::class) // WindowDecoration
internal fun runApp() {
    if (System.getProperty(RENDER_API) == null && !Windows.hasGraphicsCard()) System.setProperty(RENDER_API, SOFTWARE) // trước khi có cửa sổ nào
    WindowsSha1.install()
    val motion = Windows.animations()
    application {
        val scope = rememberCoroutineScope()
        val app = remember { AppState(scope).apply { rescan() } } // quét game song song với lúc dựng cửa sổ
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides crashReport(app)) {
            key(app.round) {
                Window(
                    onCloseRequest = { app.finishGame(); exitApplication() }, title = "AowVN Monika", icon = picture("monika_logo.webp"),
                    state = remember { app.newWindowState() }, visible = app.ready || !app.round,
                    decoration = if (app.round) WindowDecoration.Undecorated(0.dp) else WindowDecoration.SystemDefault, transparent = app.round,
                    onPreviewKeyEvent = { app.onPreviewKey(it) }, onKeyEvent = { app.playing?.onKey(it) ?: app.shell.onKey(it) },
                ) {
                    val dark = app.appearance.isDark()
                    WindowSetup(app, window, dark)
                    BackgroundWork(app, window)
                    PlayEffects(app, window)
                    MonikaTheme(dark) {
                        CompositionLocalProvider(LocalSlowGraphics provides app.slowGraphics) {
                            MonikaFrame(app.frame, onArt = app.splash || app.playing != null) { AppContent(app, motion) }
                        }
                    }
                }
            }
        }
    }
}

/** Lỗi không ai đỡ: ghi nhật ký, báo bằng hộp của Windows rồi đóng. Hộp báo lỗi sẵn có của Compose bằng tiếng Anh và cần Swing. */
@OptIn(ExperimentalComposeUiApi::class)
private fun crashReport(app: AppState) = WindowExceptionHandlerFactory {
    WindowExceptionHandler { error ->
        val log = File(app.data.logs, "loi-app.txt")
        runCatching { app.data.logs.mkdirs(); log.writeText(error.stackTraceToString()) }
        error.printStackTrace()
        runCatching { app.finishGame() }
        Dialogs.warn("AowVN Monika", "Monika gặp lỗi và phải đóng. Save của bạn vẫn còn nguyên.\n\nNhật ký: ${log.path}")
        exitProcess(CRASHED)
    }
}

/** Mã thoát khi app gặp lỗi không ai đỡ. */
private const val CRASHED = 3

private fun AppState.onPreviewKey(event: KeyEvent): Boolean {
    if (splash && event.type == KeyEventType.KeyDown) skipSplash = true
    return playing?.onPreviewKey(event) ?: shell.onPreviewKey(event)
}

/** Khung, cỡ nhỏ nhất, màu thanh tiêu đề và chỗ đã nhớ của cửa sổ. */
@Composable
private fun WindowSetup(app: AppState, window: ComposeWindow, dark: Boolean) {
    LaunchedEffect(Unit) {
        if (!app.installFrame(window)) return@LaunchedEffect
        val margin = if (app.round) 2 * FRAME_MARGIN else 0
        // Màn nhỏ hoặc tỉ lệ 200% có thể hẹp hơn mức tối thiểu.
        window.minimumSize = Dimension(minOf(WindowPlace.MIN_WIDTH, app.screens[0].width) + margin, minOf(WindowPlace.MIN_HEIGHT, app.screens[0].height) + margin)
        app.window = window
        withContext(Dispatchers.IO) { app.images.trim() }
    }
    LaunchedEffect(dark) {
        if (app.round) return@LaunchedEffect // tự vẽ cả thanh tiêu đề
        val colors = if (dark) DarkColors else LightColors
        window.background = java.awt.Color(colors.bg.toArgb()) // không chớp trắng khi kéo giãn cửa sổ
        Windows.paintTitleBar(window.windowHandle, colors)
    }
    LaunchedEffect(Unit) {
        rememberPlace(app.windowState, app.place, margin = { if (app.round && app.frame?.flat != true) FRAME_MARGIN else 0 }, fullscreen = { app.frame?.fullscreen == true }) { withContext(Dispatchers.IO) { app.data.window = it } }
    }
}

/** Việc chạy nền suốt lúc app mở: tay cầm, bản mới, ảnh bìa, nhật ký cách vẽ, kho lớp. */
@Composable
private fun BackgroundWork(app: AppState, window: ComposeWindow) {
    LaunchedEffect(Unit) { watchPads({ window.isFocused && app.state.playing == null }, { app.shell.padConnected = it }, app.shell::onPad) }
    LaunchedEffect(Unit) {
        delay(3_000) // cách vẽ chỉ chốt sau khung hình đầu
        app.noteGraphics(window)
    }
    LaunchedEffect(Unit) { app.lookForUpdate() }
    LaunchedEffect(Unit) {
        delay(20_000) // người chơi đã vào tới nơi, máy đang rảnh
        withContext(Dispatchers.IO) { ClassArchive.ofThisApp()?.takeIf { it.isMissing() }?.write() }
    }
    LaunchedEffect(app.shell.page) {
        delay(3_000) // người chơi đã dừng ở trang mới
        if (app.state.playing == null) withContext(Dispatchers.IO) { Windows.giveBackMemory() } // phần của trang vừa rời
    }
    val viewed = app.viewedGame
    val playing = app.state.playing != null
    LaunchedEffect(viewed, playing) { if (!playing) runInterruptible(Dispatchers.IO) { app.retroArch.prepare(viewed, app.state.games) } }
    LaunchedEffect(app.state.games, app.feedOn) { app.covers.resolve(app.state.games, app.feedOn) }
}

/** Việc chỉ làm lúc đang chơi trong khung. */
@Composable
private fun PlayEffects(app: AppState, window: ComposeWindow) {
    val play = app.playing
    val inGame = play != null && play.sheet == null
    val focus = LocalWindowInfo.current
    LaunchedEffect(inGame) { if (System.getProperty("skiko.vsync.enabled") == null) waitForScreen(window, !inGame) }
    LaunchedEffect(play != null) { if (play != null) app.giveBackMemory() }
    LaunchedEffect(play) { if (play != null) snapshotFlow { focus.isWindowFocused }.collectLatest { play.onFocus(it) } }
}

@Composable
private fun BoxScope.AppContent(app: AppState, motion: Boolean) {
    app.playing?.let { play -> return PlayScreen(play, app.frame, fullscreen = app.fullscreen) }
    if (app.packing) Box(Modifier.fillMaxSize().padding(top = LocalTitleBar.current)) {
        PackGate(app.packs, app.data, app.shell, app::play, onPatched = app::reloadFolders) { app.packs = Result.success(emptyList()) }
    } else CompositionLocalProvider(LocalImages provides app.images, LocalCovers provides app.covers) {
        ShellFrame(app.shell) { page -> AppPage(app, page) }
    }
    if (app.splash) Splash(motion, app.skipSplash, remember { sinceOpened() }) { app.splash = false }
}

@Composable
private fun AppPage(app: AppState, page: Page) = when (page) {
    Page.HOME -> HomePage(app.config, app.state, app.plays, app.feed, app.feedOn, turnOnFeed = { app.feedOn = true }, openLibrary = app::openLibrary, play = app::play)
    Page.LIBRARY -> LibraryScreen(app.state, app.library, app.plays, app.retroArch.slots::filesOf, app::saveButtonsOf, app::pickFolder, app::rescan, app::play, ::openFolder, app.engines)
    Page.KEYS -> KeysScreen()
    Page.SETTINGS -> SettingsScreen(
        app.state.folders, app.appearance, app.feedOn, VERSION, app::pickFolder,
        onRemoveFolder = { app.useFolders(app.state.folders - it) }, onAppearance = { app.appearance = it }, onFeed = { app.feedOn = it },
        onOpenSaves = { openFolder(app.data.saves) }, checksDaily = UpdateCheck.OFFICIAL, update = app.update, onUpdate = { app.update?.let { Web.browse(it.url) } },
        playInside = app.playInside, onPlayInside = { app.playInside = it }, quickKeys = app.quickKeys, onQuickKeys = { app.quickKeys = it }, roundFrame = app.round, onRoundFrame = app::changeFrame,
    )
}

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
