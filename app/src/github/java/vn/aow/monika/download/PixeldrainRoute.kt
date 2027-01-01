package vn.aow.monika.download

import android.content.Context
import vn.aow.monika.AppGraph
import vn.aow.monika.library.GameMeta

/** [A109] Cửa duy nhất: APK chính chủ gặp link Pixeldrain ở đâu cũng tải trong app, không mở trang của họ. */
object PixeldrainRoute {
    /**
     * true = đã nhận link này (bản chính chủ + link Pixeldrain): nơi gọi không mở trang, không tải gì thêm.
     * Bản tự build / bản nhái luôn false, giữ cách xử lý cũ.
     */
    fun take(context: Context, url: String, meta: GameMeta? = null): Boolean {
        if (!PixeldrainHost.matches(url) || !AppGraph.officialBuild) return false
        PixeldrainActivity.start(context, url, meta)
        return true
    }
}
