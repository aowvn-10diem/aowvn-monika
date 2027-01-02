package vn.aow.monika

import android.app.Application
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.playsoftware.j2meloader.J2meRuntime
import vn.aow.monika.library.CacheCleanWorker
import vn.aow.monika.library.StorageCleaner
import vn.aow.monika.notify.NewPostWorker
import vn.aow.monika.notify.Notifier

open class MonikaApp : Application(), coil.ImageLoaderFactory {
    /** Ảnh toàn app: hiện dần (crossfade), bộ đệm RAM 20% + đĩa 250 MB → quay lại màn cũ ảnh có ngay. */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(vn.aow.monika.library.BoxArtInterceptor({ AppGraph.config.current.boxArt.imageSources })) }
        .crossfade(280)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.20).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(250L * 1024 * 1024).build() }
        .respectCacheHeaders(false) // Ảnh Blogger không đổi theo link → giữ lâu.
        .build()

    /** V202: Android báo thiếu RAM hoặc app vừa bị ẩn → nhả bộ đệm ảnh/feed/bảng chặn. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (isCrashProcess() || isGameProcess()) return
        AppGraph.trimMemory(level)
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Bắt lỗi trước mọi thứ (kể cả khởi tạo J2ME) → crash lúc mở app cũng xem được nội dung lỗi.
        if (!isCrashProcess()) CrashReporter.install(this)
        // J2ME Loader nhúng sẵn cần context sớm, ở mọi tiến trình (kể cả ":midlet" chạy game Java).
        if (isCrashProcess()) return
        // Tiến trình ":game" chỉ chạy lõi libretro → không cần J2ME.
        if (!isLibretroProcess()) initJ2me()
    }

    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        // #739 #753: chỉ AppGraph.init là thiết yếu ở đây (mọi màn đều cần đồ thị thành phần); các bước còn lại
        // đi qua runOptionalStep → lỗi ghi báo cáo op-fail "khoi-dong/<bước>" thay vì làm app văng lúc mở.
        // ANR xảy ra trước khi mở game vẫn phải có ngữ cảnh tiến trình (#534 #419 #415 #414 #413 #399 #398).
        runOptionalStep(StartupSteps.DIAG_PROCESS) { vn.aow.monika.diag.Diagnostics.startProcess(this) }
        AppGraph.init(this)
        if (isLibretroProcess()) vn.aow.monika.runner.GamePreload.primeGameProcess(this)
        // #302: game Java chạy ở tiến trình ":midlet" → gắn phiên chẩn đoán ngay tại tiến trình đó.
        runOptionalStep(StartupSteps.MIDLET_DIAG) { vn.aow.monika.diag.MidletDiagnostics.install(this) }
        // Tiến trình ":midlet" chỉ để chạy game Java → không đặt lịch/tải cấu hình ở đó.
        if (isGameProcess()) return
        // #739: việc nặng chỉ chạy khi người chơi mở app (activity đầu tiên), không chạy khi WorkManager đánh thức ở nền.
        StartupSteps.onFirstActivity(this) { warmUpForUi() }
        vn.aow.monika.runner.GamePreload.install(this)
        runOptionalStep(StartupSteps.CHANNELS) { Notifier.createChannels(this) }
        // V193 G1: chỉ đặt lịch thăm dò bài mới khi người dùng bật bài viết.
        syncFeedSchedule()
        runOptionalStep(StartupSteps.CACHE_CLEAN) { CacheCleanWorker.schedule(this) }
        // Lần đầu: tải sẵn các lõi phổ biến (GBA, NES...) kèm thông báo; đã đủ lõi thì worker thoát ngay.
        enqueueCorePrefetch()
        scope.launch {
            while (true) {
                // Lấy cấu hình mới; nếu chu kỳ kiểm tra bài đổi thì đặt lịch lại.
                // Lỗi ở luồng nền không được thoát khỏi coroutine (SupervisorJob không có handler → văng app).
                StartupSteps.runSuspend(this@MonikaApp, StartupSteps.CONFIG_REFRESH) {
                    AppGraph.config.refresh().onSuccess {
                        syncFeedSchedule()
                        // Config mới có thể thêm lõi tải sẵn / nâng version lõi.
                        enqueueCorePrefetch()
                    }
                }
                // V132: đang mở app lâu vẫn kiểm tra lại sau mỗi 6 giờ (refresh tự bỏ qua nếu chưa tới hạn).
                delay(vn.aow.monika.config.ConfigRepository.MIN_REFRESH_MS)
            }
        }
        // V132: cấu hình mới nhận giữa phiên (kể cả bấm "Cập nhật cấu hình") → lõi đọc lại, xếp tải lại.
        scope.launch {
            StartupSteps.runSuspend(this@MonikaApp, StartupSteps.CONFIG_REFRESH) {
                AppGraph.config.config.map { it.configVersion }.distinctUntilChanged().drop(1).collect {
                    syncFeedSchedule()
                    enqueueCorePrefetch()
                }
            }
        }
    }

    /** Quét sẵn thư viện, gợi ý Việt hóa, làm nóng hồ sơ, dọn bộ nhớ: chỉ khi có màn mở (xem [StartupSteps.onFirstActivity]). */
    private fun warmUpForUi() {
        // Quét sẵn thư viện ở nền → mở tab Thư viện / "Đang chơi dở" hiện ngay.
        scope.launch(Dispatchers.IO) {
            runOptionalStep(StartupSteps.LIBRARY_SCAN) { AppGraph.library.listShared() }
            // Ghép bản Việt hóa: báo "có bản Việt hóa" (không gọi mạng); lỗi nào cũng không làm hỏng khởi động.
            runOptionalStep(StartupSteps.GHEP_OFFER) {
                vn.aow.monika.ghep.GhepOfferCheck.run(this@MonikaApp, AppGraph.library.cached.orEmpty(), AppGraph.config.current)
            }
        }
        // Làm nóng hồ sơ tài khoản → điểm danh hiện tức thì.
        // diag: bỏ qua lỗi làm nóng hồ sơ — gọi mạng, màn Tài khoản tự tải lại và báo lỗi riêng.
        scope.launch(Dispatchers.IO) { runCatching { AppGraph.aow.cachedProfile(); if (AppGraph.account.session.value != null) AppGraph.aow.profile() } }
        scope.launch(Dispatchers.IO) { runOptionalStep(StartupSteps.STORAGE_CLEAN) { StorageCleaner.clean(this@MonikaApp) } }
    }

    /**
     * #739 #753: chạy một bước khởi động không thiết yếu; lỗi → báo cáo op-fail, khởi động chạy tiếp.
     * Mở (open) để test giả lỗi một bước cụ thể.
     */
    protected open fun runOptionalStep(name: String, block: () -> Unit): Boolean = StartupSteps.run(this, name, block)

    /** V193 G1: bật → đặt lịch thăm dò bài mới; tắt → bỏ lịch (không gọi feed). Gồm đọc cấu hình + WorkManager. */
    private fun syncFeedSchedule() {
        runOptionalStep(StartupSteps.FEED_SCHEDULE) {
            if (AppGraph.feedEnabled) NewPostWorker.schedule(this, AppGraph.config.current.feed.pollMinutes)
            else NewPostWorker.cancel(this)
        }
    }

    private fun enqueueCorePrefetch() {
        runOptionalStep(StartupSteps.CORE_PREFETCH) { vn.aow.monika.library.CorePrefetchWorker.enqueue(this) }
    }

    /** Tách riêng để test khởi động (Robolectric không nạp được lớp javax.* của J2ME). */
    protected open fun initJ2me() {
        J2meRuntime.init(this)
        // Menu trong game Java = menu popup Monika (cùng thiết kế với giả lập khác).
        J2meRuntime.menuPresenter = vn.aow.monika.runner.J2meMenu
        vn.aow.monika.runner.J2mePadSkin.install(this)
    }

    private fun isCrashProcess(): Boolean =
        Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":crash")

    private fun isGameProcess(): Boolean =
        Build.VERSION.SDK_INT >= 28 && (getProcessName().endsWith(":midlet") || getProcessName().endsWith(":game"))

    private fun isLibretroProcess(): Boolean =
        Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":game")
}
