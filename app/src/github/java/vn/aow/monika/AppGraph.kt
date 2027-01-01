package vn.aow.monika

import android.app.Application
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.download.DownloadGuard
import vn.aow.monika.download.Downloader
import vn.aow.monika.feed.FeedRepository
import vn.aow.monika.library.GameLibrary
import vn.aow.monika.runner.CoreManager
import vn.aow.monika.runner.GameLauncher
import java.time.Clock
import java.util.concurrent.TimeUnit

/**
 * Nơi duy nhất tạo các thành phần của app (DI thủ công, không cần thư viện).
 * Muốn thay 1 thành phần: sửa đúng 1 dòng ở đây.
 */
object AppGraph {
    lateinit var app: Application
        private set

    fun init(application: Application) {
        app = application
        vn.aow.monika.diag.Diagnostics.allowDebugSend = prefs.debugSendCrash
        // V112: báo cáo lỗi thao tác người dùng (op-fail) gửi ngầm cùng đường, cùng công tắc với lõi sập.
        vn.aow.monika.diag.Diagnostics.opSender = { c, r ->
            val cr = config.current.crash
            vn.aow.monika.diag.Diagnostics.autoSend(c, http, r, cr.endpoint, cr.autoSend, prefs.autoSendCrash)
        }
    }

    /**
     * V202: nhả bộ đệm tiến trình chính khi Android báo thiếu RAM hoặc app vừa ra nền.
     * Gọi từ `MonikaApp.onTrimMemory` và ngay trước khi mở tiến trình `:game`/`:midlet`.
     */
    fun trimMemory(level: Int) {
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        // diag: bỏ qua lỗi nhả bộ đệm ảnh — đây chỉ là tối ưu RAM, không ảnh hưởng dữ liệu người chơi.
        runCatching { coil.Coil.imageLoader(app).memoryCache?.clear() }
        // diag: bỏ qua lỗi nhả cache feed — mở lại bài sẽ tải lại từ đĩa/mạng.
        runCatching { feed.trimMemory() }
        // diag: bỏ qua lỗi nhả bảng chặn — ensure() nạp lại từ đĩa khi mở trình duyệt.
        runCatching { adblock.trimMemory() }
    }

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "AowVN-Monika/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                )
            }
            .build()
    }

    val prefs by lazy { Prefs(app) }

    /** Host của hai nguồn config (Pages + Worker) — tính từ nguồn duy nhất ở [vn.aow.monika.config.ConfigEndpoints]. */
    private fun configHosts(): Set<String> = setOfNotNull(
        vn.aow.monika.config.ConfigEndpoints.PAGES_CONFIG_URL.toHttpUrlOrNull()?.host,
        vn.aow.monika.config.ConfigEndpoints.WORKER_CONFIG_URL.toHttpUrlOrNull()?.host,
    )

    private fun downloadHostAllowed(host: String): Boolean =
        vn.aow.monika.config.isAllowedDownloadHost(host) || host in configHosts()

    /**
     * V196: client cho mọi đường tải do config quyết định (config, lõi, module/engine).
     * Guard gắn ở **network interceptor** nên chạy lại cho từng hop, kể cả sau redirect.
     */
    val downloadHttp: OkHttpClient by lazy {
        http.newBuilder().addNetworkInterceptor(DownloadGuard(::downloadHostAllowed)).build()
    }

    /** Trình duyệt nhúng: người dùng tự chọn link nên chỉ siết HTTPS ở mọi hop, không giới hạn host. */
    val browserHttp: OkHttpClient by lazy {
        // V206: luồng người dùng tự chọn link chỉ siết HTTPS ở mỗi hop, không áp tiền tố đường dẫn của gói.
        http.newBuilder().addNetworkInterceptor(DownloadGuard({ true }, enforceArtifactPaths = false)).build()
    }

    val config by lazy { ConfigRepository(app, downloadHttp) }

    /**
     * [A109] APK chính chủ = chứng thư đang ký khớp chứng thư phát hành. Không đọc được thì coi là không
     * chính chủ; bản debug cũng vậy (bản tự build giữ luật V193).
     */
    val officialBuild: Boolean get() = officialBuildOverride ?: officialByCert

    /** Chỉ cho test: ép bản chính chủ / không chính chủ. */
    @Volatile internal var officialBuildOverride: Boolean? = null

    private val officialByCert by lazy {
        vn.aow.monika.security.OfficialCert.verifyOfficialApk(app, debugBuild = false) ==
            vn.aow.monika.security.OfficialCert.BuildTrust.OFFICIAL
    }

    /** Lựa chọn người dùng thắng; chưa chọn thì bản chính chủ bật [A109], bản khác theo config (V193 G1: tắt). */
    val feedEnabled: Boolean get() = prefs.feedEnabled ?: (officialBuild || config.current.feed.enabled)

    fun setFeedEnabled(on: Boolean) {
        prefs.feedEnabled = on
        if (on) vn.aow.monika.notify.NewPostWorker.schedule(app, config.current.feed.pollMinutes)
        else vn.aow.monika.notify.NewPostWorker.cancel(app)
    }

    val feed by lazy { FeedRepository(http, config, java.io.File(app.cacheDir, "feed").apply { mkdirs() }, app) { feedEnabled } }
    val forum by lazy { vn.aow.monika.forum.ForumRepository(http, config, java.io.File(app.cacheDir, "forum").apply { mkdirs() }) }
    val cores by lazy { CoreManager(app, downloadHttp, config) }
    val packs by lazy { vn.aow.monika.pack.SimpleModule(app, downloadHttp, config) }
    val azahar by lazy { vn.aow.monika.azahar.AzaharModule(app, downloadHttp, config) }
    val downloader by lazy { Downloader(app, http, prefs) }
    val browserDownloads by lazy {
        vn.aow.monika.download.BrowserDownloads(app, browserHttp, prefs, { officialBuild }, { config.current.downloadHosts })
    }
    val gameInfo by lazy {
        vn.aow.monika.library.GameInfoResolver(app, feed, boxArts = vn.aow.monika.library.BoxArts(http, java.io.File(app.filesDir, "boxarts"), { config.current.boxArt }))
    }
    val library by lazy { GameLibrary(app, config, gameInfo) }
    val launcher by lazy { GameLauncher(config) }
    /** File mở từ app khác ("Mở bằng Aow Monika") đang chờ màn Thư viện nhận vào. */
    val pendingImports = kotlinx.coroutines.flow.MutableStateFlow<List<android.net.Uri>>(emptyList())
    val account by lazy { vn.aow.monika.account.Account(app, http, config) }
    val clock: Clock by lazy { Clock.systemDefaultZone() }
    val donationBanks by lazy { vn.aow.monika.donate.DonationBanks(http, java.io.File(app.cacheDir, "donation-banks.json"), clock) }
    val aow by lazy { vn.aow.monika.account.AowApi(http, config, account, clock) }
    val ra by lazy { vn.aow.monika.achievements.RaAccount(app, raApi) }
    val raApi by lazy { vn.aow.monika.achievements.RaApi(http) }
    val raIndex by lazy { vn.aow.monika.achievements.RaGameIndex(app, raApi, ra) }
    val raVi by lazy { vn.aow.monika.achievements.RaTranslations(app, http) }
    val translateSettings by lazy { vn.aow.monika.translate.TranslateSettings(app) }
    val translateMemory by lazy { vn.aow.monika.translate.TranslationMemory(app) }
    val screenTranslator by lazy { vn.aow.monika.translate.ScreenTranslator(http, translateSettings, translateMemory) }
    val adblock by lazy { vn.aow.monika.browser.AdBlock(app, http) }
}
