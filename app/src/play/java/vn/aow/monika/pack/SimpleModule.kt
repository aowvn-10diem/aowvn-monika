package vn.aow.monika.pack

import android.content.Context
import vn.aow.monika.config.ConfigRepository
import java.io.File
import java.io.IOException

/**
 * V212 bản Google Play: không có gói thư viện native tải theo nhu cầu (chính sách Play cấm tải mã thực thi
 * ngoài Play). Giữ cùng tên lớp và hàm công khai với bản GitHub vì mã chung gọi tới; mọi gói báo chưa hỗ trợ.
 */
class SimpleModule(
    private val context: Context,
    private val configRepo: ConfigRepository,
) {
    /** Cùng cách chọn ABI với bản GitHub (dùng cho kích thước gói trong catalog). */
    val abi: String = when (val dir = context.applicationInfo.nativeLibraryDir?.substringAfterLast('/')) {
        "arm64" -> "arm64-v8a"
        "arm" -> "armeabi-v7a"
        else -> dir.orEmpty()
    }

    fun dir(id: String) = File(context.filesDir, "packs/$id")

    fun supported(id: String): Boolean = false

    fun ready(id: String, mainFile: String): Boolean = false

    fun sizeOf(id: String): Long = configRepo.current.modules[id]?.let { it.sizeByAbi[abi] ?: it.size } ?: 0L

    suspend fun ensure(id: String, mainFile: String, onStatus: (String) -> Unit = {}): Unit = throw IOException(UNSUPPORTED)

    companion object {
        const val UNSUPPORTED = "Bản Google Play chưa hỗ trợ hệ máy này."
    }
}
