package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.ghep.GameArt
import vn.aow.monika.ghep.PackFile
import vn.aow.monika.patch.PatchApplier
import vn.aow.monika.patch.PatchFormats
import vn.aow.monika.patch.PatchManifest
import vn.aow.monika.patch.PatchMatcher
import vn.aow.monika.patch.RomHash
import vn.aow.monika.patch.RomInfo
import vn.aow.monika.patch.RomResize
import vn.aow.monika.patch.SeekableSource
import vn.aow.monika.patch.PatchFormat
import vn.aow.monika.patch.outputMatches
import vn.aow.monika.patch.packManifest
import vn.aow.monika.patch.suspiciousPatch
import vn.aow.monika.patch.safeFileName
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.GhepText
import vn.aow.monika.ui.ghep.RomRegion
import vn.aow.monika.ui.ghep.WantedRom
import vn.aow.monika.ui.ghep.WrongRom
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Tệp ROM khớp gói. @param inZip tên tệp game nằm trong [file] khi [file] là .zip.
 * @param resizeTo ROM khớp nhờ cắt/đệm 0xFF: cỡ đã kiểm, bản vá áp lên đúng cỡ này.
 */
data class PcRom(val file: File, val inZip: String? = null, val patchSha256: String? = null, val resizeTo: Long? = null) {
    val name: String get() = if (inZip == null) file.name else "${inZip.substringAfterLast('/')} (trong ${file.name})"
}

data class PackScan(val found: List<PcRom> = emptyList(), val wrong: List<WrongRom> = emptyList())

/**
 * Monika Pack trên PC: cạnh MonikaPC.exe có `monika-pack.json` và `monika-patch/<sha256>`. Gói không chứa game.
 * Bản ghép là tệp mới; tệp game của người chơi chỉ được đọc.
 */
