package vn.aow.monika.patch

import vn.aow.monika.config.PatchEntry

/* Mục Monika Pack → manifest, và tên tệp đầu ra. Android và Monika PC dùng chung. */

private const val MAX_NAME_BYTES = 180

fun PatchEntry.packManifest(format: PatchFormat, patchFile: String, patchUrl: String? = null) = PatchManifest(
    formatVersion = 1, id = id, game = title, system = system,
    patchFormat = format, patchFile = patchFile, patchSha256 = patchSha256.lowercase(),
    version = version, outputName = safeFileName(title), patchUrl = patchUrl,
    sources = listOf(
        RomSource(
            crc32 = romCrc32.lowercase().padStart(8, '0'), sha1 = romSha1.lowercase().ifEmpty { null },
            size = romSize.takeIf { it > 0 }, headerless = false, region = romRegion,
        ),
    ),
)

/** Bỏ ký tự cấm và cắt theo byte UTF-8: tên tệp/thư mục tối đa 255 byte, còn phải chừa " (Việt hóa)", đuôi và ".part". */
fun safeFileName(s: String): String {
    val clean = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim()
    var used = 0
    var end = 0
    while (end < clean.length) {
        val next = end + Character.charCount(clean.codePointAt(end))
        used += clean.substring(end, next).toByteArray(Charsets.UTF_8).size
        if (used > MAX_NAME_BYTES) break
        end = next
    }
    return clean.substring(0, end).trim().ifBlank { "game" }
}
