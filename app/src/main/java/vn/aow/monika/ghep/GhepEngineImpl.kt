package vn.aow.monika.ghep

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.aow.monika.BuildConfig
import vn.aow.monika.config.ALLOWED_DOWNLOAD_HOSTS
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameStorage
import vn.aow.monika.patch.MatchResult
import vn.aow.monika.patch.PatchApplier
import vn.aow.monika.patch.PatchException
import vn.aow.monika.patch.PatchFormat
import vn.aow.monika.patch.PatchFormats
import vn.aow.monika.patch.PatchManifest
import vn.aow.monika.patch.PatchMatcher
import vn.aow.monika.patch.PatchPack
import vn.aow.monika.patch.PatchPackException
import vn.aow.monika.patch.RomHash
import vn.aow.monika.patch.RomIndex
import vn.aow.monika.patch.RomInfo
import vn.aow.monika.patch.RomSource
import vn.aow.monika.patch.SeekableSource
import vn.aow.monika.ui.ghep.FoundRom
import vn.aow.monika.ui.ghep.GhepEngine
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.PatchInfo
import vn.aow.monika.ui.ghep.WantedRom
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

private const val MAX_NAME_BYTES = 180

/**
 * Bộ nối giao diện G2 với lõi G1/G1b (thư mục patch: PatchPack, RomIndex, PatchMatcher, PatchApplier).
 *
 * - Gói `.monikapatch` hoặc mục `patches` (config/Pack: hash + URL) → cùng một [PatchManifest] nội bộ.
 * - Quét ROM trong Thư viện + thư mục người chơi chọn; không gửi hash ra ngoài, không gọi Worker.
 * - Tải patch chỉ cho mục đã qua [PatchEntry.safePatchUrl] (bản Play không tải).
 * - Ghi tệp MỚI trong thư mục game mới; ROM gốc không bị đụng.
 * Chỉ một lượt mở tại một thời điểm (điều khiển bởi GhepController) nên trạng thái giữ trong [loaded].
 */
