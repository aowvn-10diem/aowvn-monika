package vn.aow.monika.runner

import android.content.res.AssetManager
import android.webkit.WebResourceResponse
import java.io.IOException

/**
 * V212 bản Google Play: Ruffle (Flash) đóng sẵn trong `assets/ruffle/` theo bản ghim trong
 * `engines/play-cores.lock.json`, phục vụ ở `https://appassets.androidplatform.net/__monika/ruffle/`.
 * Không lấy script từ CDN: game Flash chơi được khi không có mạng và không phụ thuộc mã tải về.
 */
internal object RuffleSource {
    const val LOCAL_PREFIX = "ruffle/"
    const val ASSET_DIR = "ruffle"
    const val ENTRY = "ruffle.js"
    private val SAFE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

    /** Link script Ruffle cục bộ; null khi APK không kèm Ruffle (bản dựng thử chưa đổ tệp). */
    fun scriptUrl(assets: AssetManager, localBase: String): String? =
        if (open(assets, ENTRY)?.also { it.close() } != null) localBase + ENTRY else null

    /** Chỉ phục vụ tệp phẳng trong `assets/ruffle/` (không có thư mục con, không `..`). */
    fun serve(assets: AssetManager, name: String): WebResourceResponse? {
        val stream = open(assets, name) ?: return null
        return WebResourceResponse(mimeOf(name), null, stream)
    }

    private fun open(assets: AssetManager, name: String) =
        if (!SAFE_NAME.matches(name) || name.contains("..")) null
        else try { assets.open("$ASSET_DIR/$name") } catch (_: IOException) { null } // diag: bỏ qua tệp Ruffle không có thì trả 404 như tệp thiếu

    internal fun mimeOf(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "js" -> "text/javascript"
        "wasm" -> "application/wasm"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }
}
