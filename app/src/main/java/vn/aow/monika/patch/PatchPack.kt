package vn.aow.monika.patch

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipFile
import vn.aow.monika.config.ConfigSignature
import vn.aow.monika.config.isAllowedDownloadHost
import vn.aow.monika.config.isAllowedDownloadPath
import vn.aow.monika.config.isRedirectOnlyDownloadHost

/** Lỗi đọc gói `.monikapatch`: thông điệp tiếng Việt, hiện thẳng cho người chơi. */
class PatchPackException(message: String) : IOException(message)

/**
 * Đọc gói `.monikapatch` (zip gồm đúng `manifest.json` + tệp patch). Mô hình đe dọa: đặc tả mục 7.
 * Gói có thể do người lạ làm nên mọi giới hạn đều kiểm theo số byte đọc thật, không tin số khai trong zip.
 */
object PatchPack {
    /** 2 = nhiều ROM gốc, mỗi bản một đoạn vá trong [PATCHES] (V214). */
    const val FORMAT_VERSION = 2
    const val PATCHES = "patches.bin"
    const val MANIFEST = "manifest.json"
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_PATCH_BYTES = 256L * 1024 * 1024
    const val MAX_SOURCES = 16
    const val MAX_STRING = 256
    /** Số đĩa tối đa cho game nhiều CD. [CHƯA KIỂM] (đặc tả mục 11). */
    const val MAX_DISC = 16
    /** Gốc {} → sources [] → mục {}: sâu hơn là manifest độc. */
    private const val MAX_JSON_DEPTH = 3
    private const val MAX_FILE_NAME_BYTES = 255

    private val TOP_KEYS = setOf(
        "formatVersion", "id", "game", "system", "patchFormat", "patchFile", "patchSha256",
        "version", "outputName", "sources", "patchUrl",
    )
    private val SOURCE_KEYS = setOf("crc32", "sha1", "size", "headerless", "disc", "nameHint")
    private val TOP_KEYS_V2 = TOP_KEYS + setOf("outputSha1", "outputSize")
    private val SOURCE_KEYS_V2 = SOURCE_KEYS + setOf("offset", "length")
    private val HEX = Regex("[0-9a-f]+")
    private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    private const val FORBIDDEN_NAME_CHARS = "/\\:*?\"<>|"

    /**
     * Đọc manifest từ zip. Ném [PatchPackException] khi sai cấu trúc, quá giới hạn, hoặc thiếu trường bắt buộc.
     * [knownSystems]: id hệ máy trong config (null = không kiểm, bộ nối nên truyền). [allowedHosts]: host cho `patchUrl`,
     * chỉ thu hẹp danh sách cứng trong APK (xem [safeUrl]); mặc định rỗng nên `patchUrl` luôn null (bản Play truyền rỗng).
     */
    fun readManifest(
        zip: File,
        knownSystems: Set<String>? = null,
        allowedHosts: Collection<String> = emptyList(),
        publicKeyHex: String = PackSignature.PACK_ED25519_PUBKEY_HEX,
    ): PatchManifest = openZip(zip) { z ->
        val entry = z.getEntry(MANIFEST)?.takeIf { it.name == MANIFEST && !it.isDirectory }
            ?: throw PatchPackException("Gói patch thiếu manifest.json.")
        if (z.size() != 2) throw PatchPackException("Gói patch phải gồm đúng manifest.json và tệp patch.")
        val bytes = z.getInputStream(entry).use { readBounded(it, MAX_MANIFEST_BYTES.toLong(), "manifest.json") }
        val manifest = parseManifest(bytes, knownSystems, allowedHosts)
        checkEntries(z, manifest)
        // Chú thích không giải mã được thì getComment ném IllegalArgumentException: coi như gói chưa ký.
        val trust = PackSignature.check(bytes, runCatching { z.comment }.getOrNull(), publicKeyHex)
        if (trust == PackSignature.Trust.TAMPERED) throw PatchPackException("Gói này mang chữ ký không khớp: nội dung đã bị sửa hoặc bị giả. Hãy tải lại từ nguồn của AowVN.")
        val canVerify = ConfigSignature.loadPublicKey(publicKeyHex) != null
        manifest.copy(signed = if (canVerify) trust == PackSignature.Trust.OFFICIAL else null)
    }

    /** Giải nén đúng tệp patchFile vào thư mục [dest]. Kiểm zip slip, giới hạn kích thước và patchSha256. */
    fun extractPatch(zip: File, manifest: PatchManifest, dest: File): File = extractPatch(zip, manifest, dest, MAX_PATCH_BYTES)

