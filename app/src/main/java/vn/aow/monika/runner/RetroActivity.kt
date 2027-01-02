package vn.aow.monika.runner

import vn.aow.monika.achievements.InGameAchievementsSheet
import vn.aow.monika.translate.TranslateResultSheet
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vn.aow.monika.AppGraph
import androidx.compose.foundation.layout.fillMaxSize
import vn.aow.monika.cheats.CheatController
import vn.aow.monika.cheats.CheatSheet
import vn.aow.monika.cheats.LibretroCheats
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.ui.theme.MonikaTheme
import java.io.File

/**
 * Màn chơi game giả lập: toàn màn hình, không có menu app.
 * - Máy dọc: game nằm trên (đúng tỉ lệ hệ máy), tay cầm ở vùng ngón cái bên dưới → phím không che game.
 * - Máy ngang: game giữa màn hình, tay cầm nổi hai bên.
 * - Menu nhanh (…): lưu/tải trạng thái 1 chạm, tăng tốc 2x, chỉnh độ mờ phím.
 */
class RetroActivity : ComponentActivity() {
    private var retroView: GLRetroView? = null
    /** Khung game đã gắn vào màn từ đầu; [retroView] chỉ có giá trị khi dữ liệu đã đủ và lõi bắt đầu nạp. */
    private var gameFrame: GLRetroView? = null
    private var saveTransferLease: java.io.Closeable? = null
    private lateinit var sramFile: File
    /** #714: có tệp .srm nhưng đọc không được → báo người chơi sau khi game đã lên khung hình đầu. */
    private var sramWarning = false
    private val sramSink by lazy { SramFile(sramFile) }
    private lateinit var stateFile: File
    private lateinit var root: FrameLayout
    private lateinit var skinFrame: SkinFrame
    private val ui = InGameState()
    private var ready by mutableStateOf(false)
    private lateinit var startup: StartupState
    private var loading: View? = null
    private var failureHandled = false
    /** Game đã vẽ hình đầu (ghi từ luồng vẽ): màn chờ dựng sau lúc này chỉ che mất hình. */
    @Volatile private var pictureShown = false
    /** Mốc đo: lúc màn chơi được dựng và thời gian phần đồng bộ của `onCreate`. */
    private var createdAt = 0L
    private var activityMs = 0L
    private lateinit var cheats: CheatController

