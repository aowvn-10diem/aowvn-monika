package vn.aow.monika.runner

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import vn.aow.monika.ui.theme.MonikaMenuSheet

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import vn.aow.monika.AppGraph
import vn.aow.monika.cheats.WebCheatSheet
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/**
 * Chạy game dạng web trong WebView:
 * - html5: RPG Maker MV/MZ, TyranoScript... (mở index.html của game)
 * - ruffle: Flash .swf qua Ruffle (bản GitHub: script theo link trong cấu hình; bản Play: đóng sẵn trong APK, xem [RuffleSource])
 *
 * File game được phục vụ qua https://appassets.androidplatform.net/game/... để game đọc file JSON/âm thanh như trên web thật.
 */
class WebGameActivity : ComponentActivity() {

    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        clock = PlayClock(intent.getStringExtra(PlayClock.EXTRA_KEY))
        val entry = File(intent.getStringExtra(EXTRA_ENTRY) ?: return finish())
        val player = intent.getStringExtra(EXTRA_PLAYER) ?: "html5"
        val root = entry.parentFile ?: return finish()

        val loader = WebViewAssetLoader.Builder()
            .setDomain(HOST)
            .addPathHandler("/game/", DirectoryHandler(root))
            .addPathHandler("/__monika/", PlayerPageHandler(entry.name, resources))
            .addPathHandler("/__onsyuri/", OnsyuriHandler(AppGraph.packs.dir(vn.aow.monika.pack.PackManager.ONSYURI), root, intent.getStringExtra(EXTRA_TITLE)))
            .build()

