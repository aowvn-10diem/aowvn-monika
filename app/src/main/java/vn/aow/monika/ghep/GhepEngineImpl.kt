package vn.aow.monika.ghep

import vn.aow.monika.ui.ghep.GhepText
import vn.aow.monika.patch.safeFileName
import vn.aow.monika.patch.packManifest
import vn.aow.monika.patch.outputMatches
import vn.aow.monika.patch.suspiciousPatch
import vn.aow.monika.config.safePatchUrl
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.aow.monika.BuildConfig
import vn.aow.monika.config.ALLOWED_DOWNLOAD_HOSTS
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.BoxArts
import vn.aow.monika.library.DeviceScanner
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameStorage
import vn.aow.monika.library.MultiPart
import vn.aow.monika.library.NdsBanner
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
import vn.aow.monika.patch.RomResize
import vn.aow.monika.patch.RomSource
import vn.aow.monika.patch.SeekableSource
import vn.aow.monika.ui.ghep.FoundRom
import vn.aow.monika.ui.ghep.GhepEngine
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.PatchInfo
import vn.aow.monika.ui.ghep.RomRegion
import vn.aow.monika.ui.ghep.WantedRom
import vn.aow.monika.ui.ghep.WrongRom
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Số tệp nén tự tìm thấy được giải tối đa mỗi lượt quét. */
private const val MAX_AUTO_ARCHIVES = 8
/** Trần chép mỗi lượt quét cho tệp nén trong thư mục chọn qua trình chọn tệp ([CopyBudget]). */
private const val MAX_COPY_FILES = 24
private const val MAX_COPY_BYTES = 2L * 1024 * 1024 * 1024

private fun publicDownloads(context: Context): File? =
    if (DeviceScanner(context).canScanAll()) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else null

private fun wholeStorage(context: Context): List<File> =
    DeviceScanner(context).let { if (it.canScanAll()) it.roots() else emptyList() }

/** Chỗ không chứa ROM hoặc Android không cho đọc: bỏ qua khi quét cả máy. */
private val SKIP_ON_DEVICE = listOf("/DCIM", "/Android/data", "/Android/obb")

/** Số tệp đúng cỡ nhưng tên lạ được mở banner để xem có phải game này không. */
private const val MAX_BANNER_CHECKS = 100

/**
 * Bộ nối giao diện G2 với lõi G1/G1b (thư mục patch: PatchPack, RomIndex, PatchMatcher, PatchApplier).
 *
 * - Gói `.monikapatch` hoặc mục `patches` (config/Pack: hash + URL) → cùng một [PatchManifest] nội bộ.
 * - Quét ROM trong Thư viện + thư mục người chơi chọn; không gửi hash ra ngoài, không gọi Worker.
 * - Quét cả bộ nhớ máy khi đã có quyền (lọc theo đuôi và cỡ trước khi băm). Không thấy ROM rời thì tự mở zip/rar/7z ([RomArchive]).
 * - ROM bị cắt đuôi hoặc đệm thừa 0xFF được đưa về đúng cỡ rồi kiểm mã ([RomResize]); chỉ thử tệp đúng tên game
 *   (hoặc tên ghi trong ROM NDS, hoặc tệp người chơi chọn thẳng).
 * - Vẫn không thấy thì báo tệp đúng game nhưng sai bản kèm CRC32; chỉ đọc, không ghép.
 * - Tệp vá nằm sẵn trong APK (Monika Pack, `assets/monika-patch/<sha256>`) thì dùng luôn, không cần mạng.
 *   Còn lại chỉ tải cho mục đã qua [PatchEntry.safePatchUrl] (bản Play không tải).
 * - Ghi tệp MỚI trong thư mục game mới; ROM gốc không bị đụng.
 * Chỉ một lượt mở tại một thời điểm (điều khiển bởi GhepController) nên trạng thái giữ trong [loaded].
 */
