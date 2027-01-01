package vn.aow.monika.pack

import android.content.Context
import java.io.IOException

/**
 * V212 bản Google Play: không tải gói engine/module nào (không có `PackWorker`, không có thông báo chọn mạng).
 * Giữ tên gói và các hàm mà mã chung gọi tới; mọi gói coi như không cần tải và không cài được.
 */
object PackManager {
    const val ONSYURI = "onsyuri"
    const val ONSYURI_MAIN = "onsyuri.wasm"
    const val KIRIKIRI = "kirikiri"
    const val KIRIKIRI_LIB = "libkrkr2yuri.so"
    const val RGSS = "rgss"
    const val RGSS_MAIN = "lib/libmkxp-z.so"
    const val RENPY8 = "renpy8"
    const val RENPY8_LIB = "librenpython.so"
    const val SEVENZIP = "sevenzip"
    const val SEVENZIP_LIB = "lib7-Zip-JBinding.so"

    const val UNSUPPORTED = "Bản Google Play chưa hỗ trợ hệ máy này."

    internal suspend fun install(id: String, onStatus: (String) -> Unit): Unit = throw IOException(UNSUPPORTED)

    fun needed(id: String): Boolean = false

    fun prefetch(context: Context, ids: Collection<String>): Result<Unit> = Result.success(Unit)

    fun request(context: Context, id: String) {}

    internal fun choose(context: Context, id: String, choice: PackChoice) {}
}
