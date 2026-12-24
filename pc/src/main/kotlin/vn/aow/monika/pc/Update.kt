package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.HexFormat

/** Mục `pcApp` trong `config/monika-config.json`: bản PC mới nhất. Trống thì app không báo gì. */
@Serializable
data class PcAppInfo(val latestVersionCode: Int = 0, val latestVersionName: String = "", val url: String = "", val changelog: String = "")

@Serializable
data class DownloadSource(val url: String = "")

/** Nơi tải chính thức, lấy từ config đóng kèm trong app chứ không phải bản tải về. */
@Serializable
data class OfficialConfig(val downloadSources: List<DownloadSource> = emptyList())

/**
 * Xem có bản Monika PC mới không, tối đa một lần mỗi ngày. Đọc `config.signed.json` có chữ ký như app Android;
 * sai chữ ký thì bỏ qua. Chỉ báo và mở trang tải bằng trình duyệt, không tự tải hay tự cài.
 */
class UpdateCheck(
    private val dir: File,
    private val installed: Int = System.getProperty("monika.maPhienBan")?.toIntOrNull() ?: 0,
    private val official: Boolean = OFFICIAL,
    private val sources: List<String> = PcCatalog.config.official.downloadSources.map { it.url },
    private val publicKey: String = PUBLIC_KEY,
    private val now: () -> Long = System::currentTimeMillis,
    private val read: (String) -> ByteArray = { Web.read(it, MAX_BYTES) },
) {
    /** Bản config đã qua kiểm chữ ký ở lần xem gần nhất; giờ sửa tệp là lúc xem. */
    private val saved = File(dir, "config-da-ky.json")

    /** Bản mới để báo, null khi đang dùng bản mới nhất hoặc không xem được. Có gọi mạng. */
    fun find(): PcAppInfo? {
        if (!official || installed <= 0) return null // bản tự dựng không báo
        if (now() - saved.lastModified() !in 0 until DAY) {
            runCatching { read(URL).also { checkNotNull(payload(it, publicKey)) } }.onSuccess { signed ->
                runCatching { saved.writeBytes(signed); saved.setLastModified(now()) }
            }
        }
        // Đọc lại từ tệp vẫn kiểm chữ ký, nên tệp bị sửa trên máy cũng không đưa được link lạ vào.
        val json = runCatching { payload(saved.readBytes(), publicKey) }.getOrNull() ?: return null
        val app = runCatching { PcCatalog.parse(json).pcApp }.getOrNull() ?: return null
        return app.takeIf { it.latestVersionCode > installed && it.latestVersionName.isNotBlank() && trusted(it.url) }
    }

    /** Link phải nằm trong một nơi tải chính thức, vd. đúng kho này trên GitHub chứ không phải kho bất kỳ. */
    internal fun trusted(url: String): Boolean = Web.secure(url) == url && FORBIDDEN.none { it in url.lowercase() } && sources.any { source ->
        val root = source.trimEnd('/')
        root.startsWith("https://") && (url == root || url.startsWith("$root/"))
    }

    companion object {
        /** Dựng từ kho chính; bản tự dựng thì không xem bản mới. */
        val OFFICIAL = System.getProperty("monika.chinhChu") == "true"

        const val URL = "https://monika.aow.vn/config.signed.json"

        /** Khóa công khai của kênh config, giống `ConfigSignature.kt` của Android; có test giữ cho khớp. */
        const val PUBLIC_KEY = "0d120c2bd5302a18899a32e6ca924ba69a324126eb9f84e409b6b9aaf223b3d0"
        private const val DAY = 24 * 60 * 60 * 1000L
        private const val MAX_BYTES = 4 shl 20
        private const val HEADER = "v1:"
        private const val HEADER_LENGTH = 3 + 128

        /** Phần đầu cố định của khóa Ed25519 theo chuẩn X.509; 32 byte khóa đứng ngay sau. */
        private const val X509_PREFIX = "302a300506032b6570032100"

        /** Ký tự làm trình duyệt hiểu link khác với chuỗi đã so. */
        private val FORBIDDEN = listOf("..", "%2e", "\\", "@")

        /** CI gọi trong bản đóng gói: bộ Java đi kèm có kiểm được chữ ký không, và config thật có đọc được không. */
        internal fun selfCheck(): String {
            runCatching { KeyFactory.getInstance("Ed25519") }.onFailure { return "LỖI: bộ Java đi kèm thiếu Ed25519: $it" }
            val signed = runCatching { Web.read(URL, MAX_BYTES) }.getOrElse { return "không tải được $URL: $it" }
            return if (payload(signed, PUBLIC_KEY) != null) "ĐẠT: chữ ký config thật đúng" else "LỖI: chữ ký config thật không đúng"
        }

        /** Dòng đầu `v1:<chữ ký>`, phần sau là nguyên văn config. Trả null khi sai định dạng hay sai chữ ký. */
        internal fun payload(signed: ByteArray, publicKey: String): String? = runCatching {
            if (signed.size <= HEADER_LENGTH + 1 || signed[HEADER_LENGTH] != '\n'.code.toByte()) return null
            val header = String(signed, 0, HEADER_LENGTH, Charsets.US_ASCII)
            if (!header.startsWith(HEADER)) return null
            val body = signed.copyOfRange(HEADER_LENGTH + 1, signed.size)
            val key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(HexFormat.of().parseHex(X509_PREFIX + publicKey)))
            val ok = Signature.getInstance("Ed25519").run {
                initVerify(key)
                update(body)
                verify(HexFormat.of().parseHex(header.removePrefix(HEADER)))
            }
            if (ok) body.toString(Charsets.UTF_8) else null
        }.getOrNull()
    }
}