        var cheatsRef: vn.aow.monika.cheats.WebCheatController? = null
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)

                override fun onPageFinished(view: WebView, url: String?) {
                    cheatsRef?.onPageFinished()
                    vn.aow.monika.diag.Diagnostics.crumb(this@WebGameActivity, "web", "trang tải xong ($player)")
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                    // Chỉ quan tâm trang chính; tài nguyên phụ lỗi lặt vặt thì ghi vệt thôi.
                    val main = request.isForMainFrame
                    vn.aow.monika.diag.Diagnostics.crumb(this@WebGameActivity, "web", "lỗi tải ${if (main) "TRANG" else "tài nguyên"}: ${error.description} ${request.url.lastPathSegment.orEmpty()}")
                }

                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    // Tiến trình render của WebView chết (hết RAM / crash) — nếu không xử lý, cả app bị kéo sập.
                    val why = if (detail.didCrash()) "render process crash" else "render process bị hệ thống tắt (thiếu RAM)"
                    vn.aow.monika.diag.Diagnostics.recordHandled(this@WebGameActivity, "engine:$player", why)
                    android.widget.Toast.makeText(this@WebGameActivity, "Game web bị dừng ($why). Mở lại game để chơi tiếp.", android.widget.Toast.LENGTH_LONG).show()
                    finish()
                    return true
                }
            }
        }
        val cheats = vn.aow.monika.cheats.WebCheatController(this) { js, done -> web.post { web.evaluateJavascript(js) { done(it) } } }
        cheatsRef = cheats
        val start = when (player) {
            "ruffle" -> "https://$HOST/__monika/ruffle.html"
            "onsyuri" -> "https://$HOST/__onsyuri/onsyuri.html"
            else -> "https://$HOST/game/" + android.net.Uri.encode(entry.name)
        }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: entry.parentFile?.name ?: entry.nameWithoutExtension
        val system = when (player) { "ruffle" -> "Flash"; "onsyuri" -> "ONScripter"; else -> "Game web" }
        // Nạp trang trước, dựng nút menu sau: WebView tải ở tiến trình riêng nên hai việc chạy cùng lúc.
        val frame = android.widget.FrameLayout(this).apply { addView(web) }
        setContentView(frame)
        webView = web
        if (player == "onsyuri") {
            // Engine ONScripter nằm trong gói tải khi cần (thường đã được tải trước lúc bấm tải game).
            val pm = vn.aow.monika.pack.PackManager
            if (pm.needed(pm.ONSYURI)) {
                android.widget.Toast.makeText(this, "Đang tải engine ONScripter (chỉ lần đầu)…", android.widget.Toast.LENGTH_LONG).show()
                lifecycleScope.launch {
                    val err = runCatching { pm.install(pm.ONSYURI) {} }.exceptionOrNull()
                    val ok = err == null
                    if (err != null) vn.aow.monika.diag.Diagnostics.recordHandled(this@WebGameActivity, "pack:onsyuri", "không tải được engine khi mở game", err)
                    if (ok) web.loadUrl(start) else {
                        android.widget.Toast.makeText(this@WebGameActivity, "Không tải được engine ONScripter. Kiểm tra mạng rồi thử lại.", android.widget.Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            } else web.loadUrl(start)
        } else web.loadUrl(start)
        // Lớp giao diện Monika nổi trên game: nút menu tròn + menu popup dưới đáy (giống giả lập khác).
        val overlay = androidx.compose.ui.platform.ComposeView(this).apply {
            setContent {
                vn.aow.monika.ui.theme.MonikaTheme {
                    WebGameOverlay(title, system, cheats, onReload = { web.loadUrl(start) }, onExit = { finish() }, onAsk = {
                        // Game web tự lưu theo cách của game (localStorage) → chỉ cần chụp màn hình.
                        val bmp = runCatching {
                            android.graphics.Bitmap.createBitmap(web.width, web.height, android.graphics.Bitmap.Config.ARGB_8888)
                                .also { web.draw(android.graphics.Canvas(it)) }
                        }.getOrNull()
                        vn.aow.monika.community.AskGroup.ask(this@WebGameActivity, bmp, title, system)
                    })
                }
            }
        }
        frame.addView(overlay)
    }

    private var clock: PlayClock? = null

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        clock?.resume()
    }

    override fun onPause() {
        // V202: tạm dừng riêng WebView của game khi ra nền — không dùng `pauseTimers()` toàn cục:
        // API đó dừng timer JS của MỌI WebView trong tiến trình (kể cả trình duyệt mở sau đó và
        // khung đọc bài), nên quay lại trình duyệt sẽ thấy trang đứng im.
        webView?.onPause()
        clock?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        // V202: gỡ và huỷ WebView để tiến trình chính không giữ renderer sau khi thoát game web.
        webView?.let { web ->
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            // diag: bỏ qua lỗi lúc đóng WebView — activity đang huỷ, không còn gì để báo.
            runCatching { web.stopLoading() }
            // diag: bỏ qua lỗi nạp about:blank khi huỷ — chỉ để nhả renderer.
            runCatching { web.loadUrl("about:blank") }
            // diag: bỏ qua lỗi destroy — WebView đã ở trạng thái đóng.
            runCatching { web.destroy() }
        }
        webView = null
        super.onDestroy()
    }

    /** Phục vụ file trong thư mục game, chặn đọc ra ngoài thư mục. */
    private class DirectoryHandler(root: File) : WebViewAssetLoader.PathHandler {
        private val base = root.canonicalFile
        override fun handle(path: String): WebResourceResponse {
            val file = File(base, path).canonicalFile
            if (!file.path.startsWith(base.path + File.separator) || !file.isFile) {
                return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            return WebResourceResponse(mimeOf(file), null, FileInputStream(file))
        }

        private fun mimeOf(file: File): String = when (file.extension.lowercase()) {
            "js" -> "text/javascript"
            "json" -> "application/json"
            "wasm" -> "application/wasm"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "swf" -> "application/x-shockwave-flash"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
        }
    }

    /**
     * ONScripter (OnscripterYuri bản web): phục vụ trang + wasm từ gói đã tải, và tự sinh onsyuri_index.json liệt kê file game
     * (tải lười theo nhu cầu từ /game/…) — thay cho bước chạy onsyuri_index.py trên máy tính.
     */
    private class OnsyuriHandler(private val moduleDir: File, private val gameRoot: File, private val title: String?) : WebViewAssetLoader.PathHandler {
        private val files = DirectoryHandler(moduleDir)
        override fun handle(path: String): WebResourceResponse? {
            if (path != "onsyuri_index.json") return files.handle(path)
            val base = gameRoot.canonicalFile
            val list = base.walkTopDown().filter { it.isFile && !it.name.startsWith(".monika") }.map { f ->
                f.relativeTo(base).path.replace(File.separatorChar, '/')
            }.toList()
            val saveId = java.lang.Integer.toHexString(base.path.hashCode())
            val arr = org.json.JSONArray()
            for (rel in list) arr.put(org.json.JSONObject().put("path", rel).put("url", "https://$HOST/game/" + android.net.Uri.encode(rel, "/")))
            if (list.none { it.equals("default.ttf", ignoreCase = true) })
                arr.put(org.json.JSONObject().put("path", "default.ttf").put("url", "https://$HOST/__monika/default.ttf").put("lazyload", false))
            val json = org.json.JSONObject()
                .put("title", title ?: base.name).put("gamedir", "/onsyuri/game").put("savedir", "/onsyuri_save/$saveId")
                .put("lazyload", true).put("args", org.json.JSONArray()).put("files", arr)
            return WebResourceResponse("application/json", "utf-8", ByteArrayInputStream(json.toString().toByteArray()))
        }
    }

    /** Trang HTML nhúng Ruffle để chạy file .swf. */
    private class PlayerPageHandler(private val swfName: String, private val res: android.content.res.Resources) : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse? {
            // Phông dự phòng cho ONScripter khi game không có default.ttf (Manrope, OFL, có đủ chữ Việt).
            if (path == "default.ttf") return WebResourceResponse("font/ttf", null, res.openRawResource(vn.aow.monika.R.font.manrope))
            // V212: bản Play phục vụ Ruffle đóng sẵn trong assets; bản GitHub không phục vụ gì ở đây (lấy theo config).
            if (path.startsWith(RuffleSource.LOCAL_PREFIX)) return RuffleSource.serve(res.assets, path.removePrefix(RuffleSource.LOCAL_PREFIX))
            if (path != "ruffle.html") return null
            val script = RuffleSource.scriptUrl(res.assets, "https://$HOST/__monika/${RuffleSource.LOCAL_PREFIX}") ?: return null
            val swf = "/game/" + android.net.Uri.encode(swfName)
            val html = """
                <!doctype html><html><head>
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}ruffle-player{width:100%;height:100%}</style>
                <script>
                // Bộ vẽ mặc định của Ruffle sập ngay lúc mở trên máy có WebGL yếu (giới hạn 256 biến đỉnh): mở lại bằng bộ vẽ cũ hơn.
                // Ruffle tải từ CDN nên trình duyệt có thể giấu nội dung lỗi (e rỗng). Chỉ đổi khi người chơi chưa chạm vào game, nên không mất gì.
                // Nhớ bộ vẽ đã phải đổi sang để lần sau mở thẳng, khỏi nạp Ruffle hai ba lượt; một tháng thử lại bộ mặc định một lần.
                const ve=["","webgl","canvas"],NHO="monika-ruffle-ve",nho=(()=>{try{const [v,t]=JSON.parse(localStorage.getItem(NHO));return Date.now()-t<2592e6?v:""}catch(e){return ""}})();
                const lan=Math.max(0,ve.indexOf(location.hash.slice(1)||nho));let choi=false;
                for(const k of ["pointerdown","keydown"])addEventListener(k,()=>{choi=true},true);
                const doi=(e)=>{if(!choi&&lan<2&&(!e||e instanceof WebAssembly.RuntimeError)){choi=true;try{localStorage.setItem(NHO,JSON.stringify([ve[lan+1],Date.now()]))}catch(x){}location.hash=ve[lan+1];location.reload()}};
                addEventListener("error",(e)=>doi(e.error));addEventListener("unhandledrejection",(e)=>doi(e.reason));
                window.RufflePlayer=window.RufflePlayer||{};
                window.RufflePlayer.config={autoplay:"on",unmuteOverlay:"hidden",letterbox:"on",...(lan?{preferredRenderer:ve[lan]}:{})};
                </script>
                <script src="$script"></script>
                </head><body><script>
                const p = window.RufflePlayer.newest().createPlayer();
                document.body.appendChild(p);
                // Mốc đo cho scripts/do-mo-game.py: tải xong ruffle.js, tải xong wasm, đọc xong game.
                const moc=(ten)=>{const f=performance.getEntriesByType("resource").find(x=>x.name.includes(ten));return Math.round(f?f.responseEnd:0)};
                p.addEventListener("loadedmetadata",()=>console.info(`MonikaGame startup ruffle-script=${'$'}{moc("ruffle.js")}ms ruffle-wasm=${'$'}{moc(".wasm")}ms ruffle-game=${'$'}{Math.round(performance.now())}ms renderer=${'$'}{ve[lan]||"auto"}`));
                p.load("$swf");
                </script></body></html>
            """.trimIndent()
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))
        }
    }

    companion object {
        private const val HOST = "appassets.androidplatform.net"
        private const val EXTRA_ENTRY = "entry"
        private const val EXTRA_PLAYER = "player"
        private const val EXTRA_TITLE = "title"

        fun start(activity: Activity, entry: File, player: String, title: String? = null, key: String? = null) {
            activity.startActivity(
                Intent(activity, WebGameActivity::class.java)
                    .putExtra(PlayClock.EXTRA_KEY, key)
                    .putExtra(EXTRA_ENTRY, entry.absolutePath)
                    .putExtra(EXTRA_PLAYER, player)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}

/** Nút menu nhỏ góc phải trên (né camera) + menu popup chung: Chơi tiếp · Tải lại · Thoát. Nút Back của máy cũng mở menu. */
@androidx.compose.runtime.Composable
private fun WebGameOverlay(title: String, system: String, cheats: vn.aow.monika.cheats.WebCheatController, onReload: () -> Unit, onExit: () -> Unit, onAsk: () -> Unit) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = !open) { open = true }
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        GameMenuButton(open, { open = !open }, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopEnd))
        MonikaMenuSheet(
            open, { open = false }, title = title, subtitle = system,
            actions = listOf(
                vn.aow.monika.ui.theme.SheetAction("Chơi tiếp", vn.aow.monika.R.drawable.ic_fluent_play_24_regular, highlight = true) {},
                vn.aow.monika.ui.theme.SheetAction("Cheat & tốc độ", vn.aow.monika.R.drawable.ic_fluent_document_24_regular) { cheats.show() },
                vn.aow.monika.ui.theme.SheetAction("Hỏi nhóm FB", vn.aow.monika.R.drawable.ic_fluent_people_community_24_regular, onClick = onAsk),
                vn.aow.monika.ui.theme.SheetAction("Tải lại game", vn.aow.monika.R.drawable.ic_fluent_arrow_clockwise_24_regular, onClick = onReload),
                vn.aow.monika.ui.gameReportAction { open = false },
                vn.aow.monika.ui.theme.SheetAction("Thoát game", vn.aow.monika.R.drawable.ic_fluent_door_arrow_left_24_regular, onClick = onExit),
            ),
        )
        WebCheatSheet(cheats)
    }
}
