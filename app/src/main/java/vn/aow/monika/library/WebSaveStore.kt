package vn.aow.monika.library

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.Writer

/** Dữ liệu game web (localStorage + IndexedDB): đọc ra tệp và ghi lại từ tệp. Lỗi thì ném. */
interface WebSaveStore {
    suspend fun dump(target: File)
    suspend fun restore(source: File)
}

/**
 * Dùng một WebView không hiển thị, cùng nguồn với game web ([vn.aow.monika.runner.WebGameActivity]), chạy
 * `assets/save/webstore.js`. Không chép thẳng tệp LevelDB của WebView: WebView đang chạy có thể chưa ghi xong.
 */
class WebViewSaveStore(private val context: Context) : WebSaveStore {
    override suspend fun dump(target: File) {
        target.bufferedWriter().use { writer -> run("dump", DumpBridge(writer)) }
    }

    override suspend fun restore(source: File) {
        source.bufferedReader().use { reader -> run("restore", Bridge { reader.readLine() }) }
    }

    /** Cầu nối JS ↔ Kotlin; các hàm chạy trên luồng riêng của WebView. */
    internal open class Bridge(private val source: () -> String?) {
        val result = CompletableDeferred<Unit>()

        @JavascriptInterface
        open fun line(text: String): Boolean = false

        @JavascriptInterface
        fun next(): String? = try {
            source()
        } catch (e: IOException) { // diag: bỏ qua — lỗi trả về cho nơi gọi qua result, nơi đó ghi báo cáo.
            result.completeExceptionally(e)
            null
        }

        @JavascriptInterface
        fun done() { result.complete(Unit) }

        @JavascriptInterface
        fun fail(message: String) { result.completeExceptionally(IOException(message.take(200))) }
    }

    internal class DumpBridge(private val writer: Writer) : Bridge({ null }) {
        private var size = 0L

        @JavascriptInterface
        override fun line(text: String): Boolean {
            size += text.length
            if (size > MAX_CHARS) return false
            return try {
                writer.write(text)
                writer.write("\n")
                true
            } catch (e: IOException) { // diag: bỏ qua — JS nhận false rồi báo lỗi qua fail(), nơi gọi ghi báo cáo.
                false
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun run(mode: String, bridge: Bridge) = withContext(Dispatchers.Main) {
        val web = WebView(context)
        try {
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.addJavascriptInterface(bridge, "MonikaSave")
            web.webViewClient = object : WebViewClient() {
                private var started = false

                // Chỉ phục vụ trang xuất/nhập; không có lượt tải nào ra mạng.
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                    when (request.url.path) {
                        "/__monika/store.html" -> response("text/html", PAGE.toByteArray())
                        "/__monika/store.js" -> response("text/javascript", context.assets.open("save/webstore.js").use { it.readBytes() })
                        else -> response("text/plain", ByteArray(0))
                    }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (started) return
                    started = true
                    view.evaluateJavascript("monikaStore.run('$mode')", null)
                }
            }
            web.loadUrl("https://appassets.androidplatform.net/__monika/store.html")
            withTimeout(TIMEOUT_MS) { bridge.result.await() }
        } finally {
            web.destroy()
        }
    }

    private fun response(mime: String, bytes: ByteArray) = WebResourceResponse(mime, "utf-8", ByteArrayInputStream(bytes))

    private companion object {
        const val PAGE = "<!doctype html><meta charset=\"utf-8\"><script src=\"/__monika/store.js\"></script>"
        const val MAX_CHARS = 256L * 1024 * 1024
        const val TIMEOUT_MS = 120_000L
    }
}
