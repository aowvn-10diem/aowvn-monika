package vn.aow.monika.runner

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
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
 * Giữ cùng tên lớp và các hàm công khai với bản GitHub vì mã chung ở `src/main` gọi chúng.
 */
class CoreManager(
    private val context: Context,
    private val configRepo: ConfigRepository,
) {
    private val libDir: File? get() = context.applicationInfo.nativeLibraryDir?.let(::File)

    // Cùng cách đặt tên ABI với bản GitHub, chỉ dùng để ghi vào báo lỗi.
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

    private fun bundled(id: String): Boolean = bundledFile(id)?.let { it.isFile && it.length() > 0 } == true

    /** Có lõi trong catalog Play **và** có tệp `.so` đúng chip trong APK. */
    fun supports(id: String): Boolean = configRepo.current.cores.containsKey(id) && bundled(id)

    /** Lõi nằm trong APK nên phiên bản chính là phiên bản trong catalog đóng cùng APK. */
    fun installedVersion(id: String): String? = configRepo.current.cores[id]?.takeIf { bundled(id) }?.version

    /** Ghi chú về lõi đính vào báo lỗi (cùng dạng dòng với bản GitHub, thêm `build_id` khi có). */
    fun info(id: String): String {
        val so = bundledFile(id)?.takeIf { it.isFile } ?: return ""
        val version = configRepo.current.cores[id]?.version.orEmpty()
        val base = "cfg v$version · $abi · ${so.length() / 1024}KB · đóng sẵn trong bản Google Play"
        val buildId = runCatching { PackTransaction.buildId(so) }.getOrNull() // diag: bỏ qua build_id chỉ là thông tin phụ của báo lỗi
        return if (buildId.isNullOrBlank()) base else "$base\nbuild_id=$buildId"
    }

    /** Lõi nằm trong APK, không xóa được; chỉ bản GitHub có lõi tải về để xóa. */
    fun delete(id: String): Boolean = false

    private fun systemAsset(id: String): String? {
        val name = "$SYSTEM_ASSET_DIR/$id.zip"
        // diag: bỏ qua lõi không kèm tệp hệ thống là bình thường (mGBA, PCSX…)
        return name.takeIf { runCatching { context.assets.open(it).close(); true }.getOrDefault(false) }
    }

    fun isReady(id: String): Boolean {
        if (!supports(id)) return false
        val asset = systemAsset(id) ?: return true
        val version = configRepo.current.cores[id]?.version.orEmpty()
        return SystemFilesCache(systemDir()).ready(id, ASSET_SCHEME + asset, version)
    }

    /** Chuẩn bị sẵn tệp hệ thống từ assets (không mạng) để bấm Chơi vào game ngay. */
    suspend fun prefetch(ids: Collection<String>) {
        for (id in ids.distinct()) if (supports(id) && !isReady(id)) runCatching { ensureCore(id) } // diag: bỏ qua chuẩn bị trước lỗi thì lúc mở game sẽ làm lại và báo lỗi
    }

    /** Bản Play không có lõi nào phải tải: trả rỗng để không hiện thông báo "Đang tải lõi". */
    fun missing(ids: Collection<String>): List<String> = emptyList()

    suspend fun prefetchWithProgress(ids: Collection<String>, onProgress: (String, Int, Int, Int) -> Unit): Int = 0

    /** Trả tệp lõi đóng sẵn; giải tệp hệ thống từ assets nếu lõi cần. Không bao giờ mở kết nối mạng. */
    suspend fun ensureCore(id: String, onProgress: (CoreProgress) -> Unit = {}, onStatus: (String) -> Unit = {}): File = withContext(Dispatchers.IO) {
        val def = configRepo.current.cores[id]
        val so = bundledFile(id)
        if (def == null || so == null || !so.isFile || so.length() == 0L) throw IOException(UNSUPPORTED)
        suspend fun emit(progress: CoreProgress) {
            onProgress(progress)
            withContext(Dispatchers.Main) { onStatus(progress.text) }
        }
        emit(CoreProgress("core-cache", so.length(), so.length()))
        systemAsset(id)?.let { asset ->
            val key = ASSET_SCHEME + asset
            // Khóa giữa tiến trình chính (chuẩn bị trước) và tiến trình :game (mở game) như bản GitHub.
            PackTransaction.locked(File(context.filesDir, "cores/$id")) {
                val cache = SystemFilesCache(systemDir())
                if (!cache.ready(id, key, def.version)) {
                    emit(CoreProgress("core-check"))
                    context.assets.open(asset).use { input ->
                        ZipInputStream(input.buffered()).use { zip -> cache.install(id, key, def.version, zip) }
                    }
                }
            }
        }
        so
    }

    /** Bản Play chỉ báo lời thường, không khuyên kiểm tra mạng vì không tải gì. */
    fun failureText(error: Throwable): String =
        if (error.message == UNSUPPORTED) UNSUPPORTED
        else vn.aow.monika.ui.UserErrorText.of(error, vn.aow.monika.ui.UserErrorText.Action.OPEN_GAME)

    companion object {
        const val UNSUPPORTED = "Bản Google Play chưa hỗ trợ hệ máy này."
        const val SYSTEM_ASSET_DIR = "play-cores/system"
        private const val ASSET_SCHEME = "asset:"

        /** Tên tệp jniLibs của lõi `<id>` (Android chỉ đóng gói tệp bắt đầu bằng `lib`). */
        fun bundledName(id: String): String = "lib${id}_libretro_android.so"
    }
}
