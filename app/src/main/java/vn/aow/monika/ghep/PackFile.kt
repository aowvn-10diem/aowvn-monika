package vn.aow.monika.ghep

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.aow.monika.config.PatchEntry

/**
 * G4a: Monika Pack = APK phát hành thường + `assets/monika-pack.json` (id game, hash ROM gốc, URL tải patch, tên hiển thị).
 * Mọi thứ trong APK coi là công khai [A66]: tệp này chỉ chứa hash + URL thuộc danh sách host cứng, không có link ROM.
 *
 * Đọc rất chặt vì APK Pack do bên thứ ba dựng lại được: giới hạn kích thước/số mục/độ dài chuỗi, bỏ mục sai thay vì ném lỗi.
 */
@Serializable
data class MonikaPackFile(
    val formatVersion: Int = 1,
    val patches: List<PatchEntry> = emptyList(),
)

object PackFile {
    const val ASSET = "monika-pack.json"
    const val MAX_BYTES = 64 * 1024
    const val MAX_ENTRIES = 16
    const val MAX_TEXT = 256
    private const val SUPPORTED_VERSION = 1
    private val json = Json { ignoreUnknownKeys = true }
    private val hex8 = Regex("^[0-9a-fA-F]{8}$")
    private val hex40 = Regex("^[0-9a-fA-F]{40}$")

    /** Mục hợp lệ: id/tên không rỗng, CRC32 đúng 8 hex, SHA-1 (nếu có) đúng 40 hex, mọi chuỗi ≤ [MAX_TEXT]. */
    internal fun valid(e: PatchEntry): Boolean =
        e.id.isNotBlank() && e.title.isNotBlank() && hex8.matches(e.romCrc32) &&
            (e.romSha1.isEmpty() || hex40.matches(e.romSha1)) && e.romSize >= 0 &&
            listOf(e.id, e.title, e.system, e.version, e.note).all { it.length <= MAX_TEXT } &&
            e.patchUrl.length <= 2048

    /** Chuỗi JSON → danh sách mục hợp lệ (≤ [MAX_ENTRIES], không trùng id). Hỏng/quá lớn/phiên bản mới → rỗng. */
    fun parse(text: String?): List<PatchEntry> {
        if (text == null || text.length > MAX_BYTES) return emptyList()
        val file = runCatching { json.decodeFromString(MonikaPackFile.serializer(), text) }.getOrNull() ?: return emptyList()
        if (file.formatVersion != SUPPORTED_VERSION) return emptyList()
        return file.patches.filter(::valid).distinctBy { it.id }.take(MAX_ENTRIES)
    }

    /** Đọc tệp trong assets; APK thường không có tệp này → rỗng. */
    fun read(context: Context): List<PatchEntry> {
        val text = runCatching {
            context.assets.open(ASSET).use { s ->
                val bytes = s.readBytes()
                if (bytes.size > MAX_BYTES) null else String(bytes, Charsets.UTF_8)
            }
        }.getOrNull()
        return parse(text)
    }
}
