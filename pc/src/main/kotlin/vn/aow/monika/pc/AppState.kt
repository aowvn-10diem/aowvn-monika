package vn.aow.monika.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.library.BoxArts
import java.awt.EventQueue
import java.io.File

/** Những gì Monika đang giữ khi chạy: các phần làm việc nối với nhau và trạng thái đang hiện. Các hàm vẽ ở AppWindow.kt chỉ đọc và gọi vào đây. */
internal class AppState(private val scope: CoroutineScope, val data: PcData = PcData()) : ShellActions {
    val config = PcCatalog.config
    val shell = Shell(this)
    val library = LibraryView()
    val plays = PlayLog(data)
    val retroArch = RetroArch(data = data, onSession = { session -> EventQueue.invokeLater { playing = session?.let { PlayControl(it, data, this) } } })
    private val transfer = SaveTransfer(data, retroArch)
    private val saveButtons = saveButtons(transfer, { window }) { state.games }

    // Ảnh bìa có nhiều nguồn: nguồn đầu hỏng thì thử nguồn kế theo config.
    val images = Images(File(data.cache, "anh")) { url ->
        val urls = BoxArts.alternatives(config.boxArt.imageSources, url) ?: listOf(url)
        urls.dropLast(1).firstNotNullOfOrNull { runCatching { Images.fetch(it) }.getOrNull() } ?: Images.fetch(urls.last())
    }
    val feed = HomeFeed(Feed(config.feed.url, data.cache), scope, onError = { File(data.logs, "bai-viet.txt").writeText("$it\n") })
    val covers = Covers(File(data.dir, "anh-bia.json"), BoxArts(Covers.web, File(data.cache, "ten-anh-bia"), { config.boxArt }), config.systems, posts = Feed(config.feed.url, data.cache)::index)

    val screens = WindowPlace.screens()
    val place = WindowPlace.fit(data.window, screens)

    /** Ván đang chơi trong khung; đặt từ luồng mở game, Compose đọc được ngay. */
    var playing by mutableStateOf<PlayControl?>(null)
        private set
    var state by mutableStateOf(LibraryState(folders = data.gameDirs.map { it.path }))
        private set
    var update by mutableStateOf<PcAppInfo?>(null)
        private set

    /** Cửa sổ tự vẽ góc bo; người dùng tắt được trong Cài đặt, và tự về khung gốc khi máy không cho dựng. */
    var round by mutableStateOf(onWindows && data.roundFrame)
        private set
    var frame by mutableStateOf<WindowFrame?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var window by mutableStateOf<ComposeWindow?>(null)
    var slowGraphics by mutableStateOf(System.getProperty(RENDER_API) == SOFTWARE)

    /** Máy vẽ bằng CPU thì thôi tranh động: ảnh của nó đã hiện suốt lúc máy Java khởi động, vẽ lại trong cửa sổ bắt chờ thêm gần nửa giây. */
    var splash by mutableStateOf(!slowGraphics)
    var skipSplash by mutableStateOf(false)

    /** Monika Pack: cạnh app có gói thì mở thẳng màn ghép, tới khi ghép xong hoặc người chơi đóng. */
    var packs by mutableStateOf(runCatching { PcPack.loadAll(PcPack.appDir()).takeUnless { all -> all.all { it.isDone(data) } }.orEmpty() })
    val packing get() = packs.getOrNull()?.isNotEmpty() != false

    private var shownAppearance by mutableStateOf(data.appearance)
    var appearance
        get() = shownAppearance
        set(value) { shownAppearance = value; data.appearance = value }

    private var shownFeed by mutableStateOf(data.feedOn(config.feed.enabled))
    var feedOn
        get() = shownFeed
        set(value) { shownFeed = value; data.feedChoice = value }

    private var shownInside by mutableStateOf(data.playInside)
    var playInside
        get() = shownInside
        set(value) { shownInside = value; data.playInside = value }

    private var shownQuick by mutableStateOf(data.quickKeys)
    var quickKeys
        get() = shownQuick
        set(value) { shownQuick = value; data.quickKeys = value }

    fun changeFrame(wantRound: Boolean) {
        data.roundFrame = wantRound
        round = wantRound && onWindows
        ready = false
    }

    /** Dựng khung trước khi cửa sổ hiện, để không lóe lên cửa sổ không khung. @return false là phải dùng khung của Windows, cửa sổ sẽ dựng lại. */
    fun installFrame(target: ComposeWindow): Boolean {
        frame = if (round) WindowFrame.install(target) else null
        if (round && frame == null) { round = false; return false }
        if (round) ready = true
        return true
    }

