package vn.aow.monika.runner

import android.content.res.AssetManager
import android.webkit.WebResourceResponse
import vn.aow.monika.AppGraph

/**
 * Bản GitHub: script Ruffle lấy theo link trong cấu hình (`webPlayers.ruffle.script`) → cập nhật Ruffle không cần
 * phát hành app. Không phục vụ tệp Ruffle cục bộ.
 */
internal object RuffleSource {
    const val LOCAL_PREFIX = "ruffle/"

    fun scriptUrl(assets: AssetManager, localBase: String): String? = AppGraph.config.current.webPlayers["ruffle"]?.script

    fun serve(assets: AssetManager, name: String): WebResourceResponse? = null
}
