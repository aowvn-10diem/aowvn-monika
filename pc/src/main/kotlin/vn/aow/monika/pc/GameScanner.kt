package vn.aow.monika.pc

import vn.aow.monika.runner.CoreOptionVi
import java.io.File
import java.util.zip.ZipFile

/** @param inZip tên tệp game nằm trong [file] khi [file] là .zip; null khi [file] chính là tệp game. */
data class PcGame(val title: String, val system: PcSystem, val file: File, val inZip: String? = null) {
    /** Lúc tệp được chép vào máy hoặc sửa lần cuối. */
    val added: Long by lazy { file.lastModified() }
}

/**
 * Nhiều chương trình nén trên Windows ghi tên tệp bằng bảng mã cũ; đọc theo UTF-8 mặc định thì Java từ chối cả tệp nén.
 * ISO-8859-1 nhận mọi byte và luôn có trong bộ Java đóng kèm; mục có cờ UTF-8 vẫn được đọc theo UTF-8.
 * Tên bên trong chỉ dùng để tìm lại đúng mục và xem đuôi tệp, không hiện cho người dùng.
 */
internal fun openZip(file: File) = ZipFile(file, Charsets.ISO_8859_1)

object GameScanner {
    private const val MAX_DEPTH = 6

    fun scan(root: File, systems: List<PcSystem> = PcCatalog.systems): List<PcGame> = scan(listOf(root), systems)

    /** Thư mục lồng nhau thì mỗi tệp chỉ tính một lần; thư mục không còn (ổ rời đã rút) thì bỏ qua. */
    fun scan(roots: List<File>, systems: List<PcSystem> = PcCatalog.systems): List<PcGame> =
        roots.asSequence().filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().maxDepth(MAX_DEPTH).onEnter { !it.isHidden || it == root } }
            .filter { it.isFile }
            .distinctBy { it.absolutePath }
            .mapNotNull { gameOf(it, systems) }
            .toList().let { games -> discsOf(games).let { discs -> games.filterNot { (it.system.id to it.file.absoluteFile) in discs } } }
            .let(::tellApart).let { all -> CoreOptionVi.sorted(all) { it.title } }

    /** Đĩa đã nằm trong `.m3u` của cùng máy thì không hiện riêng: người chơi mở `.m3u` để đổi đĩa giữa chừng. */
    private fun discsOf(games: List<PcGame>): Set<Pair<String, File>> = games.filter { it.file.extension.equals("m3u", ignoreCase = true) }
        .flatMap { set -> playlist(set.file).map { set.system.id to it.absoluteFile } }.toSet()

    private fun playlist(m3u: File): List<File> = runCatching { m3u.readLines() }.getOrDefault(emptyList()).map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }.map { File(m3u.parentFile, it.replace('\\', '/')) }

    /** `.m3u` dùng chung cho nhiều máy: đĩa đầu tiên cho biết máy nào, ví dụ `.gdi` là Dreamcast. */
    private fun systemOf(file: File, ext: String, systems: List<PcSystem>): PcSystem? =
        (if (ext == "m3u") playlist(file).firstOrNull()?.let { PcCatalog.forExtension(it.extension, systems) } else null) ?: PcCatalog.forExtension(ext, systems)

    private fun gameOf(file: File, systems: List<PcSystem>): PcGame? {
        val ext = file.extension.lowercase()
        systemOf(file, ext, systems)?.let {
            if (it.isJava && JavaPlayer.isOtherProgram(file)) return null
            return PcGame(title(file.nameWithoutExtension), it, file)
        }
        if (ext != "zip") return null
        // Tệp nén hỏng hoặc đang tải dở: bỏ qua, không làm hỏng cả lượt quét.
        val entry = runCatching {
            openZip(file).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory }.map { it.name to PcCatalog.forExtension(it.name.substringAfterLast('.', ""), systems) }
                    .filter { it.second != null }.toList().let { all ->
                        // Gói game máy khác có thể kèm công cụ viết bằng Java.
                        all.firstOrNull { !it.second!!.isJava } ?: all.firstOrNull()
                    }?.first
            }
        }.getOrNull() ?: return null
        val system = PcCatalog.forExtension(entry.substringAfterLast('.'), systems) ?: return null
        return PcGame(title(file.nameWithoutExtension), system, file, entry)
    }

    /**
     * "1234 - Zelda_Phantom Hourglass (USA) [!]" thành "Zelda Phantom Hourglass": bỏ số thứ tự, chú thích trong ngoặc và chữ "Việt hóa".
     * Giữ số đĩa và phần sau dấu gạch, vì đó là tên: "Pokemon - HeartGold".
     */
    internal fun title(name: String): String {
        val plain = name.replace('_', ' ').replace(NUMBER, "").replace(NOTE) { if (DISC.containsMatchIn(it.value)) it.value else " " }
        return plain.split(" - ").map { it.replace(VIET_HOA, " ").replace(SPACES, " ").trim() to VIET_HOA.containsMatchIn(it) }
            .filterIndexed { i, (text, translated) -> text.isNotEmpty() && (i == 0 || !translated) }.joinToString(" - ") { it.first }.ifBlank { name }
    }

    /** Hai tệp khác nhau mà rút gọn ra cùng tên (bản Mỹ, bản Nhật): hiện cả tên tệp để phân biệt. */
    private fun tellApart(games: List<PcGame>): List<PcGame> {
        val twice = games.groupingBy { it.title.lowercase() to it.system.id }.eachCount().filterValues { it > 1 }.keys
        return games.map { if (it.title.lowercase() to it.system.id in twice) it.copy(title = it.file.nameWithoutExtension.replace('_', ' ')) else it }
    }

    private val NUMBER = Regex("""^\s*\d{3,5}\s*[-–]\s*""")
    private val NOTE = Regex("""\s*(\[[^\]]*]|\([^)]*\))""")
    private val DISC = Regex("""(?i)(disc|disk|cd|đĩa)\s*\d""")
    private val VIET_HOA = Regex("""(?i)(bản\s+)?việt\s*(hóa|hoá)""")
    private val SPACES = Regex("""\s+""")
}