class GhepEngineImpl(
    private val context: Context,
    private val config: ConfigRepository,
    private val http: OkHttpClient,
    private val allowDownload: Boolean = BuildConfig.APK_DOWNLOAD_ALLOWED,
) : GhepEngine {

    private class Loaded(val manifest: PatchManifest, val patch: File, val isZip: Boolean) {
        var matches: Map<String, RomSource> = emptyMap()
    }

    @Volatile private var loaded: Loaded? = null

    private fun workDir(): File = File(context.cacheDir, "ghep").apply { mkdirs() }

    override suspend fun open(source: Uri): PatchInfo = withContext(Dispatchers.IO) {
        clear()
        val dir = workDir()
        val tmp = File(dir, "goi.monikapatch")
        try {
            copyBounded(source, tmp, PatchPack.MAX_PATCH_BYTES + PatchPack.MAX_MANIFEST_BYTES + 1024)
            val head = tmp.inputStream().use { ByteArray(4).also { b -> it.read(b) } }
            if (!head.contentEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04))) {
                tmp.delete()
                throw GhepException("Đây là tệp vá trần, không kèm mã hash ROM. Hãy mở menu ⋯ của game trong Thư viện để chọn ROM rồi vá.")
            }
            val manifest = PatchPack.readManifest(tmp, config.current.systems.map { it.id }.toSet(), allowedHosts())
            if (manifest.sources.map { it.disc }.toSet().size > 1) throw GhepException("Game nhiều đĩa: bản này chưa hỗ trợ ghép trong ứng dụng.")
            loaded = Loaded(manifest, tmp, isZip = true)
            info(manifest).copy(signed = manifest.signed)
        } catch (e: PatchPackException) {
            tmp.delete()
            throw GhepException(e.message ?: "Gói patch không hợp lệ.")
        } catch (e: GhepException) {
            throw e
        } catch (e: IOException) {
            tmp.delete()
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "mo-goi", e, tmp.name, expected = { it is PatchException })
            throw GhepException("Không đọc được gói patch.")
        }
    }

    override suspend fun openEntry(entry: PatchEntry): PatchInfo = withContext(Dispatchers.IO) {
        clear()
        val url = entry.safePatchUrl(allowDownload)
            ?: throw GhepException(
                if (!allowDownload) "Bản ứng dụng này không tự tải bản vá. Hãy mở tệp bản vá bạn đã có."
                else "Bản vá này chưa có đường tải hợp lệ.",
            )
        // Đặc tả G0: patchSha256 BẮT BUỘC. Thiếu thì không tải, không ghép.
        if (!Regex("[0-9a-fA-F]{64}").matches(entry.patchSha256)) throw GhepException("Bản vá này thiếu mã kiểm tra toàn vẹn nên Monika không dùng.")
        val patch = File(workDir(), "tai-ve.patch")
        try {
            download(url, patch, PatchPack.MAX_PATCH_BYTES)
            if (sha256(patch) != entry.patchSha256.lowercase()) {
                patch.delete()
                throw GhepException("Tệp bản vá tải về không khớp mã kiểm tra. Hãy thử lại sau.")
            }
            val head = PatchFormats.readHead(patch)
            val format = PatchFormats.detect(head) ?: throw GhepException(PatchFormats.unsupportedMessage(head))
            val manifest = PatchManifest(
                formatVersion = 1, id = entry.id, game = entry.title, system = entry.system,
                patchFormat = format, patchFile = patch.name, patchSha256 = entry.patchSha256.lowercase(),
                version = entry.version, outputName = safeName(entry.title), patchUrl = url,
                sources = listOf(RomSource(crc32 = entry.romCrc32.lowercase().padStart(8, '0'), sha1 = entry.romSha1.lowercase().ifEmpty { null },
                    size = entry.romSize.takeIf { it > 0 }, headerless = false)),
            )
            loaded = Loaded(manifest, patch, isZip = false)
            info(manifest)
        } catch (e: GhepException) {
            throw e
        } catch (e: IOException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "tai-ban-va", e, entry.id)
            throw GhepException("Không tải được bản vá. Kiểm tra mạng rồi thử lại.")
        }
    }

    override suspend fun findRoms(info: PatchInfo, extraRoots: List<Uri>, onProgress: (Int) -> Unit): List<FoundRom> {
        val l = loaded ?: throw GhepException("Chưa mở gói patch.")
        val roots = listOf(Uri.fromFile(GameStorage.games(context))) + extraRoots
        val roms = RomIndex.scan(context, roots, onProgress, PatchMatcher.accepts(l.manifest))
        val result = PatchMatcher.match(l.manifest, roms)
        val hits: List<RomInfo> = when (result) {
            is MatchResult.Found -> listOf(result.rom)
            is MatchResult.Ambiguous -> result.candidates
            is MatchResult.NotFound -> emptyList()
        }
        l.matches = hits.mapNotNull { rom -> l.manifest.sources.firstOrNull { PatchMatcher.matches(it, rom) }?.let { rom.uri to it } }.toMap()
        return hits.map { FoundRom(it.uri, it.name, it.size) }
    }

    override suspend fun apply(info: PatchInfo, rom: FoundRom): String = withContext(Dispatchers.IO) {
        val l = loaded ?: throw GhepException("Chưa mở gói patch.")
        val source = l.matches[rom.uri] ?: throw GhepException("ROM này không khớp bản vá.")
        val m = l.manifest
        val games = GameStorage.games(context)
        var dir = File(games, "${safeName(m.game)} (Việt hóa)")
        var n = 2
        while (dir.exists()) dir = File(games, "${safeName(m.game)} (Việt hóa $n)").also { n++ }
        if (!dir.mkdirs()) throw GhepException("Không tạo được thư mục cho bản đã ghép.")
        // Mục config/Pack không khai tên tệp đầu ra: giữ đuôi của ROM gốc, không thì Thư viện không nhận ra hệ máy.
        val outputName = if (l.isZip) m.outputName else outputNameFor(m.game, rom.name)
        var ok = false
        try {
            val patchFile = if (l.isZip) PatchPack.extractPatch(l.patch, m, workDir()) else l.patch
            openSource(Uri.parse(rom.uri)).use { raw ->
                // Cỡ header theo quy tắc đặc tả mục 4 (SNES: size % 1024 == 512 → 512 byte; iNES → 16 byte), không dựa vào `source.size` vì có thể không khai.
                val src = if (source.headerless) raw.slice(headerBytes(raw.size)) else raw
                PatchApplier.apply(src, patchFile, File(dir, outputName), m.patchFormat)
            }
            GameMeta.write(dir, GameMeta(title = "${m.game} (Việt hóa)", labels = listOfNotNull(m.system.takeIf { it.isNotBlank() })))
            ok = true
            PackLaunch.markDone(context, m.id, m.version)
            "Đã ghép bản Việt hóa. Game \"${dir.name}\" đã có trong Thư viện, ROM gốc giữ nguyên."
        } catch (e: PatchException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "ap-ban-va", e, m.id, expected = { it is PatchException })
            throw GhepException(e.message ?: "Ghép không thành công.")
        } catch (e: PatchPackException) {
            throw GhepException(e.message ?: "Gói patch không hợp lệ.")
        } catch (e: IOException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "doc-ghi", e, m.id)
            throw GhepException("Không ghép được: lỗi đọc hoặc ghi tệp. Kiểm tra dung lượng trống rồi thử lại.")
        } finally {
            if (!ok) dir.deleteRecursively()
        }
    }

    private fun headerBytes(romSize: Long): Long =
        if (romSize % 1024 == RomHash.SNES_HEADER.toLong()) RomHash.SNES_HEADER.toLong() else RomHash.NES_HEADER.toLong()

    private fun clear() {
        loaded = null
        runCatching { workDir().listFiles()?.forEach { it.delete() } }
    }

    private fun info(m: PatchManifest) = PatchInfo(
        id = m.id, game = m.game, system = m.system, version = m.version, outputName = m.outputName,
        wanted = m.sources.map { WantedRom(it.nameHint, it.crc32, it.sha1, it.size, it.disc) },
    )

    /** Host `patchUrl` trong gói: bản Play không tải nên truyền rỗng (patchUrl luôn null). */
    private fun allowedHosts(): List<String> = if (allowDownload) ALLOWED_DOWNLOAD_HOSTS.toList() else emptyList()

    private fun outputNameFor(game: String, romName: String): String {
        val ext = romName.substringAfterLast('.', "")
        return if (ext.isEmpty()) safeName(game) else "${safeName(game)}.$ext"
    }

    /** Bỏ ký tự cấm và cắt theo byte UTF-8: tên tệp/thư mục tối đa 255 byte, còn phải chừa " (Việt hóa)", đuôi và ".part". */
    private fun safeName(s: String): String {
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

    private fun openSource(uri: Uri): SeekableSource = when (uri.scheme) {
        "file" -> SeekableSource.of(File(uri.path ?: throw GhepException("Đường dẫn ROM không hợp lệ.")))
        else -> {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw GhepException("Không mở được ROM.")
            val stream = FileInputStream(pfd.fileDescriptor)
            SeekableSource.of(stream.channel, owner = java.io.Closeable { runCatching { stream.close() }; runCatching { pfd.close() } })
        }
    }

    private fun copyBounded(src: Uri, dest: File, max: Long) {
        val input = context.contentResolver.openInputStream(src) ?: throw GhepException("Không mở được tệp.")
        input.use { i ->
            dest.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > max) { dest.delete(); throw GhepException("Tệp quá lớn.") }
                    o.write(buf, 0, n)
                }
            }
        }
    }

    private fun download(url: String, dest: File, max: Long) {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("Phản hồi rỗng")
            body.byteStream().use { i ->
                dest.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) { dest.delete(); throw GhepException("Tệp bản vá quá lớn.") }
                        o.write(buf, 0, n)
                    }
                }
            }
        }
    }

    private fun sha256(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }
}
