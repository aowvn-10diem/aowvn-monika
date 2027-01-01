package vn.aow.monika.download

import vn.aow.monika.config.DownloadHost
import java.net.URI

/**
 * Luật Pixeldrain.
 *
 * - Bản tự build / bản nhái (V193 G2): không tự tải. Mọi đường tự động (bài viết, trang công cụ, trình duyệt nhúng)
 *   đều dừng lại; chỉ hộp thoại "Tải từ link" (người dùng dán + xác nhận cảnh báo) mới được tải.
 * - APK chính chủ ([A109]): mọi link Pixeldrain đi qua [PixeldrainRoute] và tải thẳng bằng API công khai.
 */
object PixeldrainHost {
    const val WARNING = "Tệp do bên thứ ba (Pixeldrain), AowVN không kiểm soát."
    private const val SITE = "https://pixeldrain.com"
    private val ID = Regex("[A-Za-z0-9_-]+")

    fun matches(url: String): Boolean {
        val host = LinkResolver.normalizeHost(url) ?: return false
        return host == "pixeldrain.com" || host.endsWith(".pixeldrain.com")
    }

    /** Chỉ dùng sau khi người dùng dán link và bấm xác nhận trong hộp thoại cảnh báo. */
    fun manualDirect(url: String, hosts: List<DownloadHost>): String? =
        LinkResolver.resolve(url, hosts, manual = true)?.directUrl

    /** Một link Pixeldrain trỏ tới cái gì. */
    sealed interface Target {
        /** Một tệp tải thẳng được. [infoId] có giá trị = hỏi được thông tin tệp qua API trước khi tải. */
        data class Single(val directUrl: String, val infoId: String?) : Target
        /** Danh sách nhiều tệp (`/l/{id}`). */
        data class Listing(val id: String) : Target
        /** Trang chủ, trang hồ sơ… không có gì để tải thẳng. */
        data object Unsupported : Target
    }

    fun target(url: String, hosts: List<DownloadHost>): Target {
        if (!matches(url)) return Target.Unsupported
        // diag: bỏ qua URL hỏng — đầu vào từ bài viết/trang ngoài, coi như không tải thẳng được.
        val segments = runCatching { URI(url.trim()).rawPath }.getOrNull().orEmpty().split('/').filter { it.isNotEmpty() }
        val id = segments.getOrNull(1)
        return when (segments.firstOrNull()) {
            "u" -> manualDirect(url, hosts)?.let { Target.Single(it, id?.takeIf(ID::matches)) }
            "d" -> manualDirect(url, hosts)?.let { Target.Single(it, null) }
            "l" -> id?.takeIf(ID::matches)?.let(Target::Listing)
            "api" -> {
                val apiId = segments.getOrNull(2)
                when (segments.getOrNull(1)) {
                    "file" -> apiId?.takeIf(ID::matches)?.let { Target.Single(fileUrl(it), it) }
                    "filesystem" -> segments.drop(2).takeIf { it.isNotEmpty() }
                        ?.let { Target.Single("$SITE/api/filesystem/${it.joinToString("/")}?attach", null) }
                    "list" -> apiId?.takeIf(ID::matches)?.let(Target::Listing)
                    else -> null
                }
            }
            else -> null
        } ?: Target.Unsupported
    }

    /** Trang web (`/u/`, `/d/`, `/l/`) chứ không phải địa chỉ trả tệp (API, máy chủ phát tệp). */
    fun isViewerPage(url: String): Boolean =
        // diag: bỏ qua URL hỏng — coi như không phải trang xem, để luồng tải báo lỗi của nó.
        matches(url) && runCatching { URI(url.trim()).rawPath }.getOrNull().orEmpty().trimStart('/').substringBefore('/') in setOf("u", "d", "l")

    fun fileUrl(id: String): String = "$SITE/api/file/$id?download"

    /** Trang web tương ứng để người dùng mở bằng trình duyệt ngoài (link API → trang xem tệp). */
    fun pageUrl(url: String): String {
        val path = url.substringBefore('?')
        return when {
            "/api/file/" in path -> "$SITE/u/" + path.substringAfter("/api/file/").substringBefore('/')
            "/api/filesystem/" in path -> "$SITE/d/" + path.substringAfter("/api/filesystem/")
            "/api/list/" in path -> "$SITE/l/" + path.substringAfter("/api/list/").substringBefore('/')
            else -> url
        }
    }

    /**
     * Lỗi của Pixeldrain nói bằng lời thường. [value] là mã trong JSON trả về (tài liệu pixeldrain.com/api:
     * dùng `value`, không dùng `message` vì chữ có thể đổi).
     */
    fun errorText(value: String?, code: Int): String = when (value) {
        "not_found" -> GONE
        "unavailable_for_legal_reasons" -> "Tệp đã bị Pixeldrain gỡ do bị báo cáo vi phạm."
        "virus_detected_captcha_required" -> "Pixeldrain đánh dấu tệp này có thể chứa mã độc nên không cho tải thẳng."
        "ip_download_limited_captcha_required", "transfer_limit_exceeded", "download_limit_exceeded", "max_concurrent_downloads" ->
            "Mạng của bạn đã chạm hạn mức tải miễn phí của Pixeldrain. Hãy thử lại sau."
        "file_rate_limited_captcha_required", "hotlink_detected", "server_overload_captcha_required", "embed_not_allowed" ->
            "Pixeldrain yêu cầu xác nhận trên trang của họ trước khi tải tệp này."
        else -> when (code) {
            404 -> GONE
            451 -> "Tệp đã bị Pixeldrain gỡ do bị báo cáo vi phạm."
            403, 429 -> "Pixeldrain đang không cho tải thẳng tệp này."
            else -> "Pixeldrain trả lỗi $code."
        }
    }

    private const val GONE = "Tệp này đã bị xóa hoặc link sai."
}