class PcPack internal constructor(
    val entry: PatchEntry,
    private val manifest: PatchManifest,
    private val patch: File,
    internal val extensions: Set<String>,
    /** Gói dạng 2: tệp vá và định dạng theo SHA-256. */
    private val parts: Map<String, Pair<File, PatchFormat>> = emptyMap(),
) {
    val wanted: List<WantedRom> = manifest.sources.map {
        WantedRom(it.nameHint, it.crc32, it.sha1, it.size, it.disc, RomRegion.label(it.region, it.nameHint))
    }

    private val accepts = PatchMatcher.accepts(manifest)
    private val names = listOf(manifest.game) + manifest.sources.map { GameArt.stem(it.nameHint) }.filter { it.isNotBlank() }

    private fun sameName(path: String) = GameArt.sameGame(GameArt.stem(path.substringAfterLast('/')), names)

    /** Người chơi chọn thẳng một tệp: đúng bản thì có trong `found`, không thì nói vì sao. */
    fun check(file: File): PackScan {
        if (file.extension.equals("zip", ignoreCase = true)) {
            val found = inZip(file) ?: resizedInZip(file, anyName = true)
            return if (found != null) PackScan(found = listOf(found))
            else PackScan(wrong = listOf(WrongRom(file.name, WrongRom.Reason.ARCHIVE)))
        }
        if (!accepts(file.name, file.length())) {
            val (rom, crc) = runCatching { resized(file) }.getOrElse { throw GhepException("Không mở được ROM.") }
            return if (rom != null) PackScan(found = listOf(rom))
            else PackScan(wrong = listOf(WrongRom(file.name, WrongRom.Reason.SIZE, crc ?: crcOf(file))))
        }
        val info = runCatching { file.inputStream().use { RomHash.hash(it, file.length(), file.name, file.path) } }
            .getOrElse { throw GhepException("Không mở được ROM.") }
        val source = sourceFor(info)
        return if (source != null) PackScan(found = listOf(PcRom(file, patchSha256 = source.patchSha256)))
        else PackScan(wrong = listOf(WrongRom(file.name, WrongRom.Reason.HASH, info.crc32)))
    }

    /**
     * Tìm trong các thư mục [roots]. Chỉ băm tệp đúng đuôi (hoặc .zip) và đúng cỡ. [stop] = người chơi bấm dừng.
     * Không thấy thì mới thử đưa tệp lệch cỡ của đúng game này về cỡ gói khai ([RomResize]).
     */
    fun find(roots: List<File>, stop: () -> Boolean = { false }): PackScan {
        val offSize = mutableListOf<File>()
        val zips = mutableListOf<File>()
        val first = filesIn(roots).takeWhile { !stop() }.mapNotNull { file ->
            runCatching {
                when {
                    file.extension.equals("zip", ignoreCase = true) -> PackScan(found = listOfNotNull(inZip(file).also { if (it == null) zips += file }))
                    accepts(file.name, file.length()) -> check(file)
                    else -> null.also { if (file.length() > 0 && sameName(file.name) && !patched(file)) offSize += file }
                }
            }.getOrNull()
        }.toList()
        val found = first.flatMap { it.found }
        if (found.isNotEmpty()) return PackScan(found)
        return findResized(offSize, zips, first.flatMap { it.wrong }, stop)
    }

    /** Các tệp có thể là game của gói: đúng đuôi, hoặc .zip. */
    private fun filesIn(roots: List<File>): Sequence<File> = roots.asSequence().filter { it.isDirectory }.flatMap { root ->
        root.walkTopDown().maxDepth(MAX_DEPTH).onEnter { !it.isHidden || it == root }.filter { it.isFile }
    }.distinctBy { it.absolutePath }.filter { file -> file.extension.lowercase().let { it == "zip" || it in extensions } }

    private fun findResized(offSize: List<File>, zips: List<File>, wrongSoFar: List<WrongRom>, stop: () -> Boolean): PackScan {
        val found = mutableListOf<PcRom>()
        val wrong = wrongSoFar.toMutableList()
        for (file in offSize.asSequence().takeWhile { !stop() }) {
            val (rom, crc) = runCatching { resized(file) }.getOrNull() ?: continue
            if (rom != null) found += rom
            else wrong += WrongRom(file.name, WrongRom.Reason.SIZE, crc ?: crcOf(file).takeIf { wrong.size < GhepText.MAX_WRONG_SHOWN })
        }
        zips.asSequence().takeWhile { !stop() }.mapNotNullTo(found) { resizedInZip(it, anyName = false) }
        return PackScan(found, if (found.isEmpty()) wrong.distinct() else emptyList())
    }

    /** Bản Monika đã ghép thì không phải ROM gốc. */
    private fun patched(file: File) = file.parentFile?.name?.contains("(Việt hóa") == true

    private fun crcOf(file: File): String? =
        runCatching { file.inputStream().use { RomHash.hash(it, file.length(), file.name, file.path) }.crc32 }.getOrNull()

    /** Tệp lệch cỡ: khớp sau khi cắt/đệm thì trả ROM; kèm CRC32 của tệp như đang có (null = chưa đọc). */
    private fun resized(file: File): Pair<PcRom?, String?> {
        val targets = SeekableSource.of(file).use { RomResize.targets(manifest, it) }
        if (targets.isEmpty()) return null to null
        val result = file.inputStream().use { RomResize.read(manifest, it, targets, file.name, file.path) }
        val rom = result.rom?.let { PcRom(file, patchSha256 = sourceFor(it)?.patchSha256, resizeTo = it.size) }
        return rom to result.crc32
    }

    private fun resizedInZip(file: File, anyName: Boolean): PcRom? = runCatching {
        openZip(file).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in extensions && !accepts(it.name, it.size) }
                .filter { anyName || sameName(it.name) || sameName(file.name) }
                .firstNotNullOfOrNull { e ->
                    val targets = RomResize.targets(manifest, e.size)
                    if (targets.isEmpty()) return@firstNotNullOfOrNull null
                    zip.getInputStream(e).use { RomResize.read(manifest, it, targets, e.name, file.path) }.rom
                        ?.let { PcRom(file, e.name, sourceFor(it)?.patchSha256, it.size) }
                }
        }
    }.getOrNull()

    private fun sourceFor(info: RomInfo) = manifest.sources.firstOrNull { PatchMatcher.matches(it, info) }

    private fun inZip(file: File): PcRom? = runCatching {
        openZip(file).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in extensions && accepts(it.name, it.size) }
                .firstNotNullOfOrNull { e ->
                    sourceFor(zip.getInputStream(e).use { RomHash.hash(it, e.size, e.name, file.path) })
                        ?.let { PcRom(file, e.name, it.patchSha256) }
                }
        }
    }.getOrNull()

    /** Ghép [rom] thành tệp mới trong một thư mục mới dưới [games]. */
    fun apply(rom: PcRom, games: File, onProgress: (Int) -> Unit = {}): File {
        var dir = File(games, "${safeFileName(entry.title)} (Việt hóa)")
        var n = 2
        while (dir.exists()) dir = File(games, "${safeFileName(entry.title)} (Việt hóa $n)").also { n++ }
        if (!dir.mkdirs()) throw GhepException("Không tạo được thư mục cho bản đã ghép.")
        val ext = (rom.inZip ?: rom.file.name).substringAfterLast('.', "")
        val out = File(dir, safeFileName(entry.title) + if (ext.isEmpty()) "" else ".$ext")
        val unpacked = rom.inZip?.let { File(dir, "goc.tam") }
        var ok = false
        try {
            if (unpacked != null) unzip(rom, unpacked)
            val (file, format) = rom.patchSha256?.let { parts[it] } ?: (patch to manifest.patchFormat)
            SeekableSource.of(unpacked ?: rom.file).use { raw ->
                PatchApplier.apply(rom.resizeTo?.let { raw.resize(it) } ?: raw, file, out, format, onProgress)
            }
            if (!manifest.outputMatches(out)) throw GhepException(GhepText.WRONG_OUTPUT)
            ok = true
            return out
        } catch (e: vn.aow.monika.patch.PatchException) {
            throw GhepException(e.message ?: "Ghép không thành công.")
        } catch (e: IOException) {
            throw GhepException("Không ghép được: lỗi đọc hoặc ghi tệp. Kiểm tra dung lượng trống rồi thử lại.")
        } finally {
            unpacked?.delete()
            if (!ok) dir.deleteRecursively()
        }
    }

    private fun unzip(rom: PcRom, to: File) = openZip(rom.file).use { zip: ZipFile ->
        val e = zip.getEntry(rom.inZip) ?: throw IOException("Mục trong tệp nén đã mất.")
        zip.getInputStream(e).use { input -> to.outputStream().use { input.copyTo(it) } }
    }

    /** Ghép xong và bản ghép còn đó thì lần mở sau vào thẳng Thư viện; mất bản ghép thì hiện lại màn ghép. */
    fun isDone(data: PcData): Boolean = doneFile(data).let { list ->
        list.isFile && list.readLines().any { it.startsWith("$key\t") && File(it.substring(key.length + 1)).isFile }
    }

    fun markDone(data: PcData, out: File) {
        doneFile(data).appendText("$key\t${out.absolutePath}\n")
    }

    private val key get() = "${entry.id}@${entry.version}"
    private fun doneFile(data: PcData) = File(data.dir, "goi-da-ghep.txt")

    @Serializable
    private data class Systems(val systems: List<PcSystem> = emptyList())

    companion object {
        private const val MAX_DEPTH = 4

        /** Thư mục chứa MonikaPC.exe (jpackage đặt `jpackage.app-path`); chạy từ Gradle thì là thư mục làm việc. */
        fun appDir(): File = System.getProperty("jpackage.app-path")?.let { File(it).parentFile }
            ?: File(System.getProperty("user.dir"))

        private fun extensionsOf(system: String): Set<String> {
            val text = PcPack::class.java.getResourceAsStream("/monika-config.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return emptySet()
            return Json { ignoreUnknownKeys = true }.decodeFromString(Systems.serializer(), text).systems
                .firstOrNull { it.id == system }?.extensions.orEmpty().map { it.lowercase() }.filter { it != "zip" }.toSet()
        }

        /**
         * Mọi mục của gói, theo thứ tự trong tệp; rỗng khi [dir] không phải Monika Pack.
         * Gói hỏng thì ném [GhepException] với lời để hiện cho người chơi.
         */
        fun loadAll(dir: File): List<PcPack> {
            val json = File(dir, PackFile.ASSET).takeIf { it.isFile } ?: return emptyList()
            val entries = PackFile.parse(json.takeIf { it.length() <= PackFile.MAX_BYTES }?.readText())
            if (entries.isEmpty()) throw GhepException("Gói Việt hóa hỏng. Hãy tải lại gói.")
            return entries.map { load(dir, it) }
        }

        private fun load(dir: File, entry: PatchEntry): PcPack {
            val (patch, format) = loadPatch(dir, entry.patchSha256)
            if (entry.outputSha1.isEmpty()) return PcPack(entry, entry.packManifest(format, patch.name), patch, extensionsOf(entry.system))
            val manifest = entry.packManifest(format, patch.name)
            val parts = manifest.sources.associate { it.patchSha256!! to loadPatch(dir, it.patchSha256!!) }
            if (manifest.sources.any { suspiciousPatch(parts.getValue(it.patchSha256!!).first.length(), it.size ?: entry.outputSize) }) {
                throw GhepException("Gói này có bản vá lớn bất thường nên Monika không dùng.")
            }
            return PcPack(entry, manifest, patch, extensionsOf(entry.system), parts)
        }

        private fun loadPatch(dir: File, sha256Hex: String): Pair<File, PatchFormat> {
            val sha = sha256Hex.lowercase()
            if (!Regex("[0-9a-f]{64}").matches(sha)) throw GhepException("Bản vá này thiếu mã kiểm tra toàn vẹn nên Monika không dùng.")
            val patch = File(dir, "monika-patch/$sha")
            if (!patch.isFile || patch.length() > MAX_PATCH_BYTES || sha256(patch) != sha) throw GhepException(GhepText.PACKED_MISMATCH)
            val head = patch.inputStream().use { it.readNBytes(16) }
            val format = PatchFormats.detect(head) ?: throw GhepException(PatchFormats.unsupportedMessage(head))
            return patch to format
        }

        private const val MAX_PATCH_BYTES = 256L * 1024 * 1024

        private fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
