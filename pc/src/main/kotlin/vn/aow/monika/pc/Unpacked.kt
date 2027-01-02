package vn.aow.monika.pc

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Game nằm trong `.zip` phải giải nén ra đĩa thì lõi mới đọc được, và với game vài trăm MB đó là phần lâu nhất khi mở. Nên: bắt đầu giải nén ngay
 * lúc người chơi mở trang của game ([prepare]), và giữ lại bản đã giải nén của các game chơi gần đây để lần sau mở là có.
 *
 * Mỗi game một thư mục con của [root], tên tính từ tệp `.zip`; thư mục chỉ mang tên đó khi đã giải nén trọn vẹn. Chỗ này chỉ là bản chép: save
 * không bao giờ nằm ở đây, xóa lúc nào cũng được.
 *
 * Game lớn do [helper] giải nén (pc/khung/giai-nen.c), nhanh hơn máy Java khoảng hai lần. Thiếu nó hay nó không nhận tệp thì làm bằng cách cũ.
 */
internal class Unpacked(private val root: File, private val limit: Long = LIMIT, private val helper: File? = null, private val big: Long = BIG) {
    /** Game đang cần; đổi là việc chuẩn bị cho game khác dừng lại. */
    @Volatile private var wanted: String? = null

    /** Chuẩn bị sẵn cho lúc bấm Chơi; gọi ở luồng nền. Hỏng thì thôi, lúc chơi sẽ làm lại và báo lỗi. [game] null là thôi không chuẩn bị nữa. */
    fun prepare(game: PcGame?) {
        val key = game?.takeIf { it.inZip != null }?.let(::keyOf)
        wanted = key
        if (key != null) synchronized(this) { runCatching { find(game, key) { wanted != key } } }
    }

    /** Tệp để đưa cho lõi; chờ nếu còn đang giải nén dở. */
    fun rom(game: PcGame): File {
        if (game.inZip == null) return game.file
        val key = keyOf(game)
        wanted = key
        return synchronized(this) { find(game, key) { false } }
    }

    private fun find(game: PcGame, key: String, stopped: () -> Boolean): File {
        val home = File(root, key)
        if (!home.isDirectory) {
            val half = File(root, "$key.dang").apply { deleteRecursively() }
            try {
                openZip(game.file).use { zip -> unpack(zip, game, half, stopped) }
                // Trình diệt virus có khi còn đang đọc tệp vừa ghi, lúc đó Windows chưa cho đổi tên.
                if (!(1..40).any { half.renameTo(home) || home.isDirectory || run { Thread.sleep(50); false } }) throw IOException("không đổi được tên thư mục")
            } finally {
                half.deleteRecursively()
            }
        }
        home.setLastModified(System.currentTimeMillis())
        return File(home, if (isDisc(game)) File(game.inZip!!).parent.orEmpty() else "").resolve(romName(game))
    }

    /** Game đĩa gồm nhiều tệp: phải lấy cả gói và giữ nguyên thư mục bên trong, vì tệp danh sách trỏ tới các tệp còn lại. */
    private fun isDisc(game: PcGame) = game.inZip!!.substringAfterLast('.').lowercase() in DISC_LISTS

    /** Đặt tên theo tệp `.zip` vì save mang tên của ROM: lấy tên bên trong thì hai tệp nén cùng chứa game.gba sẽ đè save của nhau. */
    private fun romName(game: PcGame) = "${game.file.nameWithoutExtension}.${game.inZip!!.substringAfterLast('.')}"

