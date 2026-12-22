package vn.aow.monika.runner

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.pack.PackTransaction
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * V212 bản Google Play: lõi libretro **đóng sẵn trong AAB**, không tải gì từ mạng.
 *
 * Workflow dựng AAB đổ `.so` theo `engines/play-cores.lock.json` vào jniLibs của flavor `play`. Android chỉ đóng gói
 * tệp tên `lib*.so`, nên lõi `<id>` nằm ở `lib<id>_libretro_android.so`. Flavor `play` bật `useLegacyPackaging`
 * để Play giải lõi ra [android.content.pm.ApplicationInfo.nativeLibraryDir]: libretrodroid `dlopen` lõi theo
 * đường dẫn tuyệt đối, tệp phải có thật trên đĩa.
 *
 * Lõi không có trong APK (hoặc không có cho chip máy này) → [supports] = false, mở game báo [UNSUPPORTED].
 * Tệp hệ thống của lõi (vd. phông chữ PPSSPP) đóng ở `assets/play-cores/system/<id>.zip`, giải ra lần đầu mở game.
 *
 * V212 PR 2b: khi dựng với `-Pmonika.playModules=true`, mỗi lõi nằm trong module Play Feature Delivery
 * `playcore_<id>` tải khi cần ([CoreModules]). Mở game lần đầu: xin Play cài module, báo tiến độ qua [CoreProgress],
 * mở hộp thoại đồng ý nếu Play đòi, lỗi báo bằng câu lời thường kèm cách xử lý. Cài xong `.so` cũng nằm ở
 * nativeLibraryDir (`useLegacyPackaging` ở cả module) nên phần tìm tệp giữ nguyên. Không có module nào → y như trên.
 *
 * Giữ cùng tên lớp và các hàm công khai với bản GitHub vì mã chung ở `src/main` gọi chúng.
 */