    // RetroAchievements: raWanted = đã cấu hình hardcore; raActive = game đã nhận diện + hardcore → khóa nạp state/cheat.
    private var raWanted = false
    private var raActive = false
    private var raLoaded by mutableStateOf(false)
    private var raSheet by mutableStateOf<vn.aow.monika.achievements.InGameSummary?>(null)
    private var raSheetOpen by mutableStateOf(false)
    private val raListener = object : com.swordfish.libretrodroid.RetroAchievements.Listener {
        override fun onUnlocked(id: Int, title: String, description: String, badgeUrl: String, points: Int) {
            showToast("🏆 Đã mở: $title (+$points điểm)", 3500)
        }

        override fun onState(state: com.swordfish.libretrodroid.RetroAchievements.State, message: String?) {
            when (state) {
                com.swordfish.libretrodroid.RetroAchievements.State.GAME_LOADED -> { raActive = raWanted; raLoaded = true; showToast("Thành tựu: ${message ?: "đã sẵn sàng"}", 2600) }
                com.swordfish.libretrodroid.RetroAchievements.State.LOGIN_FAILED -> showToast("Thành tựu: đăng nhập lỗi (${message ?: "?"}). Vào Thành tựu để bật lại.", 4000)
                com.swordfish.libretrodroid.RetroAchievements.State.GAME_NOT_FOUND -> showToast("Game này chưa có thành tựu trên RetroAchievements", 2600)
                else -> message?.let { showToast(it, 3000) }
            }
        }
    }
    private val cheatPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) cheats.importFile(u) }
    private var aspect = 4f / 3f
    /** Bố cục tay cầm của game đang chạy (NDS → khung to hết chiều rộng + tiêu đề tự ẩn, V78). */
    private var padLayout = PadLayout.GBA
    // V160: bố cục + độ mờ tay cầm ảo lấy từ config `cores.<id>.screen` (không hard-code).
    private var overlayPad = false
    /** 3DS: lõi đang để hai màn xếp chồng (bố cục mặc định) → xoay ngang có chỗ cho tay cầm hai bên. */
    private var stackedScreens = true
    private val screenLayoutSwitch = ScreenLayoutSwitch()

    /** Kiểu hiển thị (lõi có khai báo `display` trong config): bộ lọc + co giãn số nguyên + lưới LCD + tùy chọn lõi. */
    private var core = ""
    private var display: vn.aow.monika.config.CoreDisplay? = null
    private var styleKey: String? = null
    private var style: vn.aow.monika.config.DisplayStyle? = null
    private var gridView: LcdGridView? = null
    /** Bội số nguyên đang dùng cho khung game (0 = lấp đầy kiểu thường). */
    private var intScale = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        createdAt = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        // t0 của phép đo pause (#350/#318, docs/loi/melondsds-anr-1313.md §5.2) đăng ký ở onStart —
        // xem pauseOriginGate: onCreate ném giữa đường thì onDestroy không chạy, đăng ký ở đây sẽ rò rỉ.
        setUpWindow()
        clock = PlayClock(intent.getStringExtra(PlayClock.EXTRA_KEY))
        val run = GameRun.from(intent) ?: return finish()
        if (!lockSaves()) return
        // Ghi "phiên chơi" để nếu lõi native sập thì lần mở Monika kế tiếp có đủ thông tin lập báo cáo (xem Diagnostics).
        Diagnostics.begin(this, "libretro", run.coreId, AppGraph.cores.info(run.coreId), run.game.name, run.systemName)
        // #714: lỗi Java lúc dựng giao diện trước đây vẫn mang bước "start" nên báo cáo không nói được
        // chết ở đâu. Đặt bước ngay sau `begin` để mọi exception từ đây tới lúc chuẩn bị lõi đều đọc được.
        Diagnostics.stage(this, "retro:dung-giao-dien")
        padLayout = run.layout
        loadScreenPrefs(run.coreId)
        locateSaves(run)
        val progress = StartupProgress(SystemClock::elapsedRealtime) { message -> Diagnostics.crumb(this, "libretro-startup", message) }
        startup = StartupState(progress)
        // Kiểm tệp, kiểm lõi, đọc save… chạy ở luồng nền ngay từ đây, song song với lúc dựng giao diện và chỗ vẽ.
        val data = GLRetroViewData(this).apply { initializeOnGlThread = true; startLater = true }
        val prepared = lifecycleScope.async(Dispatchers.IO) { prepare(run, data) }
        // Tệp nhỏ thì lõi đọc hết vào RAM: đọc trước song song để lúc đó khỏi chờ đĩa.
        if (run.game.length() <= START_READAHEAD) lifecycleScope.launch(Dispatchers.IO) { runCatching { GamePreload.readahead(run.game) } } // diag: bỏ qua lỗi đọc trước, lõi đọc lại và tự báo lỗi
        activityMs = SystemClock.elapsedRealtime() - createdAt
        buildRoot(run)
        attachFrame(data)
        Diagnostics.stage(this, "retro:chuan-bi-loi") // #714: lỗi Java của đoạn chuẩn bị/tải lõi báo đúng bước này
        lifecycleScope.launch {
            // Game lên hình nhanh thì người chơi không thấy màn chờ; chỉ dựng nó khi phải chờ thật.
            delay(LOADING_DELAY_MS)
            if (!pictureShown) {
                showLoading(run)
                addOverlay(run) // lõi nạp lâu: vẫn có nút menu để thoát
            }
            if (startup.progress.awaitSoftTimeout() && !loadingGone) {
                startup.slow = true
                Diagnostics.crumb(this@RetroActivity, "libretro-startup", "soft-timeout\n" + startup.progress.describe())
            }
        }
        lifecycleScope.launch {
            when (val result = prepared.await()) {
                is Prepared.Ready -> openGame(run)
                is Prepared.Blocked -> showBlock(run, result.why)
                is Prepared.CoreMissing -> {
                    startup.progress.finish()
                    startup.text = AppGraph.cores.failureText(result.error) // V212: câu theo từng bản; bản Play không khuyên kiểm tra mạng
                    Diagnostics.stage(this@RetroActivity, "core-download-failed")
                    showLoading(run)
                    addOverlay(run)
                }
            }
        }
    }

    /** Toàn màn hình, giữ sáng, vẽ tràn cả vùng camera. */
    private fun setUpWindow() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Máy có hỗ trợ: giữ xung CPU/GPU ổn định khi chơi lâu (đỡ nóng rồi tụt xung đột ngột). Máy không hỗ trợ thì bỏ qua.
        runCatching { if (android.os.Build.VERSION.SDK_INT >= 24) window.setSustainedPerformanceMode(true) }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Cho game vẽ tràn cả vùng camera (máy ngang đỡ viền đen); phần giao diện tự né bằng insets.
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Giữ kho save cho riêng lượt chơi này; kho đang bận (chuyển save) thì báo rồi đóng. */
    private fun lockSaves(): Boolean {
        try {
            saveTransferLease = vn.aow.monika.library.GameSaveGate.acquire(filesDir)
        } catch (error: java.io.IOException) {
            if (error !is vn.aow.monika.library.SaveTransferException) Diagnostics.recordHandled(this,
                "app:save-lock", "Không mở được kho save", java.io.IOException(error.javaClass.simpleName))
            android.widget.Toast.makeText(this, "Kho save đang bận hoặc chưa mở được. Hãy thử lại sau khi chuyển save xong.", android.widget.Toast.LENGTH_LONG).show()
            finish()
            return false
        }
        return true
    }

    /** Kiểu hiển thị, độ mờ và chỗ đặt phím: lựa chọn của người chơi trước, rồi tới config. */
    private fun loadScreenPrefs(coreId: String) {
        // V160: bố cục + độ trong suốt tay cầm ảo lấy từ config (không hard-code).
        overlayPad = AppGraph.config.current.cores[coreId]?.screen?.overlayPad == true
        aspect = AppGraph.config.current.cores[coreId]?.aspectRatio ?: DEFAULT_ASPECT[coreId] ?: 4f / 3f
        val prefs = AppGraph.prefs
        core = coreId
        display = AppGraph.config.current.cores[coreId]?.display
        // EXTRA_DISPLAY chỉ để CI/gỡ lỗi ép kiểu khi chụp ảnh; bình thường dùng lựa chọn đã lưu của người chơi.
        DisplayStyles.resolve(display, intent.getStringExtra(EXTRA_DISPLAY) ?: prefs.displayStyle(coreId))?.let { (k, st) ->
            styleKey = k; style = st
            ui.styleLabel = st.label.takeIf { (display?.styles?.size ?: 0) > 1 }
        }
        ui.opacity = prefs.savedPadOpacity()
            ?: AppGraph.config.current.cores[coreId]?.screen?.padOpacity?.takeIf { it > 0f && overlayPad }
            ?: prefs.padOpacity
        ui.scale = prefs.padScale
        ui.dpadOffset = prefs.padOffset("dpad").let { (x, y) -> androidx.compose.ui.geometry.Offset(x, y) }
        ui.faceOffset = prefs.padOffset("face").let { (x, y) -> androidx.compose.ui.geometry.Offset(x, y) }
        ui.setPadManualHidden(prefs.padHidden) // V162: nhớ lựa chọn ẩn/hiện phím ảo
    }

    private fun locateSaves(run: GameRun) {
        val key = "${run.game.nameWithoutExtension}-${run.game.path.hashCode()}"
        // Cheat chung của Monika: nhận diện game theo tên → tự thêm mã từ kho libretro-database (mặc định tắt).
        cheats = CheatController(this, key, run.systemId, listOf(run.title, run.game.nameWithoutExtension),
            LibretroCheats(run.coreId, { retroView }, onTooLong = { showToast("$it mã cheat quá dài nên chưa bật được", 3000) }))
        // Lõi melondsds lưu riêng (không dùng lẫn file save/state của lõi cũ như desmume): định dạng không đảm bảo giống nhau,
        // ghi đè nhầm có thể làm mất tiến trình. Đổi lại lõi cũ thì save cũ vẫn còn nguyên.
        val profile = AppGraph.config.current.saveTransfer.systems[run.systemId]
        sramFile = vn.aow.monika.library.GameSavePaths.ram(filesDir, run.game.path, run.coreId, profile)
        stateFile = vn.aow.monika.library.GameSavePaths.state(filesDir, run.game.path, run.coreId, profile)
        sramFile.parentFile!!.mkdirs()
        stateFile.parentFile!!.mkdirs()
        refreshSlots()
    }

    private sealed interface Prepared {
        data object Ready : Prepared
        class Blocked(val why: StartBlock) : Prepared
        class CoreMissing(val error: Throwable) : Prepared
    }

    /** Mọi việc đọc đĩa trước khi dựng khung game. Chạy ở luồng IO, không đụng giao diện và không ghi `Diagnostics.stage`. */
    private suspend fun prepare(run: GameRun, data: GLRetroViewData): Prepared {
        val saveDir = sramFile.parentFile!!
        StartChecks.first(run.coreId, run.game, saveDir, { discFolderLabel(run.game.path) }) { tag, text -> Diagnostics.crumb(this, tag, text) }
            ?.let { return Prepared.Blocked(it) }
        // V112: tải/chuẩn bị lõi là bước mở game → lỗi thật để lại op-fail; mất mạng chỉ ghi vệt.
        // V212: lỗi tự khai là chuyện thường ([vn.aow.monika.diag.KnownFailure], vd. hủy tải lõi bản Play) cũng chỉ ghi vệt.
        val core = Diagnostics.opSuspend(this, Diagnostics.Op.OPEN_GAME, expected = Diagnostics::isOffline) {
            step("tai-loi:${run.coreId}")
            AppGraph.cores.ensureCore(run.coreId, onProgress = { updateStartup(it.stage, it.text) })
        }.getOrElse { return Prepared.CoreMissing(it) }
        // citra không khai `systemFiles` nên app không tải hộ `shared_font.bin`; lõi vẫn nạp game
        // (tự tạo thư mục `sysdata` rỗng) → KHÔNG chặn, chỉ để lại một vệt đọc được khi lập báo cáo.
        CoreSystemFiles.crumb(run.coreId, filesDir, AppGraph.cores.systemDir(), saveDir, CoreOptions.locked(run.coreId)[CitraSaveDir.SAVE_PATH_OPTION])
            ?.let { Diagnostics.crumb(this, "core-sysdata", it) }
        updateStartup("game-prepare", "Đang chuẩn bị ROM: ${megabytes(run.game.length())}")
        // Nạp file lõi ngay ở luồng này trong lúc khung game còn đang dựng; luồng vẽ dùng lại phần đã nạp.
        lifecycleScope.launch(Dispatchers.IO) {
            com.swordfish.libretrodroid.LibretroDroid.preloadCore(core.absolutePath)
            GamePreload.rememberCore(this@RetroActivity, core)
        }
        fillData(data, run, core)
        return Prepared.Ready
    }

    private fun fillData(data: GLRetroViewData, run: GameRun, core: File) {
        val tier = EmuTier.detect(this, AppGraph.prefs.emuPerf)
        data.apply {
            startupListener = com.swordfish.libretrodroid.LibretroDroid.StartupListener { stage ->
                val message = when (stage) {
                    "core-init" -> "Lõi đang khởi tạo (retro_init)…"
                    "rom-read" -> "Đang nạp ROM: ${megabytes(run.game.length())}"
                    "core-load-game" -> "Lõi đang khởi tạo game (retro_load_game) · ROM ${megabytes(run.game.length())}"
                    "core-after-load" -> "Đang chuẩn bị âm thanh và thành tựu…"
                    "core-video" -> "Đang khởi tạo hình ảnh…"
                    "picture" -> { pictureShown = true; root.post { onPicture(run) }; "Game đã lên hình" }
                    else -> "Đang chờ khung hình đầu tiên…"
                }
                updateStartup(stage, message)
            }
            coreFilePath = core.absolutePath
            gameFilePath = run.game.path
            // Thành tựu RetroAchievements: chỉ khi đã bật trong game + hệ máy hỗ trợ (xem achievements/RaInGame).
            achievements = vn.aow.monika.achievements.RaInGame.config(
                run.systemId, run.game, AppGraph.ra.hardcore, raListener,
            )?.also { raWanted = AppGraph.ra.hardcore }
            systemDirectory = AppGraph.cores.systemDir().absolutePath
            savesDirectory = sramFile.parentFile!!.absolutePath
            // #714 (phòng ngừa): đọc .srm lỗi (mất quyền, đang bị ghi, tệp bị thay bằng thư mục) trước đây
            // ném ra coroutine không có CoroutineExceptionHandler → báo cáo `java`, giết tiến trình lúc mở game.
            // Giờ lỗi thành vệt chẩn đoán + vào game với bộ nhớ save trống, không chặn người chơi.
            when (val sram = SramLoad.read(sramFile)) {
                is SramLoad.Outcome.Loaded -> {
                    saveRAMState = sram.bytes
                    sramSink.loaded(sram.bytes)
                    // Lõi từ chối tệp (dài hơn SRAM của lõi) = save trống như không đọc được: giữ tệp cũ khi ghi.
                    onSaveRamRejected = {
                        Diagnostics.crumb(this@RetroActivity, "sram-read", "bước=nap-sram · lõi từ chối ${sram.bytes.size} byte")
                        sramWarning = true
                        sramSink.unread = true
                    }
                }
                SramLoad.Outcome.Absent -> Unit
                is SramLoad.Outcome.Unreadable -> {
                    Diagnostics.crumb(this@RetroActivity, "sram-read", "bước=doc-sram · " + sram.reason)
                    sramWarning = true
                    sramSink.unread = true
                }
            }
            // Bộ lọc hình + âm thanh độ trễ thấp theo config (hệ điểm ảnh dùng "sharp" cho nét, không nhòe).
            shader = shaderFor(style?.shader ?: AppGraph.config.current.cores[run.coreId]?.shader)
            val def = AppGraph.config.current.cores[run.coreId]
            // Máy yếu luôn dùng bộ đệm âm thanh thường (đỡ rè khi CPU chưa kịp); máy khác theo config của lõi.
            preferLowLatencyAudio = (def?.lowLatencyAudio ?: true) && tier != EmuTier.LITE
            skipDuplicateFrames = true // Không vẽ lại khung giống hệt khung trước (tiết kiệm GPU/pin).
            // Mặc định config → đè bằng bộ theo sức máy (lite/full) → đè bằng lựa chọn của người chơi (CoreOptions.initial).
            val tierOptions = def?.perf?.get(tier.key).orEmpty()
            // Thứ tự đè: config → bộ theo sức máy → kiểu hiển thị → lựa chọn tay của người chơi (CoreOptions.initial).
            val options = CoreOptions.initial(this@RetroActivity, run.coreId, def?.options.orEmpty() + tierOptions + CitraShaderGuard.defaults(this@RetroActivity, run.coreId) + style?.options.orEmpty())
            stackedScreens = GripFrame.isStacked(options[GripFrame.N3DS_LAYOUT_OPTION])
            variables = options
                .map { (k, v) -> Variable(k, v) }.toTypedArray()
        }
    }

    /** Gắn khung game (còn đen) ngay lúc dựng màn, để Android tạo chỗ vẽ trong lúc lõi và save đang được chuẩn bị. */
    private fun attachFrame(data: GLRetroViewData) {
        val view = GLRetroView(this, data)
        root.addView(view, 0, skinnedParams().also(::reportGameBottom)) // Dưới màn chờ; màn chờ bỏ đi khi có khung hình đầu.
        gameFrame = view
        // Lưới LCD nằm ngay trên khung game, dưới màn chờ và lớp giao diện.
        gridView = LcdGridView(this).also { root.addView(it, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
    }

    /** Lõi đã sẵn sàng: cho khung game nạp lõi. Lớp phím và menu thêm sau hình đầu ([onPicture]). */
    private fun openGame(run: GameRun) {
        val view = gameFrame ?: return
        Diagnostics.coreInfo(this, AppGraph.cores.info(run.coreId))
        Diagnostics.stage(this, "core-ready")
        updateStartup("surface-wait", "Đang chuẩn bị khung game…")
        Diagnostics.stage(this, "loading-game") // lõi nạp file game ngay sau dòng này — chết ở đây = lõi hoặc file game hỏng
        // Cầu nối chẩn đoán (t1–t3) đã gán sink trong onStart (pauseOriginGate); t0 cũng ở đó.
        lifecycle.addObserver(view)
        retroView = view
        applyScreenLayout(resources.configuration.orientation)
        applyLayout()
        Diagnostics.stage(this, "view-created")
        watchGame(run, view)
        view.start() // sau cùng: tùy chọn lõi ở trên phải tới trước khi lõi được dựng
    }

    /** Khung hình đầu, lỗi lõi, mã cheat, nhịp lưu save trong lúc chơi. */
    private fun watchGame(run: GameRun, view: GLRetroView) {
        lifecycleScope.launch {
            // #714 (phòng ngừa): tự tìm/tải mã cheat là việc phụ; lỗi Java ở đây (mạng, đệm .cht hỏng)
            // trước đây thoát ra coroutine không có CoroutineExceptionHandler → giết tiến trình. Lỗi = vào game không mã.
            // diag: bỏ qua lỗi tìm mã cheat tại đây — việc phụ, ghi vệt "cheat-prepare" ngay dưới rồi vào game không mã.
            val added = runCatching { cheats.prepare() }.getOrElse { error ->
                Diagnostics.crumb(this@RetroActivity, "cheat-prepare", "bước=tu-tim-ma · " + error.javaClass.simpleName + ": " + error.message.orEmpty().take(120))
                false
            }
            if (added) showToast("Đã tìm thấy mã cheat cho game này (Menu → Mã cheat)", 2800)
        }
        lifecycleScope.launch { while (true) { delay(15_000); Diagnostics.heartbeat(this@RetroActivity) } }
        lifecycleScope.launch {
            var wait = SramPacing.BASE_MS
            while (true) {
                delay(wait)
                wait = autoSaveSram(view, wait) ?: break
            }
        }
        lifecycleScope.launch {
            view.getGLRetroEvents().collect { e ->
                if (e is GLRetroView.GLRetroEvents.FrameRendered && !firstFrame) {
                    firstFrame = true
                    ready = true
                    hintPadMenu()
                    view.queueEvent { vn.aow.monika.diag.GameEnvironment.cacheGl(this@RetroActivity) }
                    Diagnostics.stage(this@RetroActivity, "first-frame")
                    // Lõi đã nạp game → áp các mã đang bật (hardcore: không áp cheat). Mã đọc từ đĩa ở luồng khác nên phải chờ đọc xong.
                    if (!raWanted) lifecycleScope.launch { cheats.loaded.await(); cheats.applyAll() }
                }
                if (e is GLRetroView.GLRetroEvents.FrameRendered) {
                    dismissLoading()
                    if (sramWarning) {
                        sramWarning = false
                        showToast("Không đọc được tệp lưu cũ — game đang chạy với bộ nhớ save trống", 4000)
                    }
                }
            }
        }
        lifecycleScope.launch {
            view.getGLRetroErrors().collect { code ->
                Diagnostics.stage(this@RetroActivity, "core-error-$code")
                android.util.Log.w(LOG_TAG, "error code=$code core=${run.coreId}")
                // Báo cáo phải trả lời được "vì sao": mã + nghĩa, lõi, hệ suy từ đuôi ROM, bước đang chạy.
                // Trước bản này báo cáo chỉ có câu "lõi báo lỗi mã N" nên không ai đọc được nguyên nhân.
                val diag = CoreLoadError.diagnose(coreErrorFacts(code, run.coreId, run.game.path, startup.progress.stage()))
                // Vệt chỉ giữ 200 ký tự/dòng → ghi bản tóm tắt; khối đầy đủ đi vào detail của báo cáo.
                Diagnostics.crumb(this@RetroActivity, "core-error", diag.summary)
                // Lỗi khi nạp game: ghi thẳng lên màn chờ (không chỉ thông báo nhanh) để người chơi biết vì sao không vào được.
                if (!loadingGone) startup.text = diag.text
                showToast(diag.short, 4000)
                onCoreFailure(run, "lõi báo lỗi mã $code: ${diag.cause}",
                    "error code=$code core=${run.coreId}\n" + diag.report, biosReset = diag.resetBiosMode)
            }
        }
    }

    private fun updateStartup(stage: String, text: String) {
        startup.progress.update(stage, text)
        lifecycleScope.launch { if (!loadingGone) startup.text = startup.progress.text() }
    }

    private fun buildRoot(run: GameRun) {
        root = FrameLayout(this)
        skinFrame = SkinFrame(root, ui, run.layout)
        setContentView(root)
        // Ẩn/hiện phím (người chơi bấm, cắm/rút tay cầm) thì tính lại khung game: ngang không còn tay cầm thì game phủ màn.
        // Giao diện tay cầm đổi (nạp xong, đang chỉnh) cũng vậy.
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { ui.padVisible to ui.skin }.collect { applyLayout() } }
        lifecycleScope.launch { ui.skin = withContext(Dispatchers.IO) { vn.aow.monika.skin.PadSkinStore.of(this@RetroActivity).loadActive(run.layout.skinKey) } }
        // Cỡ cửa sổ thật chỉ biết sau khi bày xong (và đổi khi xoay máy) → tính lại khung đặt theo tỉ lệ màn.
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) root.post { applyLayout() } }
        // Biết vùng camera/cutout rồi mới đặt lại vị trí khung game.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            applyLayout()
            androidx.core.view.ViewCompat.onApplyWindowInsets(v, insets)
        }
        // Menu mở bằng cách nào cũng nhả nút đang giữ trong game.
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { menuActive }.collect { if (it) releasePad() } }
    }

    /** Màn chờ: nằm trên khung game, dưới lớp phím và menu. */
    private fun showLoading(run: GameRun) {
        if (loadingGone || loading != null) return
        val view = ComposeView(this).apply {
            setContent { MonikaTheme {
                RetroStartup(run.title, startup.text, startup.slow, halted = startup.halted, onCopy = {
                    val detail = "Lõi: ${run.coreId}\nROM: ${megabytes(run.game.length())}\n" +
                        AppGraph.cores.info(run.coreId) + "\n" + startup.progress.describe()
                    val text = Diagnostics.startupInfo(this@RetroActivity, detail)
                    val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Chẩn đoán khởi động", text))
                    showToast("Đã sao chép chẩn đoán")
                }, fallback = startup.fallback, onFallback = { startup.onFallback() })
            } }
        }
        loading = view
        android.util.Log.i(LOG_TAG, "loading-shown") // hình game bị che tới khi có dòng loading-dismissed
        root.addView(view, uiView?.let(root::indexOfChild) ?: -1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Gỡ màn chờ đúng một lần, ở khung hình đầu của game. */
    private fun dismissLoading() {
        if (loadingGone) return
        loadingGone = true
        startup.progress.finish()
        android.util.Log.i(LOG_TAG, "loading-dismissed core=$core") // CI (scripts/ci-emulator-games.sh) đọc dòng này để biết game đã lên hình
        // Từng chặng mở game, tính bằng ms; scripts/do-mo-game.py đọc dòng này.
        val processMs = if (GameWarmService.ran) 0 else createdAt - android.os.Process.getStartElapsedRealtime()
        android.util.Log.i(LOG_TAG, "startup process=${processMs}ms activity=${activityMs}ms " + startup.progress.describe().replace('\n', ' '))
        loading?.let(root::removeView)
        loading = null
    }

    private fun showBlock(run: GameRun, why: StartBlock) {
        clock?.failed()
        startup.halt(why.message, "Quay lại") { finish() }
        Diagnostics.stage(this, why.stage)
        why.save?.let { problem ->
            val report = Diagnostics.recordHandled(this, "app:save", "3DS không ghi được thư mục save: ${problem.code}", problem.cause)
            val cr = AppGraph.config.current.crash
            Diagnostics.autoSend(this, AppGraph.http, report, cr.endpoint, cr.autoSend, AppGraph.prefs.autoSendCrash)
        }
        showLoading(run)
        addOverlay(run)
    }

    private fun onCoreFailure(run: GameRun, what: String, detail: String, biosReset: Boolean = false) {
        if (failureHandled || loadingGone) return
        failureHandled = true
        clock?.failed()
        startup.progress.finish()
        startup.slow = false
        showLoading(run)
        addOverlay(run)
        val cr = AppGraph.config.current.crash
        val rep = Diagnostics.recordCoreFailure(this, what, detail)
        Diagnostics.autoSend(this, AppGraph.http, rep, cr.endpoint, cr.autoSend, AppGraph.prefs.autoSendCrash)
        val sentNote = if (cr.autoSend && AppGraph.prefs.autoSendCrash) "\n(Đã tự gửi báo lỗi về AowVN, có thể tắt trong Cài đặt.)" else ""
        if (biosReset) {
            // Lỗi xảy ra trước khung hình đầu nên menu "Tùy chọn giả lập" trong game không mở được:
            // nút dưới là lối thoát duy nhất, và chỉ bỏ đúng khoá BIOS của lõi (không xoá lựa chọn khác).
            startup.text += "\n\nBấm nút dưới để lõi dùng lại BIOS/Firmware có sẵn rồi mở lại game." + sentNote
            startup.offer("Dùng BIOS có sẵn trong lõi và mở lại") {
                CoreOptions.remove(this, run.coreId, listOf(CoreLoadError.BIOS_MODE_OPTION))
                reopen(run, run.coreId)
            }
            return
        }
        val alt = AppGraph.config.current.systems.firstOrNull { it.id == run.systemId }?.altCores
            ?.firstOrNull { it != run.coreId && it in AppGraph.config.current.cores && AppGraph.cores.supports(it) }
        if (alt != null) {
            startup.text += "\n\nLõi ${run.coreId} chưa chạy được game này. Bạn có muốn thử lõi $alt không?" + sentNote
            startup.offer("Đổi sang lõi $alt và mở lại") {
                AppGraph.prefs.setCoreOverride(run.systemId, alt)
                reopen(run, alt)
            }
        }
    }

    /** Mở lại đúng game này bằng lõi [coreId]. */
    private fun reopen(run: GameRun, coreId: String) {
        start(this, coreId, run.game, run.systemName, run.title, intent.getStringExtra(EXTRA_PAD), intent.getStringExtra(PlayClock.EXTRA_KEY), run.systemId)
        finish()
    }

    /**
     * Hình đầu vừa vẽ xong ở luồng vẽ. Android chỉ cho thấy khung game sau khi luồng giao diện vẽ lại một nhịp, nên dựng phím ảo
     * (việc nặng nhất lúc mở game) trước nhịp đó là hình đến trễ theo.
     */
    private fun onPicture(run: GameRun) {
        val frames = android.view.Choreographer.getInstance()
        root.invalidate()
        frames.postFrameCallback { frames.postFrameCallback {
            android.util.Log.i(LOG_TAG, "picture-visible") // scripts/do-mo-game.py
            val t0 = SystemClock.uptimeMillis(); val c0 = SystemClock.currentThreadTimeMillis()
            SoiChinh.start()
            android.os.Trace.beginSection("SOI-hinh-da-hien"); SystemClock.sleep(45); android.os.Trace.endSection()
            addOverlay(run)
            val t1 = SystemClock.uptimeMillis()
            frames.postFrameCallback { frames.postFrameCallback {
                SoiChinh.stop("them=${t1 - t0} tong=${SystemClock.uptimeMillis() - t0} cpu=${SystemClock.currentThreadTimeMillis() - c0}")
            } }
            clock?.opened()
            frames.postFrameCallback { frames.postFrameCallback { android.util.Log.i(LOG_TAG, "pad-ready overlay-warmup=${OverlayWarmup.lastResult}") } }
        } }
    }

    /** Lớp phím ảo, menu và các bảng, nằm trên cùng. */
    private fun addOverlay(run: GameRun) {
        if (uiView != null || isDestroyed) return
        val overlay = overlayView(run)
        root.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        uiView = overlay
    }

    private fun overlayView(run: GameRun): ComposeView =
        ComposeView(this).apply {
            setContent {
                MonikaTheme {
                    androidx.compose.runtime.CompositionLocalProvider(vn.aow.monika.ui.theme.LocalGamepadMode provides vn.aow.monika.ui.theme.rememberGamepadMode()) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    InGameOverlay(
                        state = ui, system = run.systemName, title = run.title, layout = run.layout, showPad = ready,
                        send = { action, k -> if (ready) retroView?.sendPadKey(action, k) },
                        onBack = { finish() },
                        onSave = { saveState() },
                        onLoad = { loadState() },
                        onTurbo = { if (ready) { ui.speed = ui.speed % 4 + 1; retroView?.frameSpeed = ui.speed } },
                        onOpacity = {
                            ui.opacity = when { ui.opacity < 0.4f -> 0.65f; ui.opacity < 0.9f -> 1f; else -> 0.3f }
                            AppGraph.prefs.padOpacity = ui.opacity
                        },
                        onEditDone = {
                            AppGraph.prefs.padScale = ui.scale
                            AppGraph.prefs.setPadOffset("dpad", ui.dpadOffset.x, ui.dpadOffset.y)
                            AppGraph.prefs.setPadOffset("face", ui.faceOffset.x, ui.faceOffset.y)
                            showToast("Đã lưu giao diện phím")
                        },
                        onOptions = { if (ready) openOptions(run.coreId) },
                        screen = AppGraph.config.current.cores[run.coreId]?.screen,
                        onAsk = { askGroup(run.title, run.systemName) },
                        onMotion = { src, x, y ->
                            if (ready) retroView?.sendMotionEvent(if (src == STICK_RIGHT) GLRetroView.MOTION_SOURCE_ANALOG_RIGHT else GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y, 0)
                        },
                        onOptionChange = { o, v ->
                            retroView?.updateVariables(Variable(o.key, v))
                            CoreOptions.save(this@RetroActivity, run.coreId, o.key, v)
                            if (o.key == GripFrame.N3DS_LAYOUT_OPTION) { stackedScreens = GripFrame.isStacked(v); applyLayout() }
                            ui.options = ui.options?.map { if (it.key == o.key) it.copy(value = v) else it }
                        },
                        onOptionsReset = {
                            CoreOptions.reset(this@RetroActivity, run.coreId)
                            ui.options = null
                            showToast("Đã về mặc định. Mở lại game để áp dụng hết.", 2600)
                        },
                        onPadHiddenChange = { AppGraph.prefs.padHidden = it },
                        padButtonFades = true,
                        screenEditable = true,
                        extraActions = listOfNotNull(
                            if (raLoaded) vn.aow.monika.ui.theme.SheetAction("Thành tựu", vn.aow.monika.R.drawable.ic_fluent_star_24_regular) {
                                raSheet = vn.aow.monika.achievements.parseInGameAchievements(com.swordfish.libretrodroid.RetroAchievements.describeJson()); raSheetOpen = true
                            } else null,
                            ui.styleLabel?.let { label ->
                                vn.aow.monika.ui.theme.SheetAction("Kiểu hình: $label", vn.aow.monika.R.drawable.ic_fluent_eye_24_regular) { if (ready) cycleDisplayStyle() }
                            },
                            vn.aow.monika.ui.theme.SheetAction("Dịch khung này", vn.aow.monika.R.drawable.ic_fluent_globe_24_regular) { translateFrame() },
                            vn.aow.monika.ui.theme.SheetAction("Mã cheat", vn.aow.monika.R.drawable.ic_fluent_document_24_regular) { if (raActive) showToast("Hardcore: không dùng mã cheat khi chơi game có thành tựu") else cheats.show() },
                        ),
                    )
                    TranslateResultSheet(translateResult, translateBusy) { translateResult = null }
                    InGameAchievementsSheet(raSheet, raSheetOpen) { raSheetOpen = false }
                    CheatSheet(cheats) { cheatPicker.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) }
                    }
                    }
                }
            }
        }

    /**
     * Dữ kiện để [CoreLoadError] đọc được lỗi nạp game: chỉ lấy từ config, tên tệp và danh sách tên trong thư mục
     * hệ thống — không đọc nội dung ROM, không đưa đường dẫn tuyệt đối vào báo cáo.
     */
    private fun coreErrorFacts(code: Int, coreId: String, gamePath: String, step: String): CoreLoadError.Facts {
        val rom = File(gamePath)
        val ext = rom.extension.lowercase(java.util.Locale.ROOT)
        val cfg = AppGraph.config.current
        // Hệ máy suy từ đuôi ROM (cùng luật với PrefetchPlanner/GameLibrary), không tin nhãn trong Intent.
        val system = cfg.systems.firstOrNull { s -> s.extensions.any { it.equals(ext, true) } }
        val biosMode = CoreOptions.saved(this, coreId)[CoreLoadError.BIOS_MODE_OPTION]
            ?: cfg.cores[coreId]?.options?.get(CoreLoadError.BIOS_MODE_OPTION).orEmpty()
        // diag: bỏ qua lỗi đọc tên tệp chỉ để đoán thiếu BIOS — hỏng thì ghi rõ vào chính báo cáo core-error là "không đọc được" rồi bỏ phần BIOS, không lập báo cáo riêng
        val present = runCatching {
            val dir = AppGraph.cores.systemDir()
            // Lõi đọc tệp hệ thống ở thư mục gốc hoặc thư mục con riêng — thiếu kiểm thư mục con là báo thiếu oan.
            (dir.list()?.toList().orEmpty() + CoreLoadError.BIOS_SUBDIRS.flatMap { File(dir, it).list()?.toList().orEmpty() })
                .map { it.lowercase(java.util.Locale.ROOT) }.toSet()
        }.getOrNull()
        return CoreLoadError.Facts(
            code = code,
            coreId = coreId,
            step = step,
            romName = rom.name,
            romSizeBytes = rom.length(),
            systemId = system?.id.orEmpty(),
            systemName = system?.name.orEmpty(),
            coreExtensions = cfg.systems.filter { it.core == coreId || coreId in it.altCores }
                .flatMap { it.extensions }.distinct(),
            coreInstalled = AppGraph.cores.installedVersion(coreId) != null,
            missingBios = present?.let {
                CoreLoadError.missingExternalBios(coreId, biosMode, system?.id.orEmpty(), it)
            }.orEmpty(),
            // null = không đọc được thư mục hệ thống ⇒ không kết luận thiếu BIOS, nhưng báo cáo phải nói rõ.
            systemFilesUnreadable = present == null,
            biosMode = biosMode,
        )
    }

    /**
     * Nhãn thư mục chứa game để hiện trong thông điệp: đường dẫn **tương đối** so với kho game của Monika
     * (không in đường dẫn tuyệt đối của máy). Game quét ngoài kho thì chỉ hiện tên thư mục.
     */
    private fun discFolderLabel(gamePath: String): String {
        val folder = File(gamePath).parentFile ?: return ""
        val root = vn.aow.monika.library.GameStorage.root(this)
        if (!folder.path.startsWith(root.path + File.separator)) return folder.name
        val relative = folder.relativeTo(root).invariantSeparatorsPath
        return if (relative.isEmpty()) vn.aow.monika.library.GameStorage.FOLDER
        else "${vn.aow.monika.library.GameStorage.FOLDER}/$relative"
    }

    /**
     * Dọc: game sát trên (dưới header), cao theo tỉ lệ hệ máy, tối đa 58% màn (NDS: hết chiều rộng, chừa chỗ tay cầm — [DsFrame]).
     * Ngang: phủ màn (lõi tự giữ tỉ lệ).
     * Kiểu hiển thị có `integer` + lõi khai báo `native`: khung game = đúng bội số nguyên n × (rộng×cao gốc), căn giữa ngang →
     * điểm ảnh vuông đều, không nhòe/gợn; lưới LCD phủ lên khít từng điểm ảnh.
     */
    private fun gameLayoutParams(): FrameLayout.LayoutParams {
        val dm = resources.displayMetrics
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val nat = display?.native?.takeIf { it.size == 2 && it[0] > 0 && it[1] > 0 }
        val native = nat?.takeIf { style?.integer == true }
        if (!portrait) {
            // Tay cầm hai bên (bộ nút máy cầm tay): thu khung game vào giữa khi đủ chỗ và phím đang hiện.
            val box = GameFrame.landscape(dm.widthPixels, dm.heightPixels, dm.density, sideCutout(), padLayout, aspect, ui.padVisible, native, stackedScreens)
            ui.gripWidth = box.grip
            intScale = box.scale
            if (intScale > 0) return FrameLayout.LayoutParams(box.width, box.height, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = box.top }
            return FrameLayout.LayoutParams(if (box.grip > 0) box.width else MATCH_PARENT,
                if (box.height < dm.heightPixels) box.height else MATCH_PARENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        }
        ui.gripWidth = 0
        // Khung game nằm dưới header; header đã bị đẩy xuống nếu máy có camera/cutout ở trên.
        val cutoutTop = androidx.core.view.ViewCompat.getRootWindowInsets(root)
            ?.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.statusBars())?.top ?: 0
        // V78a/A30: NDS dọc kiểu DraStic — 2 màn chồng dọc trên cùng, to hết chiều rộng; trên màn không còn gì (thanh tên/menu nằm sát đáy).
        val box = GameFrame.portrait(dm.widthPixels, dm.heightPixels, dm.density, cutoutTop, padLayout, aspect, overlayPad, native, ui.padVisible)
        intScale = box.scale
        if (intScale > 0) return FrameLayout.LayoutParams(box.width, box.height, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = box.top }
        return FrameLayout.LayoutParams(MATCH_PARENT, box.height, Gravity.TOP).apply { topMargin = box.top }
    }

    /** Khung game sau khi áp giao diện tay cầm; người chơi tự đặt màn hình thì bỏ lưới và phóng theo bội số nguyên. */
    private fun skinnedParams(): FrameLayout.LayoutParams {
        val default = gameLayoutParams()
        return skinFrame.apply(default).also { if (it !== default) intScale = 0 }
    }

    /** Đặt lại vị trí khung game + lưới LCD (cùng LayoutParams để khít nhau từng điểm ảnh). */
    private fun applyLayout() {
        val lp = skinnedParams()
        reportGameBottom(lp)
        gameFrame?.layoutParams = lp
        gridView?.let { g ->
            g.layoutParams = FrameLayout.LayoutParams(lp)
            g.set(intScale, style?.grid ?: 0f)
        }
    }

    /** Phần camera/tai thỏ lớn nhất ở hai cạnh bên (px). */
    private fun sideCutout(): Int = androidx.core.view.ViewCompat.getRootWindowInsets(root)
        ?.getInsets(WindowInsetsCompat.Type.displayCutout())?.let { maxOf(it.left, it.right) } ?: 0

    /** Báo lớp phủ mép dưới khung game để vẽ mặt máy ngay bên dưới (chỉ màn dọc, khung có cỡ cố định). */
    private fun reportGameBottom(lp: FrameLayout.LayoutParams) {
        ui.gameBottom = if (lp.height > 0 && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            lp.topMargin + lp.height else 0
    }

    private fun shaderFor(name: String?): com.swordfish.libretrodroid.ShaderConfig = when (name?.lowercase()) {
        "sharp" -> com.swordfish.libretrodroid.ShaderConfig.Sharp
        "crt" -> com.swordfish.libretrodroid.ShaderConfig.CRT
        "lcd" -> com.swordfish.libretrodroid.ShaderConfig.LCD
        else -> com.swordfish.libretrodroid.ShaderConfig.Default
    }

    /** Menu → "Kiểu hiển thị": xoay vòng LCD cổ điển → Sắc nét → Mượt…, áp ngay (bộ lọc, tùy chọn lõi, co giãn, lưới), nhớ theo lõi. */
    private fun cycleDisplayStyle() {
        val d = display ?: return
        val cur = styleKey ?: return
        val key = DisplayStyles.next(d, cur)
        val st = d.styles[key] ?: return
        styleKey = key; style = st
        ui.styleLabel = st.label
        retroView?.let { view ->
            view.shader = shaderFor(st.shader)
            // Tùy chọn người chơi đã chỉnh tay trong "Tùy chọn giả lập" vẫn được giữ, không bị kiểu đè.
            val saved = CoreOptions.saved(this, core)
            val vars = st.options.filterKeys { it !in saved }.map { (k, v) -> Variable(k, v) }
            if (vars.isNotEmpty()) runCatching { view.updateVariables(*vars.toTypedArray()) }
        }
        applyLayout()
        AppGraph.prefs.setDisplayStyle(core, key)
        showToast("Kiểu hiển thị: ${st.label}")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyScreenLayout(newConfig.orientation)
        applyLayout()
    }

    /**
     * V160: xoay máy thì đổi bố cục hai màn theo config (`screen.landscapeLayout`, vd. "left-right").
     * Về dọc trả lại lựa chọn bố cục người chơi đã lưu (Cài đặt → Màn hình / Tùy chọn giả lập);
     * config chỉ là mặc định khi người chơi chưa từng chọn.
     */
    private fun applyScreenLayout(orientation: Int) {
        val screen = AppGraph.config.current.cores[core]?.screen ?: return
        if (screen.layoutKey.isBlank() || screen.landscapeLayout.isBlank()) return
        val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        // View chưa tạo (xoay sớm): chưa đánh dấu chiều — lần gọi sau khi view sẵn sàng (dòng tạo view) sẽ ghi lại.
        val view = retroView ?: return
        screenLayoutSwitch.apply(screen, CoreOptions.saved(this, core), landscape) { (key, value) ->
            view.updateVariables(Variable(key, value))
        }
    }

    /** Đọc danh sách tùy chọn lõi đang chạy (lõi tự khai báo) rồi mở bảng chỉnh. */
    private fun openOptions(coreId: String) {
        val view = retroView ?: run { showToast("Game chưa chạy xong"); return }
        val list = runCatching { view.getVariables().mapNotNull { CoreOptions.parse(it.key ?: return@mapNotNull null, it.description, it.value, AppGraph.config.current.coreOptionText) } }
            .getOrElse { error -> Diagnostics.recordHandled(this, "app:core", "không đọc được tùy chọn lõi", error); emptyList() }
            .filterNot { it.key in CoreOptions.locked(coreId) }
            .sortedBy { it.label.lowercase() }
        ui.coreId = coreId // V188: bảng tùy chọn chia 3 nhóm cho lõi NDS
        ui.options = list
    }

    /** Ô 1 giữ tên file cũ (tương thích bản trước); ô 2, 3 thêm hậu tố; ô 0 = bản tự lưu. */
    private fun slotFile(slot: Int): File = when (slot) {
        1 -> stateFile
        0 -> File(stateFile.parentFile, stateFile.nameWithoutExtension + ".auto.state")
        else -> File(stateFile.parentFile, stateFile.nameWithoutExtension + ".s$slot.state")
    }

    private fun refreshSlots() {
        ui.filledSlots = (0..3).filter { slotFile(it).exists() }.toSet()
    }

    /** Hỏi nhóm: tự lưu game (ô "Tự lưu") → chụp màn hình game → mở Group FB với ảnh đính kèm sẵn. */
    private fun askGroup(title: String, system: String) {
        val view = retroView ?: run { showToast("Game chưa chạy xong"); return }
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                StateWrite.store(slotFile(0), captureState(view)) == StateWrite.SAVED
            }
            refreshSlots()
            if (saved) showToast("Đã tự lưu game")
            val shot = captureSurface(view)
            vn.aow.monika.community.AskGroup.ask(this@RetroActivity, shot, title, system)
        }
    }

    private var translateResult by androidx.compose.runtime.mutableStateOf<vn.aow.monika.translate.TranslateResult?>(null)
    private var translateBusy by androidx.compose.runtime.mutableStateOf(false)

    /** Dịch chữ trên khung hình hiện tại (cách dịch theo Cài đặt → Dịch màn hình game). */
    private fun translateFrame() {
        val view = retroView ?: run { showToast("Game chưa chạy xong"); return }
        ui.menuOpen = false
        translateBusy = true
        lifecycleScope.launch {
            val shot = captureSurface(view)
            translateResult = if (shot == null) vn.aow.monika.translate.TranslateResult(emptyList(), "Không chụp được màn hình game")
            else runCatching { AppGraph.screenTranslator.translateFrame(shot) }.fold(
                { vn.aow.monika.translate.TranslateResult(it, if (it.isEmpty()) "Không thấy chữ nào để dịch trong khung này" else null) },
                { vn.aow.monika.translate.TranslateResult(emptyList(), vn.aow.monika.ui.UserErrorText.of(it, vn.aow.monika.ui.UserErrorText.Action.TRANSLATE)) },
            )
            translateBusy = false
        }
    }

    /** Chụp khung hình đang hiện của màn game (GL) bằng PixelCopy. */
    private suspend fun captureSurface(v: android.view.SurfaceView): android.graphics.Bitmap? =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            if (v.width <= 0 || v.height <= 0) { cont.resumeWith(Result.success(null)); return@suspendCancellableCoroutine }
            val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            runCatching {
                android.view.PixelCopy.request(v, bmp, { r ->
                    if (cont.isActive) cont.resumeWith(Result.success(if (r == android.view.PixelCopy.SUCCESS) bmp else null))
                }, android.os.Handler(android.os.Looper.getMainLooper()))
            }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(null)) }
        }

    private fun saveState() {
        val view = retroView ?: return
        val slot = ui.slot
        ui.menuOpen = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { StateWrite.store(slotFile(slot), captureState(view)) }
            refreshSlots()
            showToast(result.text(slot))
        }
    }

    /** Rỗng = lõi không cho chụp state. */
    private fun captureState(view: GLRetroView): ByteArray =
        // diag: bỏ qua lỗi chụp state — coi như lõi không hỗ trợ, màn chơi báo cho người chơi, không tạo báo cáo op-fail.
        runCatching { view.serializeState() }.getOrDefault(ByteArray(0))

    private fun loadState() {
        val view = retroView ?: return
        if (raActive) { ui.menuOpen = false; showToast("Hardcore: không nạp state khi chơi game có thành tựu"); return }
        val slot = ui.slot
        ui.menuOpen = false
        val file = slotFile(slot)
        if (!file.exists()) { showToast("Ô $slot chưa có dữ liệu"); return }
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { view.unserializeState(file.readBytes()) }.getOrDefault(false) }
            showToast(if (ok) "Đã tải ô $slot" else "Không tải được ô $slot")
        }
    }

    private fun showToast(text: String, ms: Long = 1600) {
        ui.toast = text
        lifecycleScope.launch { delay(ms); if (ui.toast == text) ui.toast = null }
    }

    // ---- Tay cầm thật (V120): nút, hat, cần analog, cò. Tay cầm báo nguồn nào cũng nhận; BACK để hệ thống xử lý. ----

    private val padAxes = GamepadInput.Tracker()
    private val heldPadKeys = HashSet<Int>()
    private val inputDevices by lazy { getSystemService(android.hardware.input.InputManager::class.java) }
    private val deviceListener = object : android.hardware.input.InputManager.InputDeviceListener {
        // V162: cắm tay cầm → tự ẩn phím ảo; rút → tự hiện (trừ khi người chơi đã tự ẩn).
        override fun onInputDeviceAdded(deviceId: Int) = syncPadDevices()
        override fun onInputDeviceChanged(deviceId: Int) = Unit
        override fun onInputDeviceRemoved(deviceId: Int) { padMenu.reset(); releasePad(); syncPadDevices() }
    }

    /** Đồng bộ trạng thái tay cầm theo danh sách thiết bị đang cắm (mở game, cắm, rút, quay lại). */
    private fun syncPadDevices() {
        val connected = GamepadInput.hasPadSource(inputDevices.inputDeviceIds.map { inputDevices.getInputDevice(it)?.sources ?: 0 })
        ui.setPadConnected(connected)
        padPresent = connected
        hintPadMenu()
    }

    private var padPresent = false

    /** Có tay cầm và game đã lên hình thì nhắc cách mở menu (một lần). */
    private fun hintPadMenu() {
        if (padPresent && firstFrame) lifecycleScope.launch { vn.aow.monika.runner.showPadMenuHint(ui, AppGraph.prefs) }
    }

    /** Lớp giao diện phủ trên game (nhận phím khi menu mở). */
    private var uiView: android.view.View? = null
    private val menuActive get() = ui.capturesPad || cheats.open || raSheetOpen || translateBusy || translateResult != null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val padMenu = PadMenu({ menuActive }, ::openPadMenu, { task, ms -> handler.postDelayed(task, ms) }, handler::removeCallbacks)

    private fun openPadMenu() {
        releasePad()
        uiView?.requestFocusFromTouch() // thoát chế độ chạm thì khung chọn mới vào được menu
        ui.menuOpen = true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val view = retroView
        if (view != null && GamepadInput.isPadKey(event.source, event.keyCode)) {
            when (padMenu.onKey(event.keyCode, event.action, event.repeatCount)) {
                PadMenu.Route.GAME -> {
                    when (event.action) {
                        KeyEvent.ACTION_DOWN -> heldPadKeys += event.keyCode
                        KeyEvent.ACTION_UP -> heldPadKeys -= event.keyCode
                    }
                    view.sendPadKey(event.action, event.keyCode)
                }
                PadMenu.Route.UI -> super.dispatchKeyEvent(event)
                PadMenu.Route.CLICK -> super.dispatchKeyEvent(PadMenu.clickOf(event))
                PadMenu.Route.BACK -> if (onBackPressedDispatcher.hasEnabledCallbacks()) onBackPressedDispatcher.onBackPressed()
                PadMenu.Route.SWALLOW -> Unit
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Chặn ở mức Activity để cần/hat tới game dù tiêu điểm đang ở lớp giao diện phủ. */
    /** Chạm bất kỳ đâu: nút hiện phím đã tự mờ (màn ngang, đang ẩn phím) hiện lại. Không giữ cú chạm, game vẫn nhận. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) ui.touched()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (retroView != null && ev.action == MotionEvent.ACTION_MOVE && GamepadInput.isPadMotion(ev.source)) {
            val axes = GamepadInput.axesOf(ev)
            val key = padMenu.hatKey(axes.hatX, axes.hatY)
            if (!menuActive) sendPad(padAxes.update(axes))
            else if (key != null) {
                if (window.decorView.isInTouchMode) uiView?.requestFocusFromTouch()
                PadMenu.tap(key) { super.dispatchKeyEvent(it) }
            }
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun sendPad(changes: List<GamepadInput.Change>) {
        val view = retroView ?: return
        for (c in changes) when (c) {
            is GamepadInput.Change.Hat -> view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, c.x.toFloat(), c.y.toFloat(), 0)
            is GamepadInput.Change.Stick -> view.sendMotionEvent(if (c.right) GLRetroView.MOTION_SOURCE_ANALOG_RIGHT else GLRetroView.MOTION_SOURCE_ANALOG_LEFT, c.x, c.y, 0)
            is GamepadInput.Change.Trigger -> view.sendPadKey(
                if (c.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                if (c.right) KeyEvent.KEYCODE_BUTTON_R2 else KeyEvent.KEYCODE_BUTTON_L2,
            )
        }
    }

    private fun releasePad() {
        sendPad(padAxes.reset())
        val view = retroView ?: return heldPadKeys.clear()
        heldPadKeys.forEach { view.sendPadKey(KeyEvent.ACTION_UP, it) }
        heldPadKeys.clear()
    }

    private var clock: PlayClock? = null

    /**
     * Vệt mốc pause/destroy để lượt ANR kế tiếp tự chỉ ra chặng chậm (#350/#318,
     * `docs/loi/melondsds-anr-1313.md` §5.2). Chỉ ghi crumb, không đổi luồng.
     *
     * Đánh đổi đã biết: mỗi lần ra nền ~8 dòng, mỗi lần đóng ~9 dòng (append đồng bộ trên main
     * thread, vài ms nằm trong chính chặng được đo); vệt `Breadcrumbs` giữ 40 dòng nên 2–3 chu kỳ
     * là đẩy rơi crumb `stage`/`sram` cũ — crumb `pause` là thứ cần đọc khi ANR nên chấp nhận.
     */
    private val pauseProbe = PauseProbe { msg -> Diagnostics.crumb(this, "pause", msg) }

    /** Callback `onActivityPrePaused` (t0) đã đăng ký; `null` khi API < 29 hoặc đăng ký lỗi. */
    private var pauseOriginCallbacks: android.app.Application.ActivityLifecycleCallbacks? = null

    /** Sink hiện tại của riêng activity này, để chỉ gỡ đúng sink mình đã gán. */
    private var pauseSink: ((String) -> Unit)? = null

    /**
     * Đăng ký/gỡ đo lường theo cặp `onStart`→`onStop`, **không** ở `onCreate`: nếu `onCreate` ném
     * sau khi đăng ký thì `onDestroy` không chạy và `Application` giữ callback trỏ tới Activity đã
     * chết. `t0` vẫn đo được: `onActivityPrePaused` phát trong `onPause`, tức sau `onStart` và
     * trước `onStop` (xem docs/loi/melondsds-anr-1313.md §5.2).
     */
    private val pauseOriginGate = PauseOriginGate(
        install = {
            pauseOriginCallbacks = PauseOrigin.register(this) { label, at ->
                if (label == T0) {
                    // diag: bỏ qua đặt mốc t0 lỗi, không đổi luồng pause
                    runCatching { com.swordfish.libretrodroid.Diag.pauseOriginAt = at }
                    pauseProbe.origin(label, at) // mở chu kỳ mới, không nối mốc lần pause trước
                } else {
                    pauseProbe.mark(label, at)
                }
            }
            // Sink bám applicationContext (không bám Activity) để không giữ vòng đời; hai
            // RetroActivity cùng sống chỉ gỡ sink của chính mình.
            val sink: (String) -> Unit = { msg -> Diagnostics.crumb(applicationContext, "pause", msg) }
            pauseSink = sink
            // diag: bỏ qua gán sink lỗi, chỉ mất số đo t1-t3
            runCatching { com.swordfish.libretrodroid.Diag.sink = sink }
        },
        remove = {
            // diag: bỏ qua gỡ sink lỗi, chỉ mất số đo t1-t3
            runCatching {
                if (com.swordfish.libretrodroid.Diag.sink === pauseSink) com.swordfish.libretrodroid.Diag.sink = null
            }
            pauseSink = null
            PauseOrigin.unregister(this, pauseOriginCallbacks)
            pauseOriginCallbacks = null
        },
    )

    override fun onStart() {
        super.onStart()
        pauseOriginGate.start()
    }

    override fun onStop() {
        pauseOriginGate.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        clock?.resume()
        inputDevices.registerInputDeviceListener(deviceListener, null)
        syncPadDevices() // V162: mở game khi tay cầm đã cắm sẵn → ẩn phím ảo ngay
        // L1 (lowmem/killed): trở lại từ nền thì phiên lại là "đang chơi", không phải "đang ở nền".
        if (firstFrame) Diagnostics.stage(this, "playing")
    }

    override fun onPause() {
        // t4 mở chu kỳ mới khi không có t0 (API < 29); nếu t0 vừa phát thì nối tiếp cùng chu kỳ.
        pauseProbe.begin("t4", SystemClock.elapsedRealtime())
        inputDevices.unregisterInputDeviceListener(deviceListener)
        padMenu.reset()
        releasePad()
        clock?.pause()
        pauseProbe.mark("t4s", SystemClock.elapsedRealtime()) // hết releasePad/clock.pause, sắp vào saveSram
        saveSram()
        // L1 (lowmem/killed): ghi lại đang ở nền để báo cáo bị hệ thống tắt về sau không bị ghi là "đang chơi"
        // (Android hay thu hồi tiến trình nặng khi người chơi đã chuyển sang app khác).
        if (firstFrame) Diagnostics.stage(this, "paused")
        pauseProbe.mark("t5", SystemClock.elapsedRealtime())
        super.onPause()
        pauseProbe.mark("t6", SystemClock.elapsedRealtime())
    }

    private var firstFrame = false
    private var loadingGone = false

    override fun onDestroy() {
        pauseProbe.mark("t7", SystemClock.elapsedRealtime())
        // V202 PR3: chờ job ghi SRAM TRƯỚC khi super.onDestroy() huỷ lifecycleScope, tránh mất lượt ghi cuối.
        // Chờ cả khi hệ thống dựng lại màn (!isFinishing): màn mới đọc `.srm` ngay, ghi chưa xong là nạp save cũ.
        runBlocking { withTimeoutOrNull(SRAM_WRITE_WAIT_MS) { sramJob?.join() } }
        if (isFinishing) pauseProbe.mark("t8", SystemClock.elapsedRealtime())
        try { super.onDestroy() } finally {
            saveTransferLease?.close()
            saveTransferLease = null
            // Gỡ cầu nối + callback đo: không giữ Activity sau khi view bị gỡ.
            pauseOriginGate.stop()
        }
        pauseProbe.mark("t9", SystemClock.elapsedRealtime())
        if (isFinishing) {
            // Thoát bình thường: xóa phiên (không báo lỗi) rồi TẮT tiến trình game → lõi native giải phóng sạch RAM,
            // lần chơi sau chạy tiến trình mới (không dính trạng thái/leak của lõi lần trước).
            Diagnostics.end(this)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        // Nhánh còn lại (!isFinishing: đổi uiMode/density) giữ nguyên như main: view do
        // ActivityThread.handleDestroyActivity gỡ SAU khi onDestroy() trả về, nên t10→t11 là
        // [KHÔNG ĐO — cố ý] (docs/loi/melondsds-anr-1313.md §4.2, §5.2) — không tự gỡ view ở đây.
    }

    private var sramJob: Job? = null

    /**
     * V202 PR3: chụp SRAM có hạn chờ (không khóa UI khi lõi đang giữ GLThread) và ghi đĩa
     * nguyên tử trên luồng IO. `.srm` cũ chỉ bị thay sau khi `.tmp` đã ghi + fsync xong.
     */
    private fun saveSram() {
        if (!firstFrame) return
        val view = retroView ?: return
        val ticket = sramSink.ticket()
        // Lõi lỗi khi chụp thì bỏ lượt lưu, tệp trên đĩa giữ nguyên.
        val bytes = runCatching { view.serializeSRAMOrNull(SRAM_CAPTURE_TIMEOUT_MS) }.getOrElse { error ->
            Diagnostics.recordHandled(this, "app:save", "lõi lỗi khi chụp SRAM", error)
            return
        }
        if (bytes == null) {
            // V202 PR3: lõi giữ GLThread quá hạn — bỏ lượt chụp nhưng để lại vệt để đo tần suất.
            Diagnostics.crumb(this, "sram", "chụp quá hạn ${SRAM_CAPTURE_TIMEOUT_MS}ms, bỏ lượt lưu")
            return
        }
        logSramCapture(bytes.size, view.sramCaptureNanos)
        if (bytes.isEmpty()) return
        sramJob?.cancel()
        sramJob = lifecycleScope.launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                if (!sramSink.write(bytes, ticket)) {
                    Diagnostics.recordHandled(this@RetroActivity, "app:save", "không ghi được SRAM", java.io.IOException("SramWriter"))
                }
            }
        }
    }

    /**
     * Ghi SRAM định kỳ khi đang chơi: tiến trình bị giết/văng mà không qua `onPause` thì chỉ mất vài giây cuối.
     * Chờ chụp và ghi đĩa đều ở luồng IO; GLThread chỉ sao chép bộ nhớ. Trả nhịp chờ cho lượt sau (chụp chậm thì
     * giãn, xem [SramPacing]); `null` = lõi lỗi hoặc ghi hỏng, thôi ghi định kỳ (lượt lưu lúc rời game vẫn chạy).
     */
    private suspend fun autoSaveSram(view: GLRetroView, wait: Long): Long? {
        if (!firstFrame || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return wait
        val ticket = sramSink.ticket()
        val next = withContext(Dispatchers.IO) {
            runCatching {
                // Quá hạn chờ cũng là lượt chụp chậm: giãn nhịp.
                val bytes = view.serializeSRAMOrNull(SRAM_CAPTURE_TIMEOUT_MS)
                    ?: return@runCatching SramPacing.next(wait, Long.MAX_VALUE)
                val nanos = view.sramCaptureNanos
                logSramCapture(bytes.size, nanos)
                if (!sramSink.autoSave(bytes, ticket)) throw java.io.IOException("SramWriter")
                SramPacing.next(wait, nanos)
            }.getOrElse { error ->
                Diagnostics.recordHandled(this@RetroActivity, "app:save", "không lưu được SRAM khi đang chơi", error)
                null
            }
        } ?: return null
        if (next > wait) Diagnostics.crumb(this, "sram", "chụp chậm hoặc quá hạn chờ, giãn nhịp ghi định kỳ ${next / 1_000} s")
        return next
    }

    private val sramCapturesLogged = java.util.concurrent.atomic.AtomicInteger()

    /** Số đo cho CI và máy thật: vài lượt chụp đầu và mọi lượt chậm (thời gian tính trên GLThread). */
    private fun logSramCapture(bytes: Int, nanos: Long) {
        if (sramCapturesLogged.incrementAndGet() > 3 && nanos <= SramPacing.SLOW_NANOS) return
        android.util.Log.i(LOG_TAG, "sram-capture core=$core bytes=$bytes us=${nanos / 1_000}")
    }

    /** Game và lõi của lượt mở này, đọc từ Intent. */
    private class GameRun(val coreId: String, val game: File, val systemId: String, val systemName: String, val title: String, val layout: PadLayout) {
        companion object {
            fun from(intent: Intent): GameRun? {
                val coreId = intent.getStringExtra(EXTRA_CORE) ?: return null
                val game = File(intent.getStringExtra(EXTRA_GAME) ?: return null)
                return GameRun(coreId, game, intent.getStringExtra(EXTRA_SYSTEM_ID).orEmpty(), intent.getStringExtra(EXTRA_SYSTEM).orEmpty(),
                    intent.getStringExtra(EXTRA_TITLE) ?: game.nameWithoutExtension, padFor(coreId, intent.getStringExtra(EXTRA_PAD)))
            }
        }
    }

    companion object {
        private const val LOG_TAG = "MonikaGame"
        /** Mở nhanh hơn mức này thì không dựng màn chờ. */
        private const val LOADING_DELAY_MS = 600L
        /** Tệp game nhỏ hơn mức này thì đọc trước trong lúc dựng giao diện. */
        private const val START_READAHEAD = 32L * 1024 * 1024
        /** Nhãn crumb mốc `t0` (`onActivityPrePaused`) của phép đo pause (#350/#318). */
        private const val T0 = "t0"
        /** V202 PR3: hạn chờ chụp SRAM (dưới ngưỡng pause timeout nhưng đủ cho khung nặng). */
        private const val SRAM_CAPTURE_TIMEOUT_MS = 300L
        /** V202 PR3: hạn chờ ghi SRAM xong trước khi killProcess. */
        private const val SRAM_WRITE_WAIT_MS = 1_500L
        private const val EXTRA_CORE = "core"
        private const val EXTRA_GAME = "game"
        private const val EXTRA_SYSTEM = "system"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_PAD = "pad"
        private const val EXTRA_SYSTEM_ID = "system_id"
        private const val EXTRA_DISPLAY = "display"

        /** Tỉ lệ khung hình mặc định theo lõi (config `cores.<id>.aspectRatio` ghi đè được). NDS = 2 màn chồng dọc. */
        private val DEFAULT_ASPECT = mapOf(
            "desmume" to DsFrame.ASPECT, "melonds" to DsFrame.ASPECT, "melondsds" to DsFrame.ASPECT,
            "mgba" to 3f / 2f, "gambatte" to 10f / 9f,
            "pcsx_rearmed" to 4f / 3f, "ppsspp" to 480f / 272f, "easyrpg" to 4f / 3f,
        )

        fun start(activity: Activity, coreId: String, game: File, system: String = "", title: String = "", pad: String? = null, key: String? = null, systemId: String = "") {
            activity.startActivity(
                Intent(activity, RetroActivity::class.java)
                    .putExtra(PlayClock.EXTRA_KEY, key)
                    .putExtra(EXTRA_CORE, coreId)
                    .putExtra(EXTRA_GAME, game.absolutePath)
                    .putExtra(EXTRA_SYSTEM, system)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_PAD, pad)
                    .putExtra(EXTRA_SYSTEM_ID, systemId)
            )
        }
    }
}