    internal fun extractPatch(zip: File, manifest: PatchManifest, dest: File, maxBytes: Long): File = openZip(zip) { z ->
        checkFileName(manifest.patchFile, "patchFile")
        checkEntries(z, manifest)
        if (!dest.isDirectory && !dest.mkdirs()) throw IOException("Không tạo được thư mục tạm cho bản vá.")
        val root = dest.canonicalFile
        val out = File(root, manifest.patchFile).canonicalFile
        if (out.parentFile != root) throw PatchPackException("Tên tệp patch không hợp lệ.")
        val tmp = File(root, out.name + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            z.getInputStream(z.getEntry(manifest.patchFile)).use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw PatchPackException("Tệp patch vượt giới hạn ${maxBytes / (1024 * 1024)} MB.")
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                }
            }
            if (toHex(digest.digest()) != manifest.patchSha256) throw PatchPackException("Tệp patch không khớp patchSha256 (gói hỏng hoặc bị sửa). Hãy tải lại gói.")
            if (out.exists() && !out.delete()) throw IOException("Không ghi đè được tệp patch cũ.")
            if (!tmp.renameTo(out)) throw IOException("Không ghi được tệp patch.")
            out
        } finally {
            tmp.delete()
        }
    }

    /** Cắt đoạn vá của [source] khỏi [blob] (`patches.bin` đã kiểm SHA-256) ra tệp [dest]. */
    fun slice(blob: File, source: RomSource, dest: File): File {
        RandomAccessFile(blob, "r").use { raf ->
            if (source.length <= 0 || source.offset < 0 || source.offset > raf.length() - source.length) {
                throw PatchPackException("Gói patch hỏng: đoạn vá nằm ngoài $PATCHES.")
            }
            raf.seek(source.offset)
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var left = source.length
                while (left > 0) {
                    val n = raf.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                    if (n < 0) throw PatchPackException("Gói patch hỏng: $PATCHES bị cụt.")
                    out.write(buf, 0, n)
                    left -= n
                }
            }
        }
        return dest
    }

    // ---------- manifest ----------

    internal fun parseManifest(bytes: ByteArray, knownSystems: Set<String>?, allowedHosts: Collection<String>): PatchManifest {
        if (bytes.size > MAX_MANIFEST_BYTES) throw PatchPackException("manifest.json vượt 64 KB.")
        val text = decodeUtf8(bytes).removePrefix("﻿")
        if (jsonDepth(text) > MAX_JSON_DEPTH) throw PatchPackException("manifest.json lồng quá sâu.")
        val root = try {
            Json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw PatchPackException("manifest.json không phải JSON hợp lệ.")
        } as? JsonObject ?: throw PatchPackException("manifest.json phải là một đối tượng JSON.")

        // Đọc formatVersion trước: bản mới hơn có thể có trường mà bản này chưa biết.
        val formatVersion = root.int("formatVersion") ?: throw missing("formatVersion")
        if (formatVersion > FORMAT_VERSION) throw PatchPackException("Gói patch cần Monika mới hơn. Hãy cập nhật Monika.")
        if (formatVersion < 1) throw PatchPackException("formatVersion không hợp lệ.")
        val multi = formatVersion >= 2
        root.keys.firstOrNull { it !in if (multi) TOP_KEYS_V2 else TOP_KEYS }?.let { throw PatchPackException("manifest.json có trường lạ: ${it.take(32)}") }

        val id = root.str("id") ?: throw missing("id")
        if (!ID.matches(id)) throw PatchPackException("id không hợp lệ.")
        val system = root.str("system") ?: throw missing("system")
        if (knownSystems != null && system !in knownSystems) throw PatchPackException("Monika chưa hỗ trợ hệ máy \"${system.take(32)}\".")
        val formatName = root.str("patchFormat") ?: throw missing("patchFormat")
        val format = PatchFormat.entries.firstOrNull { it.name == formatName.uppercase() }
            ?: throw PatchPackException("Định dạng patch \"${formatName.take(16)}\" chưa hỗ trợ.")
        val patchFile = root.str("patchFile") ?: throw missing("patchFile")
        checkFileName(patchFile, "patchFile")
        if (patchFile == MANIFEST) throw PatchPackException("patchFile không hợp lệ.")
        val outputName = root.str("outputName") ?: throw missing("outputName")
        checkFileName(outputName, "outputName")

        val sourcesEl = root["sources"] as? JsonArray ?: throw missing("sources")
        if (sourcesEl.isEmpty()) throw PatchPackException("sources phải có ít nhất 1 ROM gốc.")
        if (sourcesEl.size > MAX_SOURCES) throw PatchPackException("sources quá nhiều mục (tối đa $MAX_SOURCES).")
        val sources = sourcesEl.map { parseSource(it, multi) }
        val discs = sources.map { it.disc }.toSortedSet()
        if (discs != (1..discs.last()).toSortedSet()) throw PatchPackException("Số đĩa trong sources phải liên tục từ 1.")

        val outputSha1 = if (multi) root.hash("outputSha1", 40) ?: throw missing("outputSha1") else null
        val outputSize = if (multi) root.long("outputSize") ?: throw missing("outputSize") else null
        if (outputSize != null) {
            if (outputSize <= 0) throw PatchPackException("outputSize không hợp lệ.")
            if (patchFile != PATCHES) throw PatchPackException("patchFile của gói dạng 2 phải là $PATCHES.")
            if (discs.last() != 1) throw PatchPackException("Gói dạng 2 chưa hỗ trợ game nhiều đĩa.")
            if (sources.any { suspiciousPatch(it.length, it.size?.takeIf { s -> s > 0 } ?: outputSize) }) {
                throw PatchPackException("Gói này có bản vá lớn bất thường nên Monika không dùng.")
            }
        }

        return PatchManifest(
            formatVersion = formatVersion,
            id = id,
            game = root.str("game") ?: throw missing("game"),
            system = system,
            patchFormat = format,
            patchFile = patchFile,
            patchSha256 = root.hash("patchSha256", 64) ?: throw missing("patchSha256"),
            version = root.str("version") ?: throw missing("version"),
            outputName = outputName,
            sources = sources,
            patchUrl = root.str("patchUrl")?.let { safeUrl(it, allowedHosts) },
            outputSha1 = outputSha1,
            outputSize = outputSize,
        )
    }

    private fun parseSource(el: JsonElement, multi: Boolean): RomSource {
        val o = el as? JsonObject ?: throw PatchPackException("Mỗi mục sources phải là đối tượng JSON.")
        o.keys.firstOrNull { it !in if (multi) SOURCE_KEYS_V2 else SOURCE_KEYS }?.let { throw PatchPackException("sources có trường lạ: ${it.take(32)}") }
        val crc32 = o.hash("crc32", 8)
        val sha1 = o.hash("sha1", 40)
        if (crc32 == null && sha1 == null) throw PatchPackException("Mỗi ROM gốc cần crc32 hoặc sha1.")
        val size = o.long("size")
        if (size != null && size < 0) throw PatchPackException("size không hợp lệ.")
        val disc = o.int("disc") ?: 1
        if (disc !in 1..MAX_DISC) throw PatchPackException("disc phải từ 1 đến $MAX_DISC.")
        val offset = if (multi) o.long("offset") ?: throw missing("offset") else 0L
        val length = if (multi) o.long("length") ?: throw missing("length") else 0L
        if (multi && (offset < 0 || length <= 0 || length > MAX_PATCH_BYTES || offset > MAX_PATCH_BYTES - length)) {
            throw PatchPackException("offset/length của bản vá không hợp lệ.")
        }
        return RomSource(
            offset = offset,
            length = length,
            crc32 = crc32,
            sha1 = sha1,
            size = size,
            headerless = o.bool("headerless") ?: false,
            disc = disc,
            nameHint = o.str("nameHint") ?: "",
        )
    }

    /**
     * Cùng luật với `PatchEntry.safePatchUrl` (#767) và mọi URL tải gói khác của app: chỉ `https://`, không userinfo,
     * không ghi cổng, host nằm trong danh sách cứng của APK ([isAllowedDownloadHost], không phải host chỉ dùng làm
     * đích redirect), đường dẫn đúng tiền tố chủ sở hữu ([isAllowedDownloadPath]). [allowedHosts] (config) chỉ thu hẹp
     * danh sách đó, không mở rộng được; rỗng thì luôn null (bản Play). Sai thì bỏ qua (null), không từ chối cả gói.
     */
    internal fun safeUrl(url: String, allowedHosts: Collection<String>): String? {
        if (allowedHosts.isEmpty()) return null
        val uri = try { URI(url) } catch (e: Exception) { return null }
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port != -1) return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in allowedHosts.map { it.lowercase() }) return null
        if (!isAllowedDownloadHost(host) || isRedirectOnlyDownloadHost(host)) return null
        val path = uri.normalize().path.orEmpty()
        if (!isAllowedDownloadPath(host, path) || path.contains("..")) return null
        return url
    }

    // ---------- zip ----------

    private inline fun <T> openZip(zip: File, block: (ZipFile) -> T): T {
        if (!zip.isFile) throw PatchPackException("Không mở được gói patch.")
        if (zip.length() > MAX_PATCH_BYTES + MAX_MANIFEST_BYTES + 1024 * 1024) throw PatchPackException("Gói patch quá lớn.")
        val z = try {
            ZipFile(zip)
        } catch (e: ZipException) {
            throw PatchPackException("Gói patch hỏng hoặc không phải tệp zip.")
        }
        return try {
            z.use(block)
        } catch (e: ZipException) {
            // Android 14+ ném ZipException cho tên mục có `..` hoặc `/` đầu (zip slip): coi là gói hỏng.
            throw PatchPackException("Gói patch hỏng hoặc có mục không hợp lệ.")
        }
    }

    /** Đúng 2 mục: manifest.json và patchFile, không thư mục, không tên trùng hay đường dẫn. */
    private fun checkEntries(z: ZipFile, manifest: PatchManifest) {
        if (z.size() != 2) throw PatchPackException("Gói patch phải gồm đúng manifest.json và tệp patch.")
        val names = z.entries().asSequence().map { it.name to it.isDirectory }.toList()
        val expected = setOf(MANIFEST, manifest.patchFile)
        if (names.any { it.second } || names.map { it.first }.toSet() != expected) {
            throw PatchPackException("Gói patch có mục lạ ngoài manifest.json và ${manifest.patchFile}.")
        }
    }

    private fun readBounded(input: InputStream, max: Long, what: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw PatchPackException("$what vượt giới hạn ${max / 1024} KB.")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ---------- kiểm giá trị ----------

    private fun checkFileName(name: String, field: String) {
        val bad = name.isBlank() || name == "." || name == ".." || name.startsWith(".") || name.endsWith(".part") ||
            name.any { it.code < 0x20 || it.code == 0x7F || it in FORBIDDEN_NAME_CHARS } ||
            name.toByteArray(Charsets.UTF_8).size > MAX_FILE_NAME_BYTES
        if (bad) throw PatchPackException("$field không phải tên tệp hợp lệ.")
    }

    private fun decodeUtf8(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        throw PatchPackException("manifest.json phải là UTF-8.")
    }

    /** Độ sâu lồng {} [] lớn nhất, bỏ qua ký tự trong chuỗi. */
    internal fun jsonDepth(text: String): Int {
        var depth = 0; var max = 0; var inString = false; var escape = false
        for (c in text) {
            if (inString) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{', '[' -> { depth++; if (depth > max) max = depth }
                '}', ']' -> depth--
            }
        }
        return max
    }

    private fun missing(field: String) = PatchPackException("manifest.json thiếu trường $field.")

    private fun JsonObject.prim(key: String): JsonPrimitive? = when (val v = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> v
        else -> throw PatchPackException("Trường $key sai kiểu.")
    }

    private fun JsonObject.str(key: String): String? {
        val p = prim(key) ?: return null
        if (!p.isString) throw PatchPackException("Trường $key phải là chuỗi.")
        val s = p.content
        if (s.length > MAX_STRING) throw PatchPackException("Trường $key quá dài (tối đa $MAX_STRING ký tự).")
        if (s.any { it.code < 0x20 }) throw PatchPackException("Trường $key có ký tự điều khiển.")
        return s
    }

    private fun JsonObject.long(key: String): Long? {
        val p = prim(key) ?: return null
        if (p.isString) throw PatchPackException("Trường $key phải là số.")
        return p.longOrNull ?: throw PatchPackException("Trường $key phải là số nguyên.")
    }

    private fun JsonObject.int(key: String): Int? = long(key)?.let {
        if (it < Int.MIN_VALUE || it > Int.MAX_VALUE) throw PatchPackException("Trường $key quá lớn.")
        it.toInt()
    }

    private fun JsonObject.bool(key: String): Boolean? {
        val p = prim(key) ?: return null
        if (p.isString) throw PatchPackException("Trường $key phải là true/false.")
        return p.booleanOrNull ?: throw PatchPackException("Trường $key phải là true/false.")
    }

    /** Hash hex đúng [length] ký tự; nhận chữ hoa nhưng trả chữ thường. */
    private fun JsonObject.hash(key: String, length: Int): String? {
        val s = str(key)?.lowercase() ?: return null
        if (s.length != length || !HEX.matches(s)) throw PatchPackException("Trường $key phải là $length ký tự hex.")
        return s
    }

    internal fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0xF])
        }
        return sb.toString()
    }
}