class CoreManager(
    private val context: Context,
    private val configRepo: ConfigRepository,
    private val modules: CoreModules = PlayCoreModules(context),
) {
    private val libDir: File? get() = context.applicationInfo.nativeLibraryDir?.let(::File)

    /**
     * Thư mục thư viện native đọc lại từ PackageManager: Play cài module khi app đang chạy có thể đổi thư mục cài,
     * còn `applicationInfo` của tiến trình là bản cũ. Chỉ dùng cho lõi phát qua module.
     */
    private val freshLibDir: File?
        // diag: bỏ qua không đọc lại được thì dùng thư mục của tiến trình như lõi đóng sẵn
        get() = runCatching { context.packageManager.getApplicationInfo(context.packageName, 0).nativeLibraryDir }
            .getOrNull()?.let(::File)

    // Cùng cách đặt tên ABI với bản GitHub: ghi vào báo lỗi và chọn module lõi đúng chip (V212 PR 2b).
    private val abi: String = when (context.applicationInfo.nativeLibraryDir?.substringAfterLast('/')) {
        "arm64" -> "arm64-v8a"
        "arm" -> "armeabi-v7a"
        "x86_64" -> "x86_64"
        "x86" -> "x86"
        else -> Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
    }

    fun systemDir() = File(context.filesDir, "system").apply { mkdirs() }

    /** Đường dẫn lõi đóng sẵn cho máy này; null khi app chưa có thư mục thư viện native. */
    fun bundledFile(id: String): File? = libDir?.let { File(it, bundledName(id)) }

    /** Module Play chứa lõi [id] cho chip này; null khi lõi đóng sẵn trong gói chính (hoặc không có). */
    private fun moduleFor(id: String): String? = modules.moduleFor(id, abi)

    /**
     * Tệp `.so` dùng được của lõi: trong gói chính, hoặc (lõi phát qua module) ở thư mục cài mới nhất, hoặc ở
     * thư mục SplitCompat khi thử bằng `bundletool --local-testing`.
     */
    private fun locate(id: String): File? {
        val name = bundledName(id)
        bundledFile(id)?.takeIf(::usable)?.let { return it }
        if (moduleFor(id) == null) return null
        freshLibDir?.let { File(it, name) }?.takeIf(::usable)?.let { return it }
        return modules.emulatedLibDirs().firstNotNullOfOrNull { dir ->
            if (!dir.isDirectory) null
            else dir.walkTopDown().maxDepth(EMULATED_DEPTH).firstOrNull { it.name == name && usable(it) }
        }
    }

    private fun usable(file: File) = file.isFile && file.length() > 0

    private fun bundled(id: String): Boolean = locate(id) != null

    /** Có lõi trong catalog Play **và** có tệp `.so` đúng chip trong APK, hoặc có module Play để xin cài. */
    // Hỏi module trước (rẻ, không đọc đĩa hay PackageManager): danh sách game gọi hàm này cho từng game.
    fun supports(id: String): Boolean = configRepo.current.cores.containsKey(id) && (moduleFor(id) != null || bundled(id))

    /** Lõi nằm trong APK nên phiên bản chính là phiên bản trong catalog đóng cùng APK. */
    fun installedVersion(id: String): String? = configRepo.current.cores[id]?.takeIf { bundled(id) }?.version

    /** Ghi chú về lõi đính vào báo lỗi (cùng dạng dòng với bản GitHub, thêm `build_id` khi có). */
    fun info(id: String): String {
        val so = locate(id) ?: return ""
        val version = configRepo.current.cores[id]?.version.orEmpty()
        val where = moduleFor(id)?.let { "module Google Play $it" } ?: "đóng sẵn trong bản Google Play"
        val base = "cfg v$version · $abi · ${so.length() / 1024}KB · $where"
        val buildId = runCatching { PackTransaction.buildId(so) }.getOrNull() // diag: bỏ qua build_id chỉ là thông tin phụ của báo lỗi
        return if (buildId.isNullOrBlank()) base else "$base\nbuild_id=$buildId"
    }

    /** Lõi nằm trong APK, không xóa được; chỉ bản GitHub có lõi tải về để xóa. */
    fun delete(id: String): Boolean = false

    private fun systemAsset(id: String): String? = systemAssetSource(id)?.first

    /**
     * Tệp hệ thống của lõi và nơi đọc: assets của gói chính, hoặc của module lõi vừa cài (tiến trình đang chạy
     * có thể chưa thấy assets mới cho tới khi SplitCompat cập nhật; thử thêm ngữ cảnh gói tạo mới).
     */
    private fun systemAssetSource(id: String): Pair<String, AssetManager>? {
        val name = "$SYSTEM_ASSET_DIR/$id.zip"
        val sources = mutableListOf<AssetManager>(context.assets)
        if (moduleFor(id) != null) {
            // diag: bỏ qua không tạo được ngữ cảnh gói thì chỉ đọc assets của tiến trình
            runCatching { context.createPackageContext(context.packageName, 0).assets }.getOrNull()?.let { sources += it }
        }
        // diag: bỏ qua lõi không kèm tệp hệ thống là bình thường (mGBA, PCSX…)
        return sources.firstOrNull { runCatching { it.open(name).close(); true }.getOrDefault(false) }?.let { name to it }
    }

    fun isReady(id: String): Boolean {
        if (!supports(id) || !bundled(id)) return false
        val asset = systemAsset(id) ?: return true
        val version = configRepo.current.cores[id]?.version.orEmpty()
        return SystemFilesCache(systemDir()).ready(id, ASSET_SCHEME + asset, version)
    }

    /** Chuẩn bị sẵn tệp hệ thống từ assets (không mạng) để bấm Chơi vào game ngay. */
    suspend fun prefetch(ids: Collection<String>) {
        // Chỉ lõi đã có tệp: không tự xin Play tải module lõi ngầm, người chơi mở hệ nào mới tải hệ đó.
        for (id in ids.distinct()) if (supports(id) && bundled(id) && !isReady(id)) runCatching { ensureCore(id) } // diag: bỏ qua chuẩn bị trước lỗi thì lúc mở game sẽ làm lại và báo lỗi
    }

    /** Bản Play không có lõi nào phải tải: trả rỗng để không hiện thông báo "Đang tải lõi". */
    fun missing(ids: Collection<String>): List<String> = emptyList()

    suspend fun prefetchWithProgress(ids: Collection<String>, onProgress: (String, Int, Int, Int) -> Unit): Int = 0

    /**
     * Trả tệp lõi đóng sẵn; lõi phát qua module chưa cài thì xin Google Play cài (Play tự tải, app không mở kết nối
     * nào); giải tệp hệ thống từ assets nếu lõi cần.
     */
    suspend fun ensureCore(id: String, onProgress: (CoreProgress) -> Unit = {}, onStatus: (String) -> Unit = {}): File = withContext(Dispatchers.IO) {
        val def = configRepo.current.cores[id] ?: throw IOException(UNSUPPORTED)
        suspend fun emit(progress: CoreProgress) {
            onProgress(progress)
            withContext(Dispatchers.Main) { onStatus(progress.text) }
        }
        val so = locate(id) ?: run {
            val module = moduleFor(id) ?: throw IOException(UNSUPPORTED)
            if (module !in modules.installedModules()) installModule(module) { emit(it) }
            withContext(Dispatchers.Main) { modules.afterInstall() }
            locate(id) ?: throw CoreModuleException(MODULE_NOT_READY)
        }
        emit(CoreProgress("core-cache", so.length(), so.length()))
        systemAssetSource(id)?.let { (asset, assets) ->
            val key = ASSET_SCHEME + asset
            // Khóa giữa tiến trình chính (chuẩn bị trước) và tiến trình :game (mở game) như bản GitHub.
            PackTransaction.locked(File(context.filesDir, "cores/$id")) {
                val cache = SystemFilesCache(systemDir())
                if (!cache.ready(id, key, def.version)) {
                    emit(CoreProgress("core-check"))
                    assets.open(asset).use { input ->
                        ZipInputStream(input.buffered()).use { zip -> cache.install(id, key, def.version, zip) }
                    }
                }
            }
        }
        so
    }

    /** Xin Play cài [module], đổi từng trạng thái thành tiến độ màn chơi hiện; hủy/lỗi ném câu lời thường. */
    private suspend fun installModule(module: String, emit: suspend (CoreProgress) -> Unit) {
        var asked = false
        val last = modules.install(module).first { update ->
            when (update) {
                ModuleUpdate.Pending -> emit(CoreProgress("core-play-wait"))
                is ModuleUpdate.Downloading -> emit(CoreProgress("core-download", update.bytes, update.total))
                ModuleUpdate.Installing -> emit(CoreProgress("core-play-install"))
                is ModuleUpdate.NeedsConfirmation -> {
                    emit(CoreProgress("core-play-confirm"))
                    if (!asked) {
                        asked = true
                        withContext(Dispatchers.Main) { modules.confirm(update.sessionId) }
                    }
                }
                else -> Unit
            }
            update.terminal
        }
        when (last) {
            is ModuleUpdate.Failed -> throw CoreModuleException(moduleErrorText(last.reason), last.reason, last.code)
            ModuleUpdate.Canceled -> throw CoreModuleException(MODULE_CANCELED, canceled = true)
            else -> Unit
        }
    }

    /** Bản Play chỉ báo lời thường; lỗi cài module đã có câu hướng dẫn riêng, không khuyên kiểm tra mạng. */
    fun failureText(error: Throwable): String = when {
        error.message == UNSUPPORTED -> UNSUPPORTED
        error is CoreModuleException -> error.message.orEmpty()
        else -> vn.aow.monika.ui.UserErrorText.of(error, vn.aow.monika.ui.UserErrorText.Action.OPEN_GAME)
    }

    companion object {
        const val UNSUPPORTED = "Bản Google Play chưa hỗ trợ hệ máy này."
        const val SYSTEM_ASSET_DIR = "play-cores/system"
        private const val ASSET_SCHEME = "asset:"
        private const val EMULATED_DEPTH = 6

        const val MODULE_CANCELED = "Bạn đã hủy tải lõi giả lập.\nMở lại game và bấm Đồng ý khi Google Play hỏi để chơi."
        const val MODULE_NOT_READY = "Đã cài lõi từ Google Play nhưng app chưa thấy tệp lõi.\nHãy đóng hẳn app rồi mở lại game."

        /** Câu báo lỗi cài module lõi: chuyện gì xảy ra và bấm gì để xử lý. */
        fun moduleErrorText(reason: ModuleError): String = when (reason) {
            ModuleError.NETWORK -> "Không tải được lõi giả lập từ Google Play vì máy đang mất mạng.\nHãy bật Wi-Fi hoặc dữ liệu di động rồi mở lại game."
            ModuleError.STORAGE -> "Máy không đủ chỗ trống để cài lõi giả lập.\nHãy xóa bớt ảnh, video hoặc app không dùng rồi mở lại game."
            ModuleError.NO_PLAY_STORE -> "Máy chưa có hoặc chưa đăng nhập Cửa hàng Google Play nên không tải được lõi giả lập.\nHãy mở Cửa hàng Google Play, đăng nhập rồi mở lại game."
            ModuleError.NOT_FROM_PLAY -> "Bản app này không cài từ Cửa hàng Google Play nên không tải thêm lõi giả lập được.\nHãy cài Aow Monika từ Cửa hàng Google Play rồi mở lại game."
            ModuleError.BUSY -> "Google Play đang tải một lõi khác.\nHãy đợi một lát rồi mở lại game."
            ModuleError.UNAVAILABLE -> "Google Play chưa có lõi này cho máy của bạn.\nHãy cập nhật Aow Monika trên Cửa hàng Google Play rồi mở lại game."
            ModuleError.OTHER -> "Google Play chưa cài được lõi giả lập.\nHãy mở lại game; nếu vẫn lỗi, khởi động lại máy rồi thử lại."
        }

        /** Tên tệp jniLibs của lõi `<id>` (Android chỉ đóng gói tệp bắt đầu bằng `lib`). */
        fun bundledName(id: String): String = "lib${id}_libretro_android.so"
    }
}
