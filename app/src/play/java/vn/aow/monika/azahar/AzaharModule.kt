package vn.aow.monika.azahar

import android.content.Context
import vn.aow.monika.config.ConfigRepository
import java.io.IOException

/**
 * V212 bản Google Play: engine 3DS (Azahar) là gói native tải khi cần ở bản GitHub, nên bản Play không có.
 * Giữ cùng tên lớp và hàm công khai vì mã chung gọi tới; [available] luôn false nên app đi đường lõi libretro
 * (cũng chỉ chạy khi lõi đó đóng sẵn trong APK).
 */
class AzaharModule(
    private val context: Context,
    private val configRepo: ConfigRepository,
) {
    fun available(): Boolean = false

    fun ready(): Boolean = false

    fun info(): String = ""

    fun delete(): Boolean = false

    suspend fun ensure(onStatus: (String) -> Unit = {}): Unit = throw IOException(UNSUPPORTED)

    fun load(): Unit = throw UnsatisfiedLinkError(UNSUPPORTED)

    companion object {
        const val ID = "azahar"
        const val MAIN = "libcitra-android.so"
        const val UNSUPPORTED = "Bản Google Play chưa hỗ trợ engine 3DS."
    }
}
