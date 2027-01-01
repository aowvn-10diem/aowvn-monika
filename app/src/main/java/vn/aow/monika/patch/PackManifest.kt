package vn.aow.monika.patch

import java.io.File
import java.security.MessageDigest
import vn.aow.monika.config.PatchEntry

/* Mục Monika Pack → manifest, và tên tệp đầu ra. Android và Monika PC dùng chung. */

private const val MAX_NAME_BYTES = 180
private const val MAX_PLAIN_PATCH = 8L * 1024 * 1024

/**
 * Bản vá lớn bất thường (có thể chứa gần cả game): hơn 8 MB và hơn 50% cỡ ROM. App chỉ chặn gói dạng 2 (V214);
 * gói dạng 1 vẫn mở như cũ, việc chặn nằm ở trang tạo gói và script dựng, ký.
 */
fun suspiciousPatch(patchBytes: Long, romSize: Long): Boolean =
    patchBytes > MAX_PLAIN_PATCH && romSize > 0 && patchBytes > romSize / 2

/** Tệp ghép ra đúng cỡ và SHA-1 mà gói ghim. Gói dạng 1 không ghim nên luôn đúng. */
fun PatchManifest.outputMatches(out: File): Boolean {
    val want = outputSha1 ?: return true
    if (outputSize != null && out.length() != outputSize) return false
    val digest = MessageDigest.getInstance("SHA-1")
    out.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) } == want
}

fun PatchEntry.packManifest(format: PatchFormat, patchFile: String, patchUrl: String? = null): PatchManifest {
    val pinned = outputSha1.isNotEmpty()
    fun source(crc: String, sha1: String, size: Long, region: String, patch: String) = RomSource(
        crc32 = crc.lowercase().padStart(8, '0'), sha1 = sha1.lowercase().ifEmpty { null },
        size = size.takeIf { it > 0 }, headerless = false, region = region,
        patchSha256 = patch.lowercase().takeIf { pinned },
    )
    return PatchManifest(
        formatVersion = if (pinned) 2 else 1, id = id, game = title, system = system,
        patchFormat = format, patchFile = patchFile, patchSha256 = patchSha256.lowercase(),
        version = version, outputName = safeFileName(title), patchUrl = patchUrl,
        sources = listOf(source(romCrc32, romSha1, romSize, romRegion, patchSha256)) +
            otherRoms.map { source(it.romCrc32, it.romSha1, it.romSize, it.romRegion, it.patchSha256) },
        outputSha1 = outputSha1.lowercase().takeIf { pinned },
        outputSize = outputSize.takeIf { pinned && it > 0 },
    )
}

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
