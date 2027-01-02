package vn.aow.monika.runner

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/**
 * Nạp sẵn Ruffle trong một WebView ẩn cho người vừa chơi game Flash. Ruffle phải tải, dịch hơn 10 MB mã rồi dựng bộ vẽ,
 * máy ảo mất 3 tới 9 giây mỗi lần mở; game thì chỉ vài trăm KB. Mở game là đưa thẳng WebView này vào màn chơi.
 * Tốn thêm khoảng một trang web trong RAM, nên bỏ ngay khi app ra nền hoặc Android báo thiếu RAM. Gọi ở luồng giao diện.
 */
internal object FlashWarmup {
    private const val PREFS = "monika_flash"
    private const val LAST_PLAYED = "last_played"
    private const val RECENT_MS = 24 * 3600_000L

    private var waiting: WebView? = null
    private var ready = false
    private var watching = false

    fun played(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST_PLAYED, System.currentTimeMillis()).apply()

    fun wanted(context: Context): Boolean = waiting == null && GamePreload.hasRoom(context) &&
        System.currentTimeMillis() - context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_PLAYED, 0) < RECENT_MS

    @SuppressLint("SetJavaScriptEnabled")
    fun prepare(context: Context) {
        val app = context.applicationContext
        val script = RuffleSource.scriptUrl(app.assets, WebGameActivity.PLAYER_BASE + RuffleSource.LOCAL_PREFIX) ?: return
        watch(app)
        val web = WebView(MutableContextWrapper(app))
        waiting = web
        ready = false
        WebGameActivity.applySettings(web)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val name = request.url.toString().substringBefore('?').removePrefix(WebGameActivity.PLAYER_BASE)
                return when {
                    name == FlashPage.NAME -> WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(FlashPage.html(script, null).toByteArray()))
                    name.startsWith(RuffleSource.LOCAL_PREFIX) -> RuffleSource.serve(app.assets, name.removePrefix(RuffleSource.LOCAL_PREFIX))
                    else -> null
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                release() // trang chờ chết thì bỏ, lúc mở game tự nạp như thường
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (message.message() == FlashPage.READY && waiting === web) ready = true
                return false
            }
        }
        web.loadUrl(WebGameActivity.PLAYER_BASE + FlashPage.WAITING)
    }

    /** Lấy WebView đã sẵn sàng cho [activity]; null khi chưa có hoặc chưa nạp xong. */
    fun take(activity: Context): WebView? {
        val web = waiting?.takeIf { ready } ?: return null.also { release() }
        waiting = null
        (web.context as MutableContextWrapper).baseContext = activity
        web.webChromeClient = null
        return web
    }

    fun release() {
        waiting?.destroy()
        waiting = null
        ready = false
    }

    private fun watch(app: Context) {
        if (watching) return
        watching = true
        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) = release()
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java") override fun onLowMemory() = release()
        })
    }
}