    private fun unpack(zip: ZipFile, game: PcGame, to: File, stopped: () -> Boolean) {
        val rom = zip.getEntry(game.inZip) ?: throw IOException("mục trong tệp nén đã mất")
        val disc = isDisc(game)
        val parts = zip.entries().asSequence().withIndex().filter { (_, entry) -> if (disc) !entry.isDirectory else entry.name == rom.name }
            .map { (at, entry) -> Part(at, entry, if (disc) placeOf(entry, to) else File(to, romName(game))) }.toList()
        makeRoom(parts.sumOf { it.entry.size.coerceAtLeast(0) })
        to.mkdirs()
        parts.forEach { it.out.parentFile?.mkdirs() }
        if (!fast(game.file, parts, stopped)) for (part in parts) zip.getInputStream(part.entry).use { copy(it, part.out, stopped) }
        if (!disc) return
        val out = placeOf(rom, to)
        val named = File(out.parentFile, romName(game))
        if (out != named && !out.renameTo(named)) throw IOException("không đổi được tên tệp")
    }

    /** Mục thứ [at] trong mục lục của tệp nén, đưa ra [out]. */
    private class Part(val at: Int, val entry: ZipEntry, val out: File)

    /** false là phải làm bằng cách cũ. */
    private fun fast(zip: File, parts: List<Part>, stopped: () -> Boolean): Boolean {
        val tool = helper?.takeIf { it.isFile } ?: return false
        if (parts.sumOf { it.entry.size } < big || parts.any { it.entry.size < 0 || it.entry.crc < 0 }) return false
        val process = runCatching { ProcessBuilder(tool.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.getOrElse { return false }
        try {
            val told = runCatching { process.outputStream.use { it.write((zip.path + "\n" + parts.joinToString("") { p -> "${p.at}\t${p.entry.size}\t${p.entry.crc}\t${p.out.path}\n" }).toByteArray()) } }
            while (!process.waitFor(20, TimeUnit.MILLISECONDS)) if (stopped()) throw IOException("thôi không cần nữa")
            return told.isSuccess && process.exitValue() == 0
        } finally {
            process.destroyForcibly().waitFor() // còn chạy thì còn giữ tệp, không dọn được thư mục dở
        }
    }

    private fun placeOf(entry: ZipEntry, to: File) = File(to, entry.name).also {
        if (!it.canonicalFile.toPath().startsWith(to.canonicalFile.toPath())) throw IOException("tệp nén có đường dẫn lạ")
    }

    private fun copy(from: InputStream, to: File, stopped: () -> Boolean) = to.outputStream().use { out ->
        val block = ByteArray(1 shl 16)
        while (true) {
            if (stopped()) throw IOException("thôi không cần nữa")
            val n = from.read(block)
            if (n < 0) break
            out.write(block, 0, n)
        }
    }

    /** Bỏ bớt bản cũ nhất cho đủ chỗ. Ổ đĩa sắp đầy thì giữ ít hơn. */
    private fun makeRoom(size: Long) {
        root.mkdirs()
        val (kept, other) = root.listFiles().orEmpty().partition { it.isDirectory && KEY.matches(it.name) }
        other.forEach { it.deleteRecursively() } // bản dở dang, hoặc của Monika đời trước
        val sizes = kept.sortedByDescending { it.lastModified() }.map { dir -> dir to dir.walk().filter { it.isFile }.sumOf { it.length() } }
        val most = minOf(limit, (root.usableSpace + sizes.sumOf { it.second }) / 4)
        var used = size
        for ((dir, bytes) in sizes) { used += bytes; if (used > most) dir.deleteRecursively() }
    }

    /** Tệp `.zip` bị thay thì cỡ hoặc giờ đổi theo, và bản đã giải nén không còn được dùng. */
    private fun keyOf(game: PcGame): String {
        val about = with(game.file) { "$absolutePath|${length()}|${lastModified()}|${game.inZip}" }
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(about.toByteArray()), 0, 10)
    }

    private companion object {
        const val LIMIT = 2L shl 30
        const val BIG = 8L shl 20 // nhỏ hơn thì mở thêm một tiến trình còn lâu hơn giải nén
        val KEY = Regex("[0-9a-f]{20}")
        val DISC_LISTS = setOf("cue", "gdi", "m3u")
    }
}
