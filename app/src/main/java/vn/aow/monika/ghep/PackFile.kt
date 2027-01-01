package vn.aow.monika.ghep

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.aow.monika.config.PackRom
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
    /** 1 = một ROM một bản vá; 2 = thêm `otherRoms` và ROM kết quả (V214). */
    private const val SUPPORTED_VERSION = 2
    private const val MAX_ROMS = 16
    private val hex64 = Regex("^[0-9a-fA-F]{64}$")
    private val json = Json { ignoreUnknownKeys = true }
    private val hex8 = Regex("^[0-9a-fA-F]{8}$")
    private val hex40 = Regex("^[0-9a-fA-F]{40}$")

    /** Mục hợp lệ: id/tên không rỗng, CRC32 đúng 8 hex, SHA-1 (nếu có) đúng 40 hex, mọi chuỗi ≤ [MAX_TEXT]. */
    internal fun valid(e: PatchEntry): Boolean =
        e.id.isNotBlank() && e.title.isNotBlank() && hex8.matches(e.romCrc32) &&
            (e.romSha1.isEmpty() || hex40.matches(e.romSha1)) && e.romSize >= 0 &&
            listOf(e.id, e.title, e.system, e.version, e.note).all { it.length <= MAX_TEXT } &&
            e.patchUrl.length <= 2048 && validMulti(e)

    /** Mục dạng 2 phải ghim ROM kết quả và mỗi bản ROM một tệp vá. */
    private fun validMulti(e: PatchEntry): Boolean =
        (e.outputSha1.isEmpty() && e.otherRoms.isEmpty()) ||
            (hex40.matches(e.outputSha1) && e.outputSize > 0 && hex64.matches(e.patchSha256) &&
                e.otherRoms.size < MAX_ROMS && e.otherRoms.all(::validRom))

    private fun validRom(r: PackRom): Boolean =
        hex8.matches(r.romCrc32) && (r.romSha1.isEmpty() || hex40.matches(r.romSha1)) && r.romSize >= 0 &&
            r.romRegion.length <= MAX_TEXT && hex64.matches(r.patchSha256) && r.patchUrl.length <= 2048

    /** Chuỗi JSON → danh sách mục hợp lệ (≤ [MAX_ENTRIES], không trùng id). Hỏng/quá lớn/phiên bản mới → rỗng. */
    fun parse(text: String?): List<PatchEntry> {
        if (text == null || text.length > MAX_BYTES) return emptyList()
        val file = runCatching { json.decodeFromString(MonikaPackFile.serializer(), text) }.getOrNull() ?: return emptyList()
        if (file.formatVersion !in 1..SUPPORTED_VERSION) return emptyList()
        // Dạng 1 không có các trường của dạng 2: bỏ đi để chạy y như trước.
        val entries = if (file.formatVersion == 1) file.patches.map { it.copy(outputSha1 = "", outputSize = 0, otherRoms = emptyList()) } else file.patches
        return entries.filter(::valid).distinctBy { it.id }.take(MAX_ENTRIES)
    }

}
