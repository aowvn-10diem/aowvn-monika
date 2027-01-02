package vn.aow.monika
import android.app.Application
import android.content.Context
import android.os.Build
import kotlinx.coroutines.*
/** Khởi động Play: không đặt lịch tải game, APK hoặc thành phần từ nguồn ngoài Play. */
open class MonikaApp : Application(), coil.ImageLoaderFactory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(vn.aow.monika.library.BoxArtInterceptor({ AppGraph.config.current.boxArt.imageSources })) }
        .respectCacheHeaders(false) // Ảnh bìa không đổi theo link → mất mạng vẫn hiện.
        .build()

    /** V202: Android báo thiếu RAM hoặc app vừa bị ẩn → nhả bộ đệm ảnh/feed. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val process = if (Build.VERSION.SDK_INT >= 28) getProcessName() else ""
        if (process.endsWith(":crash") || process.endsWith(":game")) return
        AppGraph.trimMemory(level)
    }
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // V212 PR 2b: lõi là module Play tải khi cần → SplitCompat để mọi tiến trình (cả `:game`) thấy module vừa cài.
        // Không dựng với module lõi (PLAY_CORE_MODULES rỗng) thì bỏ qua, giữ y hành vi lõi đóng sẵn.
        if (BuildConfig.PLAY_CORE_MODULES.isNotEmpty()) com.google.android.play.core.splitcompat.SplitCompat.install(this)
        val process = if (Build.VERSION.SDK_INT >= 28) getProcessName() else ""
        if (!process.endsWith(":crash")) CrashReporter.install(this)
        if (!process.endsWith(":game") && !process.endsWith(":crash")) initJ2me()
    }
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":crash")) return
        // #739 #753: chỉ AppGraph.init là thiết yếu ở đây; các bước còn lại đi qua runOptionalStep
        // → lỗi ghi báo cáo op-fail "khoi-dong/<bước>" thay vì làm app văng lúc mở.
        // ANR xảy ra trước khi mở game vẫn phải có ngữ cảnh tiến trình (#534 #419 #415 #414 #413 #399 #398).
        runOptionalStep(StartupSteps.DIAG_PROCESS) { vn.aow.monika.diag.Diagnostics.startProcess(this) }
        AppGraph.init(this)
        if (Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":game")) vn.aow.monika.runner.GamePreload.primeGameProcess(this)
        // #302: game Java chạy ở tiến trình ":midlet" → gắn phiên chẩn đoán ngay tại tiến trình đó.
        runOptionalStep(StartupSteps.MIDLET_DIAG) { vn.aow.monika.diag.MidletDiagnostics.install(this) }
        // #739: tiến trình game (`:game`, `:midlet`) không quét lại thư viện, không tạo kênh thông báo (giống bản GitHub).
        if (StartupSteps.isGameProcess(if (Build.VERSION.SDK_INT >= 28) getProcessName() else "")) return
        runOptionalStep(StartupSteps.CHANNELS) { vn.aow.monika.notify.Notifier.createChannels(this, webChannels = false) }
        // #739: quét thư viện chỉ khi người chơi mở app, không chạy khi Android đánh thức tiến trình ở nền.
        vn.aow.monika.runner.GamePreload.install(this)
        StartupSteps.onFirstActivity(this) {
            scope.launch(Dispatchers.IO) {
                vn.aow.monika.diag.Diagnostics.op(this@MonikaApp, "doc-thu-vien") { AppGraph.library.listShared() }
                // Ghép bản Việt hóa: báo "có bản Việt hóa" (không gọi mạng); lỗi nào cũng không làm hỏng khởi động.
                runOptionalStep(StartupSteps.GHEP_OFFER) {
                    vn.aow.monika.ghep.GhepOfferCheck.run(this@MonikaApp, AppGraph.library.cached.orEmpty(), AppGraph.config.current)
                }
            }
        }
    }

    /**
     * #739 #753: chạy một bước khởi động không thiết yếu; lỗi → báo cáo op-fail, khởi động chạy tiếp.
     * Mở (open) để test giả lỗi một bước cụ thể.
     */
    protected open fun runOptionalStep(name: String, block: () -> Unit): Boolean = StartupSteps.run(this, name, block)

    protected open fun initJ2me() {
        ru.playsoftware.j2meloader.J2meRuntime.init(this)
        ru.playsoftware.j2meloader.J2meRuntime.menuPresenter = vn.aow.monika.runner.J2meMenu
        vn.aow.monika.runner.J2mePadSkin.install(this)
    }
}
