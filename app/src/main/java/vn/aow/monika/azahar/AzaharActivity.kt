package vn.aow.monika.azahar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.citra.citra_emu.NativeLibrary
import vn.aow.monika.AppGraph
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.runner.CoreOptions
import vn.aow.monika.runner.EmuTier
import vn.aow.monika.runner.GamepadInput
import vn.aow.monika.runner.InGameOverlay
import vn.aow.monika.runner.InGameState
import vn.aow.monika.runner.PadLayout
import vn.aow.monika.runner.PlayClock
import vn.aow.monika.runner.RetroActivity
import vn.aow.monika.runner.STICK_RIGHT
import vn.aow.monika.ui.theme.MonikaTheme
import java.io.File

/**
 * Màn chơi 3DS bằng engine Azahar nhúng. Giao diện (tay cầm, menu popup dưới đáy, tùy chọn, hộp thoại)
 * là của Monika — dùng chung [InGameOverlay] với mọi giả lập. Lưu game nằm trong thư mục do Monika quản lý.
 * Engine chỉ là thư viện native tải khi cần ([AzaharModule]); nạp lỗi thì tự chuyển sang lõi Citra libretro.
 */
class AzaharActivity : ComponentActivity(), SurfaceHolder.Callback, Choreographer.FrameCallback {
    private val ui = InGameState()
    private lateinit var root: FrameLayout
    private lateinit var skinFrame: vn.aow.monika.runner.SkinFrame
    private lateinit var surface: SurfaceView
    private val cheats by lazy { AzaharCheats(this) }
    private val cheatPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) cheats.importFile(u) }
    private var ready by mutableStateOf(false)
    private var surfaceOk: Boolean = false
    private var started = false
    private var paused = false
    private var firstFrame = false
    private var clock: PlayClock? = null
    private lateinit var gamePath: String
    private lateinit var title: String
    private lateinit var systemName: String
    private var saveTransferLease: java.io.Closeable? = null
    /** Luồng chạy engine; phải chờ nó thoát trước khi kill tiến trình (V205). */
    private var emuThread: Thread? = null
    /** Thư mục người dùng của engine — nơi đặt dấu phiên chơi ([AzaharSession]). */
    private var sessionDir: File? = null
    /** Mức **phần cứng** của máy (RAM/nhân, không xét tiết kiệm pin) — quyết định mặc định `System/is_new_3ds`. */
    private val hardwareTier by lazy { EmuTier.detectHardware(this, AppGraph.prefs.emuPerf) }
    /** Đã chuyển sang màn khác cùng tiến trình `:game` (cài `.cia`, lõi dự phòng) → tiến trình phải sống tiếp cho màn đó. */
    private var handoff = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        clock = PlayClock(intent.getStringExtra(PlayClock.EXTRA_KEY))
        gamePath = intent.getStringExtra(EXTRA_GAME) ?: return finish()
        systemName = intent.getStringExtra(EXTRA_SYSTEM).orEmpty()
        title = intent.getStringExtra(EXTRA_TITLE) ?: File(gamePath).nameWithoutExtension
        // V205: `.cia` là gói cài đặt, không phải ROM. Đưa thẳng vào NativeLibrary.run thì engine thoát
        // với core-error (hoặc sập native) → dẫn người chơi sang màn cài (CiaInstallWorker) rồi mới chơi.
        if (AzaharCia.isCia(gamePath)) { installCia(File(gamePath)); return }
        try {
            saveTransferLease = vn.aow.monika.library.GameSaveGate.acquire(filesDir)
        } catch (error: java.io.IOException) {
            if (error !is vn.aow.monika.library.SaveTransferException) Diagnostics.recordHandled(this,
                "app:save-lock", "Không mở được kho save", java.io.IOException(error.javaClass.simpleName))
            android.widget.Toast.makeText(this, "Kho save đang bận. Hãy chuyển save xong rồi mở game.", android.widget.Toast.LENGTH_LONG).show()
            // Khóa có thể do màn 3DS trước trong cùng tiến trình đang đóng dở giữ: không kill ngang lúc nó còn ghi save.
            handoff = true
            finish(); return
        }
        val module = AppGraph.azahar
        Diagnostics.begin(this, "azahar", "azahar", module.info(), File(gamePath).name, systemName)
        AzaharBridge.portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

        val prefs = AppGraph.prefs
        ui.opacity = prefs.padOpacity
        ui.scale = prefs.padScale
        ui.dpadOffset = prefs.padOffset("dpad").let { (x, y) -> androidx.compose.ui.geometry.Offset(x, y) }
        ui.faceOffset = prefs.padOffset("face").let { (x, y) -> androidx.compose.ui.geometry.Offset(x, y) }
        ui.setPadManualHidden(prefs.padHidden) // V162: nhớ lựa chọn ẩn/hiện phím ảo

        val status = TextView(this).apply {
            text = "Đang chuẩn bị…"; setTextColor(Color.parseColor("#C8C5CB")); gravity = Gravity.CENTER; textSize = 14f
        }
        val loading = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#141315"))
            addView(TextView(this@AzaharActivity).apply {
                text = title; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(48, 0, 48, 24)
            })
            addView(android.widget.ProgressBar(this@AzaharActivity).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF7A32"))
            })
            addView(status.apply { setPadding(48, 24, 48, 0) })
        }
        surface = SurfaceView(this).apply {
            holder.addCallback(this@AzaharActivity)
            setOnTouchListener { _, e -> touch(e); true }
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#141315"))
            addView(surface, skinnedParams().also(::reportGameBottom))
            addView(loading, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        skinFrame = vn.aow.monika.runner.SkinFrame(root, ui, PadLayout.N3DS)
        val overlay = ComposeView(this).apply {
            setContent {
                MonikaTheme {
                    androidx.compose.runtime.CompositionLocalProvider(vn.aow.monika.ui.theme.LocalGamepadMode provides vn.aow.monika.ui.theme.rememberGamepadMode()) {
                    Box(Modifier.fillMaxSize()) {
                        InGameOverlay(
                            state = ui, system = systemName, title = title, layout = PadLayout.N3DS, showPad = ready,
                            send = { action, k -> key(action, k) },
                            onBack = { finish() },
                            onSave = { saveState() },
                            onLoad = { loadState() },
                            onTurbo = {
                                ui.speed = ui.speed % 4 + 1
                                if (ui.speed > 1) NativeLibrary.setTemporaryFrameLimit(ui.speed.toDouble()) else NativeLibrary.disableTemporaryFrameLimit()
                            },
                            onOpacity = {
                                ui.opacity = when { ui.opacity < 0.4f -> 0.65f; ui.opacity < 0.9f -> 1f; else -> 0.3f }
                                AppGraph.prefs.padOpacity = ui.opacity
                            },
                            onEditDone = {
                                prefs.padScale = ui.scale
                                prefs.setPadOffset("dpad", ui.dpadOffset.x, ui.dpadOffset.y)
                                prefs.setPadOffset("face", ui.faceOffset.x, ui.faceOffset.y)
                                showToast("Đã lưu giao diện phím")
                            },
                            onOptions = { ui.options = AzaharConfig.options(this@AzaharActivity, hardwareTier) },
                            onAsk = { askGroup() },
                            extraActions = listOf(
                                vn.aow.monika.ui.theme.SheetAction("Mã cheat", vn.aow.monika.R.drawable.ic_fluent_document_24_regular) { cheats.show() },
                            ),
                            onMotion = { src, x, y -> stick(if (src == STICK_RIGHT) NativeLibrary.ButtonType.STICK_C else NativeLibrary.ButtonType.STICK_LEFT, x, y) },
                            onOptionChange = { o, v ->
                                CoreOptions.save(this@AzaharActivity, AzaharConfig.CORE_ID, o.key, v)
                                ui.options = ui.options?.map { if (it.key == o.key) it.copy(value = v) else it }
                                AzaharConfig.write(this@AzaharActivity, hardwareTier)
                                runCatching { NativeLibrary.reloadSettings() }
                            },
                            onOptionsReset = {
                                CoreOptions.reset(this@AzaharActivity, AzaharConfig.CORE_ID)
                                ui.options = null
                                AzaharConfig.write(this@AzaharActivity, hardwareTier)
                                runCatching { NativeLibrary.reloadSettings() }
                                showToast("Đã về mặc định. Mở lại game để áp dụng hết.", 2600)
                            },
                            onPadHiddenChange = { AppGraph.prefs.padHidden = it },
                            screenEditable = true,
                        )
                        AzaharCheatsSheet(cheats) { cheatPicker.launch(arrayOf("text/plain", "application/octet-stream")) }
                        AzaharDialogs(AzaharBridge.dialog)
                    }
                    }
                }
            }
        }
        setContentView(root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            surface.layoutParams = skinnedParams().also(::reportGameBottom)
            androidx.core.view.ViewCompat.onApplyWindowInsets(v, insets)
        }
        root.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { ui.padVisible to ui.skin }.collectLatest {
                // Đang chụm đổi cỡ: chờ tay dừng rồi mới đổi khung, vì mỗi lần đổi cỡ là 3DS phải dựng lại mặt vẽ.
                if (ui.editing) delay(80)
                surface.layoutParams = skinnedParams().also(::reportGameBottom)
            }
        }
        lifecycleScope.launch { ui.skin = withContext(Dispatchers.IO) { vn.aow.monika.skin.PadSkinStore.of(this@AzaharActivity).loadActive("n3ds") } }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) root.post { surface.layoutParams = skinnedParams().also(::reportGameBottom) }
        }
        uiView = overlay
        // Menu mở bằng cách nào cũng nhả nút đang giữ trong game.
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { menuActive }.collect { if (it) releasePad() } }

        AzaharBridge.onExit = { runOnUiThread { finish() } }
        AzaharBridge.onError = { Diagnostics.stage(this, "core-error: ${it.take(120)}") }
        AzaharBridge.onFirstFrame = { markFirstFrame(loading) }

        lifecycleScope.launch {
            // V112: nạp engine 3DS là bước mở game → lỗi để lại op-fail (kèm bước đang làm), mất mạng chỉ ghi vệt.
            val ok = Diagnostics.opSuspend(this@AzaharActivity, Diagnostics.Op.OPEN_GAME, expected = Diagnostics::isOffline) {
                step("tai-module")
                module.ensure { status.text = it }
                Diagnostics.stage(this@AzaharActivity, "module-ready")
                status.text = "Đang nạp engine 3DS…"
                step("nap-native")
                Diagnostics.stage(this@AzaharActivity, "native-loading") // chết ở đây = thư viện native không khớp máy
                withContext(Dispatchers.Default) { module.load() }
                Diagnostics.stage(this@AzaharActivity, "native-loaded")
                step("khoi-tao")
                setUp()
                Diagnostics.stage(this@AzaharActivity, "initialized")
            }
            ok.onFailure { e ->
                Diagnostics.stage(this@AzaharActivity, "engine-failed: ${e.javaClass.simpleName}: ${e.message?.take(100)}")
                fallback(status, e)
                return@launch
            }
            ready = true
            startIfPossible()
            launch { while (true) { delay(15_000); Diagnostics.heartbeat(this@AzaharActivity) } }
            launch {
                delay(20_000)
                if (loading.parent != null && !firstFrame) status.text = "Game nặng, đang nạp… (lần đầu dựng shader có thể lâu)"
            }
            launch {
                AzaharBridge.let { b -> while (loading.parent != null) { b.shader?.let { status.text = it }; delay(300) } }
            }
        }
    }

    /**
     * `.cia` phải cài vào bộ nhớ máy 3DS trước khi chơi: mở màn cài ([AzaharInstallActivity] →
     * `CiaInstallWorker`) với chính tệp của người chơi, rồi đóng màn chơi. Màn cài chỉ xoá bản sao
     * Monika tự chép vào bộ đệm ([AzaharCia.isStagedCopy]) nên tệp gốc luôn còn.
     */
    private fun installCia(file: File) {
        if (!file.isFile) {
            Diagnostics.recordHandled(
                this, "app:azahar-cia", "Không thấy tệp .cia để cài",
                java.io.FileNotFoundException(file.absolutePath),
            )
            android.widget.Toast.makeText(this, "Không tìm thấy tệp .cia để cài.", android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        // Tiến trình :game phải sống tiếp cho màn cài → onDestroy không được killProcess (xem handoff).
        handoff = true
        AzaharInstallActivity.launch(this, listOf(file.absolutePath))
        finish()
    }

    /** Engine không nạp được → chơi bằng lõi Citra libretro (giao diện vẫn của Monika). */
    private fun fallback(status: TextView, e: Throwable) {
        val core = "citra"
        status.text = "Engine 3DS chưa chạy được trên máy này (${e.javaClass.simpleName}). Chuyển sang lõi dự phòng…"
        lifecycleScope.launch {
            delay(1500)
            Diagnostics.end(this@AzaharActivity)
            // RetroActivity chạy cùng tiến trình và tự giữ khóa save trong onCreate, trước khi màn này onDestroy:
            // phải nhả khóa trước, và không được kill tiến trình khi đóng màn này.
            handoff = true
            saveTransferLease?.close(); saveTransferLease = null
            RetroActivity.start(this@AzaharActivity, core, File(gamePath), systemName, title, "n3ds", intent.getStringExtra(PlayClock.EXTRA_KEY), "3ds")
            finish()
        }
    }

    private fun setUp() {
        val dir = AzaharConfig.userDir(this)
        sessionDir = dir
        AzaharBridge.userDir = dir.absolutePath + "/"
        // V205: phiên trước sập trước khung hình đầu → bộ đệm shader trên đĩa có thể ghi dở/hỏng
        // (engine đọc lại rồi sập tiếp). Chỉ xoá đúng trường hợp đó; cache của phiên chạy bình thường giữ nguyên.
        if (AzaharSession.shaderCacheBroken(AzaharSession.read(this, dir)) && diskShaderCacheOn()) {
            val removed = AzaharSession.purgeShaderCache(this, dir)
            Diagnostics.crumb(this, "azahar", "setUp: xoá bộ đệm shader hỏng của phiên trước ($removed tệp)")
        }
        AzaharSession.begin(this, dir)
        // V118: vệt trước/sau từng lệnh JNI để báo cáo native chỉ ra đúng bước sập (vệt sống sót qua SIGSEGV).
        Diagnostics.crumb(this, "azahar", "setUp: setUserDirectory")
        NativeLibrary.setUserDirectory(dir.absolutePath)
        Diagnostics.crumb(this, "azahar", "setUp: createLogFile")
        NativeLibrary.createLogFile()
        Diagnostics.crumb(this, "azahar", "setUp: createConfigFile")
        NativeLibrary.createConfigFile()
        Diagnostics.crumb(this, "azahar", "setUp: AzaharConfig.write")
        AzaharConfig.write(this, hardwareTier)
        Diagnostics.crumb(this, "azahar", "setUp: reloadSettings")
        NativeLibrary.reloadSettings()
        Diagnostics.crumb(this, "azahar", "setUp: xong phần nền")
        val redirect = File(dir, "gpu/vk_file_redirect").apply { mkdirs() }
        val drivers = File(filesDir, "gpu_driver").apply { mkdirs() }
        val moduleDir = File(filesDir, "engines/azahar").absolutePath + "/"
        // V98: lớp nạp driver tùy biến (libhook_impl.so) sập native (SIGSEGV, không bắt được) trên nhiều máy → mặc định bỏ qua, dùng driver hệ thống.
        if (AzaharConfig.shouldInitGpuDriver(AppGraph.config.current.modules[AzaharConfig.CORE_ID])) {
            Diagnostics.crumb(this, "azahar", "initializeGpuDriver (customGpuDriver bật trong config)")
            runCatching { NativeLibrary.initializeGpuDriver(moduleDir, drivers.absolutePath + "/", "", redirect.absolutePath + "/") }
        } else {
            Diagnostics.crumb(this, "azahar", "bỏ qua initializeGpuDriver, dùng driver hệ thống")
        }
        refreshSlots()
    }

    /** Người chơi có bật bộ đệm shader trên đĩa không — tắt thì không có gì để dọn khi phiên trước sập. */
    private fun diskShaderCacheOn(): Boolean =
        AzaharConfig.values(this, hardwareTier)["Renderer/use_disk_shader_cache"] != "0"

    /** Khung game sau khi áp giao diện tay cầm người chơi tự làm. */
    private fun skinnedParams(): FrameLayout.LayoutParams = gameLayoutParams().let { if (::skinFrame.isInitialized) skinFrame.apply(it) else it }

    private fun gameLayoutParams(): FrameLayout.LayoutParams {
        val dm = resources.displayMetrics
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (!portrait) return FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        val cutoutTop = if (::root.isInitialized) androidx.core.view.ViewCompat.getRootWindowInsets(root)
            ?.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.statusBars())?.top ?: 0 else 0
        val top = (76 * dm.density).toInt() + cutoutTop
        val aspect = AppGraph.config.current.cores["citra"]?.aspectRatio ?: (400f / 480f)
        val h = (dm.widthPixels / aspect).toInt().coerceAtMost((dm.heightPixels * 0.58f).toInt())
        return FrameLayout.LayoutParams(MATCH_PARENT, h, Gravity.TOP).apply { topMargin = top }
    }

    /** Báo lớp phủ mép dưới khung game để vẽ mặt máy ngay bên dưới (chỉ màn dọc). */
    private fun reportGameBottom(lp: FrameLayout.LayoutParams) {
        ui.gameBottom = if (lp.height > 0) lp.topMargin + lp.height else 0
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val portrait = newConfig.orientation == Configuration.ORIENTATION_PORTRAIT
        AzaharBridge.portrait = portrait
        surface.layoutParams = skinnedParams().also(::reportGameBottom)
        if (started) runCatching { NativeLibrary.updateFramebuffer(portrait) }
    }

    // ---- Vòng đời màn vẽ / luồng giả lập ----

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceOk = true
        if (ready) { NativeLibrary.surfaceChanged(holder.surface); startIfPossible() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceOk = false
        if (started) runCatching { NativeLibrary.surfaceDestroyed() }
    }

    private fun startIfPossible() {
        if (!surfaceOk || !ready) return
        NativeLibrary.surfaceChanged(surface.holder.surface)
        Diagnostics.stage(this, "surface")
        if (!started) {
            started = true
            val thread = Thread({
                Diagnostics.stage(this, "run-started") // native chạy game từ đây; chết sau dòng này = lõi/game
                NativeLibrary.run(gamePath)
                runOnUiThread { finish() }
            }, "NativeEmulation")
            emuThread = thread
            thread.start()
            Choreographer.getInstance().postFrameCallback(this)
            // Không có tín hiệu "nạp shader xong" (bộ đệm rỗng) → coi là có hình sau khi engine báo đang chạy.
            lifecycleScope.launch {
                repeat(120) { if (!firstFrame && runCatching { NativeLibrary.isRunning() }.getOrDefault(false)) { delay(1500); markFirstFrame(null); return@launch }; delay(500) }
            }
        } else if (paused) resumeEmu()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (started && !paused) runCatching { NativeLibrary.doFrame() }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun markFirstFrame(loading: android.view.View?) {
        if (firstFrame) return
        firstFrame = true
        hintPadMenu()
        Diagnostics.stage(this, "first-frame")
        // Đã có hình → bộ đệm shader đang dùng bình thường, lần mở sau không phải dọn (xem AzaharSession).
        sessionDir?.let { AzaharSession.firstFrame(this, it) }
        val v = loading ?: root.getChildAt(1)
        if (v != null && v !== surface) v.animate().alpha(0f).setDuration(180).withEndAction { root.removeView(v) }.start()
    }

    private fun resumeEmu() { paused = false; runCatching { NativeLibrary.unPauseEmulation() } }

    override fun onResume() {
        super.onResume()
        clock?.resume()
        inputDevices.registerInputDeviceListener(deviceListener, null)
        syncPadDevices() // V162: mở game khi tay cầm đã cắm sẵn → ẩn phím ảo ngay
        if (started && paused && surfaceOk) resumeEmu()
    }

    override fun onPause() {
        inputDevices.unregisterInputDeviceListener(deviceListener)
        padMenu.reset()
        releasePad()
        clock?.pause()
        if (started) { paused = true; runCatching { NativeLibrary.pauseEmulation() } }
        super.onPause()
    }

    override fun onDestroy() {
        try {
        super.onDestroy()
        Choreographer.getInstance().removeFrameCallback(this)
        AzaharBridge.onExit = {}; AzaharBridge.onFirstFrame = {}; AzaharBridge.onError = {}
        if (isFinishing) {
            // Đã chuyển màn thì phiên chẩn đoán hiện tại là của màn mới, không được xóa.
            if (!handoff) Diagnostics.end(this)
            // Khóa save đi theo luồng đóng phiên: engine còn ghi save thì chưa được nhả.
            val lease = saveTransferLease; saveTransferLease = null
            shutdownSession(started, emuThread, sessionDir, handoff, lease)
        }
        } finally { saveTransferLease?.close(); saveTransferLease = null }
    }

    /**
     * Đóng phiên chơi ở **luồng nền**: giữ main thread không phải đứng chờ tới 1,5 s, và trả main looper
     * về cho looper — teardown native có thể cần nó rảnh mới xong (chờ trên main thread thì luôn hết hạn
     * rồi kill giữa lúc engine còn đang dọn). Thứ tự bắt buộc (xem [AzaharExit]):
     * dừng engine → chờ luồng engine thoát → chỉ khi đã thoát mới xoá dấu phiên → kill tiến trình `:game`.
     *
     * Bị hệ thống kill trong khoảng vài ms này cũng an toàn: dấu phiên còn nguyên → lần mở sau dọn cache.
     */
    private fun shutdownSession(ran: Boolean, engine: Thread?, dir: File?, handoff: Boolean, lease: java.io.Closeable?) {
        val app = applicationContext
        Thread({
            if (ran) {
                runCatching { NativeLibrary.stopEmulation() }
                awaitEmuThread(app, engine)
            }
            if (AzaharExit.canEndSession(engine)) dir?.let { AzaharSession.end(app, it) }
            // Engine còn sống thì giữ khóa tới lúc tiến trình bị kill (hệ điều hành tự nhả).
            // diag: bỏ qua lỗi nhả khóa save — engine đã dừng, hệ điều hành tự nhả khóa khi tiến trình đóng.
            if (AzaharExit.canEndSession(engine)) runCatching { lease?.close() }
            if (AzaharExit.shouldKillProcess(true, handoff)) android.os.Process.killProcess(android.os.Process.myPid())
        }, "AzaharExit").start()
    }

    /**
     * Chờ luồng giả lập thoát (tối đa [AzaharExit.JOIN_TIMEOUT_MS]) trước khi kill tiến trình. Kill ngay sau
     * [NativeLibrary.stopEmulation] làm engine bị cắt cụt giữa lúc ghi bộ đệm shader/NAND → lần sau mở game
     * đọc phải tệp dở (sập tiếp). Chỉ gọi từ luồng nền của [shutdownSession].
     */
    private fun awaitEmuThread(c: Context, engine: Thread?) {
        if (engine == null || engine === Thread.currentThread()) return
        Diagnostics.crumb(c, "azahar", "đóng phiên: chờ NativeEmulation thoát (tối đa ${AzaharExit.JOIN_TIMEOUT_MS} ms)")
        try {
            engine.join(AzaharExit.JOIN_TIMEOUT_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Diagnostics.recordHandled(c, "app:azahar-exit", "Bị ngắt khi chờ luồng giả lập thoát", e)
            return
        }
        if (engine.isAlive) Diagnostics.crumb(c, "azahar", "NativeEmulation còn sống sau ${AzaharExit.JOIN_TIMEOUT_MS} ms → giữ dấu phiên, lần sau dọn bộ đệm shader")
    }

    // ---- Nhập liệu ----

    private fun key(action: Int, keyCode: Int): Boolean {
        val btn = AzaharPadMap.button(keyCode)
        if (btn < 0) return false
        if (!started) return true
        return press(btn, action == KeyEvent.ACTION_DOWN)
    }

    private fun press(btn: Int, down: Boolean): Boolean {
        if (!started) return true
        if (down) heldButtons += btn else heldButtons -= btn
        val state = if (down) NativeLibrary.ButtonState.PRESSED else NativeLibrary.ButtonState.RELEASED
        return runCatching { NativeLibrary.onGamePadEvent(NativeLibrary.TOUCHSCREEN_DEVICE, btn, state) }.getOrDefault(false)
    }

    private fun stick(id: Int, x: Float, y: Float) {
        if (started) runCatching { NativeLibrary.onGamePadMoveEvent(NativeLibrary.TOUCHSCREEN_DEVICE, id, x, y) }
    }

    private fun touch(e: MotionEvent) {
        if (!started) return
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                NativeLibrary.onTouchEvent(e.getX(i), e.getY(i), true)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) NativeLibrary.onTouchMoved(e.getX(i), e.getY(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> NativeLibrary.onTouchEvent(0f, 0f, false)
        }
    }

    // Tay cầm thật (V120): nút, hat, cần analog, cò. Tay cầm báo nguồn nào cũng nhận; BACK để hệ thống xử lý.
    private val padAxes = GamepadInput.Tracker()
    private val heldButtons = HashSet<Int>()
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

    /** Đưa trục về giữa và nhả mọi nút đang giữ (rút tay cầm, tạm dừng). */
    private fun releasePad() {
        sendPad(padAxes.reset())
        heldButtons.toList().forEach { press(it, false) }
        heldButtons.clear()
    }

    /** Lớp giao diện phủ trên game (nhận phím khi menu mở). */
    private var uiView: android.view.View? = null
    private val menuActive get() = ui.capturesPad || cheats.open || AzaharBridge.dialog != null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val padMenu = vn.aow.monika.runner.PadMenu({ menuActive }, ::openPadMenu, { task, ms -> handler.postDelayed(task, ms) }, handler::removeCallbacks)

    private fun openPadMenu() {
        releasePad()
        uiView?.requestFocusFromTouch() // thoát chế độ chạm thì khung chọn mới vào được menu
        ui.menuOpen = true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!GamepadInput.isPadKey(event.source, event.keyCode)) return super.dispatchKeyEvent(event)
        when (padMenu.onKey(event.keyCode, event.action, event.repeatCount)) {
            vn.aow.monika.runner.PadMenu.Route.GAME -> if (!key(event.action, event.keyCode)) return super.dispatchKeyEvent(event)
            vn.aow.monika.runner.PadMenu.Route.UI -> super.dispatchKeyEvent(event)
            vn.aow.monika.runner.PadMenu.Route.CLICK -> super.dispatchKeyEvent(vn.aow.monika.runner.PadMenu.clickOf(event))
            vn.aow.monika.runner.PadMenu.Route.BACK -> if (onBackPressedDispatcher.hasEnabledCallbacks()) onBackPressedDispatcher.onBackPressed()
            vn.aow.monika.runner.PadMenu.Route.SWALLOW -> Unit
        }
        return true
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_MOVE && GamepadInput.isPadMotion(e.source)) {
            val axes = GamepadInput.axesOf(e)
            val key = padMenu.hatKey(axes.hatX, axes.hatY)
            if (!menuActive) sendPad(padAxes.update(axes))
            else if (key != null) {
                if (window.decorView.isInTouchMode) uiView?.requestFocusFromTouch()
                vn.aow.monika.runner.PadMenu.tap(key) { super.dispatchKeyEvent(it) }
            }
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }

    private fun sendPad(changes: List<GamepadInput.Change>) {
        for (c in changes) for (o in AzaharPadMap.out(c)) when (o) {
            is AzaharPadMap.Out.Press -> press(o.button, o.down)
            is AzaharPadMap.Out.Stick -> stick(o.id, o.x, o.y)
        }
    }

    // ---- Lưu / tải trạng thái: ô 0 = Tự lưu (quick save), 1–3 = ô của người chơi ----

    private fun refreshSlots() {
        ui.filledSlots = runCatching { NativeLibrary.getSavestateInfo()?.map { it.slot }?.filter { it in 0..3 }?.toSet() }.getOrNull().orEmpty()
    }

    private fun saveState() {
        ui.menuOpen = false
        val slot = ui.slot
        runCatching { NativeLibrary.saveState(slot) }
        lifecycleScope.launch { delay(900); refreshSlots(); showToast("Đã lưu vào ô $slot") }
    }

    private fun loadState() {
        ui.menuOpen = false
        val slot = ui.slot
        if (slot !in ui.filledSlots) { showToast("Ô $slot chưa có dữ liệu"); return }
        runCatching { NativeLibrary.loadState(slot) }
        showToast("Đã tải ô $slot")
    }

    private fun askGroup() {
        runCatching { NativeLibrary.saveState(0) }
        showToast("Đã tự lưu game")
        lifecycleScope.launch {
            val shot = capture()
            vn.aow.monika.community.AskGroup.ask(this@AzaharActivity, shot, title, systemName)
        }
    }

    private suspend fun capture(): android.graphics.Bitmap? =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val v = surface
            if (v.width <= 0 || v.height <= 0) { cont.resumeWith(Result.success(null)); return@suspendCancellableCoroutine }
            val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            runCatching {
                android.view.PixelCopy.request(v, bmp, { r ->
                    if (cont.isActive) cont.resumeWith(Result.success(if (r == android.view.PixelCopy.SUCCESS) bmp else null))
                }, android.os.Handler(android.os.Looper.getMainLooper()))
            }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(null)) }
        }

    private fun showToast(text: String, ms: Long = 1600) {
        ui.toast = text
        lifecycleScope.launch { delay(ms); if (ui.toast == text) ui.toast = null }
    }

    companion object {
        private const val EXTRA_GAME = "game"
        private const val EXTRA_SYSTEM = "system"
        private const val EXTRA_TITLE = "title"

        fun start(activity: Activity, game: File, system: String, title: String, key: String?) {
            activity.startActivity(
                Intent(activity, AzaharActivity::class.java)
                    .putExtra(PlayClock.EXTRA_KEY, key)
                    .putExtra(EXTRA_GAME, game.absolutePath)
                    .putExtra(EXTRA_SYSTEM, system)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}