class GhepEngineImpl(
    private val context: Context,
    private val config: ConfigRepository,
    private val http: OkHttpClient,
    private val allowDownload: Boolean = BuildConfig.APK_DOWNLOAD_ALLOWED,
    /** Thư mục Tải về của máy, chỉ khi app đã được đọc nó (bản Play: luôn null). */
    private val downloads: () -> File? = { publicDownloads(context) },
    /** Gốc bộ nhớ trong và thẻ nhớ để quét tất cả, chỉ khi có quyền (bản Play: luôn rỗng). */
    private val storage: () -> List<File> = { wholeStorage(context) },
    /** Tệp vá kèm trong APK theo SHA-256; không có thì null. */
    private val packedPatch: (String) -> InputStream? = { sha -> runCatching { context.assets.open("monika-patch/$sha") }.getOrNull() },
) : GhepEngine {

    /** @param parts Monika Pack dạng 2: tệp vá và định dạng theo SHA-256. */
    private class Loaded(
        val manifest: PatchManifest, val patch: File, val isZip: Boolean,
        val parts: Map<String, Pair<File, PatchFormat>> = emptyMap(),
    ) {
        var matches: Map<String, RomSource> = emptyMap()
    }

    @Volatile private var loaded: Loaded? = null
    @Volatile private var note: String? = null
    @Volatile private var wrong: List<WrongRom> = emptyList()
    @Volatile private var icon: ImageBitmap? = null

    private fun workDir(): File = File(context.cacheDir, "ghep").apply { mkdirs() }

    /** ROM giải nén tạm: xóa trước mỗi lượt quét và sau khi ghép xong. */
    private fun unpackDir(): File = File(workDir(), "nen")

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

    /** Monika Pack dạng 2: mọi tệp vá phải nằm sẵn trong APK. */
    private fun openPinned(entry: PatchEntry): PatchInfo {
        val dir = workDir()
        try {
            val shas = (listOf(entry.patchSha256) + entry.otherRoms.map { it.patchSha256 }).map { it.lowercase() }.distinct()
            val parts = shas.associateWith { sha ->
                val file = File(dir, "$sha.patch")
                val input = packedPatch(sha) ?: throw GhepException(GhepText.PACKED_MISMATCH)
                input.use { copyLimited(it, file, PatchPack.MAX_PATCH_BYTES) }
                if (sha256(file) != sha) throw GhepException(GhepText.PACKED_MISMATCH)
                val head = PatchFormats.readHead(file)
                file to (PatchFormats.detect(head) ?: throw GhepException(PatchFormats.unsupportedMessage(head)))
            }
            val first = parts.getValue(shas.first())
            val manifest = entry.packManifest(first.second, first.first.name)
            val tooBig = manifest.sources.any {
                suspiciousPatch(parts.getValue(it.patchSha256!!).first.length(), it.size ?: entry.outputSize)
            }
            if (tooBig) throw GhepException("Gói này có bản vá lớn bất thường nên Monika không dùng.")
            loaded = Loaded(manifest, first.first, isZip = false, parts = parts)
            return info(manifest)
        } catch (e: IOException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "mo-goi", e, entry.id)
            throw GhepException("Không đọc được gói patch.")
        }
    }

    override suspend fun openEntry(entry: PatchEntry): PatchInfo = withContext(Dispatchers.IO) {
        clear()
        if (entry.outputSha1.isNotEmpty()) return@withContext openPinned(entry)
        val sha = entry.patchSha256.lowercase()
        val hasSha = Regex("[0-9a-f]{64}").matches(sha)
        val packed = if (hasSha) packedPatch(sha) else null
        val url = if (packed != null) null else entry.safePatchUrl(allowDownload)
            ?: throw GhepException(
                if (!allowDownload) "Bản ứng dụng này không tự tải bản vá. Hãy mở tệp bản vá bạn đã có."
                else "Bản vá này chưa có đường tải hợp lệ.",
            )
        // Đặc tả G0: patchSha256 BẮT BUỘC. Thiếu thì không tải, không ghép.
        if (!hasSha) throw GhepException("Bản vá này thiếu mã kiểm tra toàn vẹn nên Monika không dùng.")
        val patch = File(workDir(), "tai-ve.patch")
        try {
            if (packed != null) packed.use { copyLimited(it, patch, PatchPack.MAX_PATCH_BYTES) }
            else download(url!!, patch, PatchPack.MAX_PATCH_BYTES)
            if (sha256(patch) != sha) {
                patch.delete()
                throw GhepException(
                    if (url == null) GhepText.PACKED_MISMATCH
                    else "Tệp bản vá tải về không khớp mã kiểm tra. Hãy thử lại sau.",
                )
            }
            val head = PatchFormats.readHead(patch)
            val format = PatchFormats.detect(head) ?: throw GhepException(PatchFormats.unsupportedMessage(head))
            val manifest = entry.packManifest(format, patch.name, url)
            loaded = Loaded(manifest, patch, isZip = false)
            info(manifest)
        } catch (e: GhepException) {
            throw e
        } catch (e: IOException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "tai-ban-va", e, entry.id)
            throw GhepException("Không tải được bản vá. Kiểm tra mạng rồi thử lại.")
        }
    }

    override suspend fun findRoms(info: PatchInfo, extraRoots: List<Uri>, onProgress: (Int) -> Unit): List<FoundRom> =
        withContext(Dispatchers.IO) {
            val l = loaded ?: throw GhepException("Chưa mở gói patch.")
            val ctx = currentCoroutineContext()
            val accept = PatchMatcher.accepts(l.manifest)
            note = null
            wrong = emptyList()
            icon = null
            unpackDir().deleteRecursively()
            val look = Look(l.manifest, accept, extraRoots.toSet())
            // Tệp nén người chơi chọn thẳng tách riêng; còn lại (tệp ROM, thư mục) quét như thường.
            val picked = mutableListOf<Pair<Uri, String>>()
            val roots = mutableListOf(Uri.fromFile(GameStorage.games(context)))
            downloads()?.let { roots += Uri.fromFile(it) }
            for (uri in extraRoots) {
                val name = RomArchive.archiveName(context, uri)
                if (name == null) roots += uri else picked += uri to name
            }
            // Một lượt đi cây cho cả ba việc: tệp để băm, tệp nén để mở, tệp đúng game nhưng sai bản.
            val near = RomIndex.list(context, roots, check = { ctx.ensureActive() }) { name, size ->
                accept(name, size) || look.wanted(name, size) || (size > 0 && look.isRom(name))
            }
            // Cả máy (kể cả thẻ nhớ): chỉ nhận tệp đúng đuôi (hoặc tệp nén) để không băm ảnh, video.
            val far = RomIndex.list(context, storage().map(Uri::fromFile), skip = ::skipOnDevice, check = { ctx.ensureActive() }, accept = look::wanted)
            val files = (near + far).distinctBy { it.uri }
            // Ngoài các thư mục quen chỉ băm tệp đúng đuôi: gói không ghi cỡ thì bộ lọc cỡ nhận mọi tệp.
            val toHash = (near.filter { accept(it.name, it.size) } + far.filter { look.isRom(it.name) && accept(it.name, it.size) })
                .distinctBy { it.uri }
            val hashed = RomIndex.hash(context, toHash) { onProgress(it / 2) }
            look.remember(hashed)
            var hits = hits(l.manifest, hashed)
            if (hits.isEmpty()) hits = hits(l.manifest, resized(look, files))
            val mistakes = mutableListOf<WrongRom>()
            if (hits.isEmpty()) {
                val nearUris = near.map { it.uri }.toSet()
                val archives = files.filter { it.size > 0 && ArchiveExtractor.isArchiveName(it.name) && picked.none { p -> p.first == it.uri } }
                    // Thư viện, Tải về, thư mục đã chọn trước; trong mỗi nhóm thì mới nhất trước.
                    .sortedWith(compareBy<RomIndex.Candidate> { it.uri !in nearUris }.thenByDescending { it.mtime })
                hits = searchArchives(look, picked, archives, nearUris, mistakes) { onProgress(50 + it / 2) }
            }
            if (hits.isEmpty()) {
                mistakes.addAll(0, look.wrongAmong(files))
                wrong = mistakes.distinct()
            }
            icon = hits.firstOrNull()?.let { bannerIcon(Uri.parse(it.uri), it.name) } ?: look.icon
            onProgress(100)
            l.matches = hits.mapNotNull { rom -> l.manifest.sources.firstOrNull { PatchMatcher.matches(it, rom) }?.let { rom.uri to it } }.toMap()
            hits.map { FoundRom(it.uri, it.name, it.size) }
        }

    /**
     * Tệp lệch cỡ (chưa bị đọc ở lượt băm) của đúng game này: đưa về cỡ gói khai, mỗi tệp đọc một lượt.
     * CRC32 của tệp như đang có được nhớ lại trong [look] để báo sai bản khỏi đọc lần nữa.
     */
    private suspend fun resized(look: Look, files: List<RomIndex.Candidate>, archive: String? = null): List<RomInfo> {
        val ctx = currentCoroutineContext()
        val out = mutableListOf<RomInfo>()
        for (f in files) {
            ctx.ensureActive()
            if (!look.offSize(f, archive)) continue
            try {
                val targets = openSource(f.uri).use { RomResize.targets(look.manifest, it) }
                if (targets.isEmpty()) continue
                val input = f.file?.inputStream() ?: context.contentResolver.openInputStream(f.uri) ?: continue
                val result = input.use {
                    RomResize.read(look.manifest, it, targets, f.name, f.uri.toString()) { ctx.ensureActive() }
                }
                look.crcs[f.uri] = result.crc32
                result.rom?.let { out += it }
            } catch (e: IOException) { // diag: bỏ qua — tệp không đọc được thì coi như không khớp.
            } catch (e: SecurityException) { // diag: bỏ qua — mất quyền đọc tệp.
            } catch (e: GhepException) { // diag: bỏ qua — trình chọn tệp không mở được tệp.
            }
        }
        return out
    }

    override fun scanNote(): String? = note

    override fun wrongRoms(): List<WrongRom> = wrong

    override fun gameIcon(): ImageBitmap? = icon

    private fun skipOnDevice(dir: File): Boolean = SKIP_ON_DEVICE.any { dir.path.endsWith(it) }

    private fun hits(manifest: PatchManifest, roms: List<RomInfo>): List<RomInfo> = when (val r = PatchMatcher.match(manifest, roms)) {
        is MatchResult.Found -> listOf(r.rom)
        is MatchResult.Ambiguous -> r.candidates
        is MatchResult.NotFound -> emptyList()
    }

    /** Thế nào là "tệp ROM của game này" trong một lượt quét. */
    private inner class Look(val manifest: PatchManifest, val accept: (String, Long) -> Boolean, private val picked: Set<Uri> = emptySet()) {
        private val extensions: Set<String> = (
            config.current.systems.firstOrNull { it.id == manifest.system }?.extensions.orEmpty() +
                manifest.sources.map { it.nameHint.substringAfterLast('.', "") }.filter { it.length in 1..4 }
            ).map { it.lowercase() }.filter { it.isNotEmpty() && !ArchiveExtractor.isArchiveName("a.$it") }.toSet()

        private val names: List<String> =
            listOf(manifest.game) + manifest.sources.map { GameArt.stem(it.nameHint) }.filter { it.isNotBlank() }

        /** Icon lấy được từ một tệp sai bản. */
        var icon: ImageBitmap? = null
        /** CRC32 của các tệp đã đọc trong lượt quét. */
        val crcs = HashMap<Uri, String>()
        private var bannerChecks = 0
        private val titles = HashMap<Uri, Boolean>()

        fun remember(roms: List<RomInfo>) = roms.forEach { crcs[Uri.parse(it.uri)] = it.crc32 }

        /** Bản Monika đã ghép thì không phải ROM gốc. */
        private fun patched(f: RomIndex.Candidate) = f.file?.parentFile?.name?.contains("(Việt hóa") == true

        /** Tên ghi trong ROM NDS có phải game này không (tệp đã đổi tên). */
        private fun titleInRom(f: RomIndex.Candidate): Boolean {
            if (!f.name.endsWith(".nds", ignoreCase = true)) return false
            titles[f.uri]?.let { return it }
            if (bannerChecks++ >= MAX_BANNER_CHECKS) return false
            return (banner(f.uri)?.title?.let { GameArt.sameGame(it, names) } == true).also { titles[f.uri] = it }
        }

        /** Tệp ROM lệch cỡ đáng thử đưa về đúng cỡ. */
        fun offSize(f: RomIndex.Candidate, archive: String?): Boolean =
            isRom(f.name) && !accept(f.name, f.size) && !patched(f) && RomResize.targets(manifest, f.size).isNotEmpty() &&
                (f.uri in picked || sameName(f.name) || (archive != null && sameName(archive)) || titleInRom(f))

        fun isRom(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in extensions

        fun sameName(name: String): Boolean = GameArt.sameGame(GameArt.stem(name), names)

        fun wanted(name: String, size: Long): Boolean =
            size > 0 && (ArchiveExtractor.isArchiveName(name) || (isRom(name) && (accept(name, size) || sameName(name))))

        /** Tệp trong [files] là game này nhưng không phải bản cần (bỏ qua bản Monika đã ghép). */
        suspend fun wrongAmong(files: List<RomIndex.Candidate>, inside: String? = null): List<WrongRom> {
            val out = mutableListOf<WrongRom>()
            var reads = 0
            for (f in files) {
                if (!isRom(f.name) || patched(f)) continue
                val rightSize = accept(f.name, f.size)
                // Tên lạ nhưng đúng cỡ (đã đổi tên), hoặc đã đọc vì tên trong ROM khớp.
                if (!sameName(f.name) && !(if (rightSize) titleInRom(f) else titles[f.uri] == true)) continue
                if (icon == null) icon = bannerIcon(f.uri, f.name)
                val shown = if (inside == null) f.name else "${f.name} (trong $inside)"
                // Chỉ đọc thêm cho những tệp được hiện lên màn.
                if (f.uri !in crcs && out.size < GhepText.MAX_WRONG_SHOWN && reads++ < GhepText.MAX_WRONG_SHOWN) {
                    remember(RomIndex.hash(context, listOf(f)))
                }
                out += WrongRom(shown, if (rightSize) WrongRom.Reason.HASH else WrongRom.Reason.SIZE, crcs[f.uri])
            }
            return out
        }
    }

    private fun banner(uri: Uri): NdsBanner.Banner? = try {
        openSource(uri).use { NdsBanner.read(it) }
    } catch (e: IOException) { // diag: bỏ qua — không đọc được thì chỉ thiếu icon.
        null
    } catch (e: SecurityException) { // diag: bỏ qua — mất quyền đọc tệp.
        null
    } catch (e: GhepException) { // diag: bỏ qua — trình chọn tệp không mở được tệp.
        null
    }

    private fun bannerIcon(uri: Uri, name: String): ImageBitmap? {
        if (!name.endsWith(".nds", ignoreCase = true)) return null
        val px = banner(uri)?.icon ?: return null
        return Bitmap.createBitmap(px, NdsBanner.SIDE, NdsBanner.SIDE, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /**
     * Không thấy ROM rời: mở lần lượt tệp nén (tệp vừa chọn trước, rồi [found]) tới khi có ROM khớp.
     * Tệp tự tìm thấy chỉ giải khi danh sách bên trong có tệp đúng cỡ; lỗi thì bỏ qua và ghi chú,
     * còn tệp người chơi chọn thì báo lỗi ngay. Tệp đúng game mà sai bản ghi vào [mistakes].
     */
    private suspend fun searchArchives(
        look: Look,
        picked: List<Pair<Uri, String>>,
        found: List<RomIndex.Candidate>,
        nearUris: Set<Uri>,
        mistakes: MutableList<WrongRom>,
        onProgress: (Int) -> Unit,
    ): List<RomInfo> {
        val queue = picked.map { (uri, name) -> Archive(uri, name, null, byPlayer = true) } +
            found.map { Archive(it.uri, it.name, it.file, byPlayer = false, size = it.size, far = it.uri !in nearUris) }
        var opened = 0
        val budget = CopyBudget(MAX_COPY_FILES, MAX_COPY_BYTES)
        val skipped = mutableListOf<String>()
        val ctx = currentCoroutineContext()
        for ((index, a) in queue.withIndex()) {
            ctx.ensureActive()
            onProgress(index * 100 / queue.size)
            if (!a.byPlayer && opened >= MAX_AUTO_ARCHIVES) break
            if (!a.byPlayer && MultiPart.parse(a.name) != null) { skipped += a.name; continue }
            val work = File(unpackDir(), "${System.nanoTime()}-$index")
            var copy: File? = null
            try {
                var uri = a.uri
                if (!a.byPlayer) {
                    // Thư mục chọn qua trình chọn tệp: chép ra bộ nhớ tạm mới đọc được danh sách; tệp quá lớn thì bỏ qua.
                    val file = a.file ?: run {
                        val ext = a.name.substringAfterLast('.').lowercase()
                        // Bản Play không mở được rar/7z: đừng chép ra cho tốn.
                        if (ArchiveExtractor.isPlayBuild && ext != "zip") throw IOException("Bản này chỉ mở được .zip")
                        val tmp = File(workDir(), "xem.$ext").also { copy = it }
                        val input = context.contentResolver.openInputStream(a.uri) ?: throw IOException("Không mở được tệp")
                        val whole = input.use { i -> tmp.outputStream().use { budget.copy(i, it, a.size) } }
                        if (!whole) throw IOException("Vượt trần chép tệp nén để xem")
                        uri = Uri.fromFile(tmp)
                        tmp
                    }
                    // Tệp nén ngoài các thư mục quen: bên trong phải có tệp đúng đuôi mới mở.
                    val exact: (String, Long) -> Boolean =
                        if (a.far) { name, size -> look.isRom(name) && look.accept(name, size) } else look.accept
                    val inArchive: (String, Long) -> Boolean = { name, size ->
                        exact(name, size) || (look.isRom(name) && RomResize.targets(look.manifest, size).isNotEmpty() &&
                            (look.sameName(name) || look.sameName(a.name)))
                    }
                    val wanted = RomArchive.mayContain(file, config.current.archivePasswords, inArchive)
                    if (wanted == null) skipped += a.name
                    if (wanted == false && look.sameName(a.name)) mistakes += WrongRom(a.name, WrongRom.Reason.ARCHIVE)
                    if (wanted != true) continue
                }
                opened++
                val dir = RomArchive.unpack(context, uri, a.name, work, config.current.archivePasswords) { ctx.ensureActive() }
                val inside = RomIndex.list(context, listOf(Uri.fromFile(dir))) { name, size -> size > 0 && (look.accept(name, size) || look.isRom(name)) }
                val read = RomIndex.hash(context, inside.filter { look.accept(it.name, it.size) })
                look.remember(read)
                var hits = hits(look.manifest, read)
                if (hits.isEmpty()) hits = hits(look.manifest, resized(look, inside, archive = a.name))
                if (hits.isNotEmpty()) return hits
                val here = look.wrongAmong(inside, inside = a.name)
                mistakes.addAll(here.ifEmpty { if (look.sameName(a.name)) listOf(WrongRom(a.name, WrongRom.Reason.ARCHIVE)) else emptyList() })
                work.deleteRecursively()
            } catch (e: GhepException) {
                // Đã bấm dừng thì bộ giải có thể ném lỗi khác: đừng để nó thành thông báo lỗi.
                ctx.ensureActive()
                if (a.byPlayer) throw e
                skipped += a.name
            } catch (e: IOException) { // diag: bỏ qua — tệp không chép được (hết chỗ, mất tệp, quá lớn): ghi chú, thử tệp kế.
                ctx.ensureActive()
                skipped += a.name
            } finally {
                copy?.delete()
                if (!ctx.isActive) work.deleteRecursively()
            }
        }
        if (skipped.isNotEmpty()) {
            note = "Chưa mở được ${skipped.size} tệp nén (vd \"${skipped.first()}\"). Nếu ROM nằm trong đó, bấm \"Chọn tệp ROM\" và chọn thẳng tệp này."
        }
        return emptyList()
    }

    private class Archive(
        val uri: Uri, val name: String, val file: File?, val byPlayer: Boolean, val size: Long = 0, val far: Boolean = false,
    )

    override suspend fun apply(info: PatchInfo, rom: FoundRom): String = withContext(Dispatchers.IO) {
        val l = loaded ?: throw GhepException("Chưa mở gói patch.")
        val source = l.matches[rom.uri] ?: throw GhepException("ROM này không khớp bản vá.")
        val m = l.manifest
        val games = GameStorage.games(context)
        var dir = File(games, "${safeFileName(m.game)} (Việt hóa)")
        var n = 2
        while (dir.exists()) dir = File(games, "${safeFileName(m.game)} (Việt hóa $n)").also { n++ }
        if (!dir.mkdirs()) throw GhepException("Không tạo được thư mục cho bản đã ghép.")
        // Mục config/Pack không khai tên tệp đầu ra: giữ đuôi của ROM gốc, không thì Thư viện không nhận ra hệ máy.
        val outputName = if (l.isZip) m.outputName else outputNameFor(m.game, rom.name)
        var ok = false
        try {
            val part = source.patchSha256?.let { l.parts[it] }
            val patchFile = when {
                !l.isZip -> part?.first ?: l.patch
                m.outputSha1 == null -> PatchPack.extractPatch(l.patch, m, workDir())
                else -> PatchPack.slice(PatchPack.extractPatch(l.patch, m, workDir()), source, File(workDir(), "ban-nay.patch"))
            }
            openSource(Uri.parse(rom.uri)).use { raw ->
                // Cỡ header theo quy tắc đặc tả mục 4 (SNES: size % 1024 == 512 → 512 byte; iNES → 16 byte), không dựa vào `source.size` vì có thể không khai.
                // ROM khớp nhờ cắt/đệm ([RomResize]) thì áp bản vá lên đúng cỡ đã kiểm.
                val want = source.size
                val src = when {
                    source.headerless -> raw.slice(headerBytes(raw.size))
                    want != null && want != raw.size -> raw.resize(want)
                    else -> raw
                }
                PatchApplier.apply(src, patchFile, File(dir, outputName), part?.second ?: m.patchFormat)
            }
            if (!m.outputMatches(File(dir, outputName))) throw GhepException(GhepText.WRONG_OUTPUT)
            GameMeta.write(dir, GameMeta(title = "${m.game} (Việt hóa)", labels = listOfNotNull(m.system.takeIf { it.isNotBlank() })))
            ok = true
            unpackDir().deleteRecursively()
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
        runCatching { workDir().listFiles()?.forEach { it.deleteRecursively() } }
    }

    private fun info(m: PatchManifest) = PatchInfo(
        id = m.id, game = m.game, system = m.system, version = m.version, outputName = m.outputName,
        wanted = m.sources.map {
            WantedRom(it.nameHint, it.crc32, it.sha1, it.size, it.disc, RomRegion.label(it.region, it.nameHint))
        },
        covers = GameArt.coverUrls(
            sources = config.current.boxArt.imageSources,
            // Chỉ lấy tên kho ảnh của hệ máy (không tải danh sách, không ghi đĩa).
            repos = BoxArts(http, File(context.filesDir, "boxarts"))
                .reposFor(m.system, config.current.systems.firstOrNull { it.id == m.system }?.thumbnails.orEmpty()),
            game = m.game,
            romNames = m.sources.map { it.nameHint },
            region = m.sources.firstOrNull()?.region.orEmpty(),
        ),
    )

    /** Host `patchUrl` trong gói: bản Play không tải nên truyền rỗng (patchUrl luôn null). */
    private fun allowedHosts(): List<String> = if (allowDownload) ALLOWED_DOWNLOAD_HOSTS.toList() else emptyList()

    private fun outputNameFor(game: String, romName: String): String {
        val ext = romName.substringAfterLast('.', "")
        return if (ext.isEmpty()) safeFileName(game) else "${safeFileName(game)}.$ext"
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
        input.use { copyLimited(it, dest, max) }
    }

    private fun copyLimited(input: InputStream, dest: File, max: Long) {
        dest.outputStream().use { o ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > max) { dest.delete(); throw GhepException("Tệp quá lớn.") }
                o.write(buf, 0, n)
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