    var windowState = newWindowState()
        private set

    fun newWindowState(): WindowState {
        val place = WindowPlace.fit(data.window, screens)
        val outer = if (round) place.grow(FRAME_MARGIN) else place
        return WindowState(
            placement = if (place.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = WindowPosition(outer.x.dp, outer.y.dp), size = DpSize(outer.width.dp, outer.height.dp),
        ).also { windowState = it }
    }

    override fun pickFolder() {
        if (state.playing != null) return
        val picked = Dialogs.folder("Chọn thư mục chứa game", state.folders.lastOrNull()?.let(::File), window) ?: return
        useFolders(state.folders + picked.absolutePath)
    }

    fun useFolders(folders: List<String>) {
        val kept = folders.distinct()
        data.gameDirs = kept.map(::File)
        state = state.copy(folders = kept, games = if (kept.isEmpty()) emptyList() else state.games, scanning = false)
        rescan()
    }

    /** Màn ghép gói vừa thêm thư mục game mới. */
    fun reloadFolders() {
        state = state.copy(folders = data.gameDirs.map { it.path })
        rescan()
    }

    override fun rescan() {
        val folders = state.folders
        if (folders.isEmpty() || state.scanning || state.playing != null) return
        state = state.copy(scanning = true, error = null)
        val scan = scope.async(Dispatchers.IO) { GameScanner.scan(folders.map(::File)) } // chạy ngay, kể cả khi luồng giao diện còn bận dựng cửa sổ
        scope.launch {
            val games = scan.await()
            // Người dùng có thể đã đổi thư mục trong lúc quét.
            if (state.folders == folders) state = state.copy(games = games, scanning = false)
        }
    }

    val fullscreen get() = frame?.fullscreen ?: (windowState.placement == WindowPlacement.Fullscreen)
    private var beforeFullscreen = WindowPlacement.Floating

    override fun toggleFullscreen() {
        if (leaveFullscreen()) return
        frame?.let { it.toggleFullscreen(true); return }
        beforeFullscreen = windowState.placement
        windowState.placement = WindowPlacement.Fullscreen
    }

    override fun leaveFullscreen(): Boolean {
        if (!fullscreen) return false
        frame?.toggleFullscreen(false) ?: run { windowState.placement = beforeFullscreen }
        return true
    }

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

    /** Game đang mở trang riêng trong Thư viện. */
    val viewedGame get() = library.open?.takeIf { shell.page == Page.LIBRARY }?.let { path -> state.games.find { it.file.path == path } }

    val engines = EngineChoice({ retroArch.engineOf(it, state.games) }, { game, engine -> retroArch.chooseEngine(game, state.games, engine) })

    fun saveButtonsOf(game: PcGame) = saveButtons.takeIf { transfer.supports(game) }

    fun openLibrary(game: PcGame?) {
        library.open = game?.file?.path
        shell.page = Page.LIBRARY
    }

    /** Đang chơi thì trang chủ, Thư viện và ảnh bìa không cần nữa: trả chỗ đó lại cho máy. */
    suspend fun giveBackMemory() {
        images.clear()
        delay(AFTER_LEAVING_LIBRARY)
        Windows.giveBackMemory()
    }

    suspend fun lookForUpdate() {
        update = withContext(Dispatchers.IO) { runCatching { UpdateCheck(data.dir).find() }.getOrNull() }
        shell.newVersion = update?.latestVersionName
    }

    /** Ghi cách vẽ và tên card vào nhật ký, để biết máy của người báo lỗi vẽ bằng gì. */
    suspend fun noteGraphics(target: ComposeWindow) {
        val card = graphicsCard(target)
        slowGraphics = isSlow(card)
        val how = "Vẽ bằng ${target.renderApi}${if (slowGraphics) " (bằng CPU)" else ""}, ${card.lines().joinToString("; ") { it.trim() }}, khung ${if (frame == null) "của Windows" else "tự vẽ"}, ${System.getProperty("os.name")} ${System.getProperty("os.version")}\n"
        withContext(Dispatchers.IO) { runCatching { File(data.logs, "cua-so.txt").writeText(how) } }
    }

    /** Game đang chạy phải kịp ghi save rồi mới tắt Monika. */
    fun finishGame() {
        playing?.session?.quitAndWait(6_000)
        retroArch.forgetPrepared()
    }

    private companion object {
        /** Trang chủ, Thư viện đã gỡ khỏi màn hình và game đã chạy. */
        const val AFTER_LEAVING_LIBRARY = 1_500L
    }
}

private val onWindows = System.getProperty("os.name").startsWith("Windows")
