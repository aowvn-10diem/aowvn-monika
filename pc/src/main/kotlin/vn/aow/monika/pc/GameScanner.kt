package vn.aow.monika.pc

import vn.aow.monika.library.GameMeta
import java.io.File
import java.util.zip.ZipFile

/** @param inZip tên tệp game nằm trong [file] khi [file] là .zip; null khi [file] chính là tệp game. */
data class PcGame(val title: String, val system: PcSystem, val file: File, val inZip: String? = null)

object GameScanner {
    private const val MAX_DEPTH = 6

    fun scan(root: File, systems: List<PcSystem> = PcCatalog.systems): List<PcGame> =
        root.walkTopDown().maxDepth(MAX_DEPTH)
            .onEnter { !it.isHidden || it == root }
            .filter { it.isFile }
            .mapNotNull { gameOf(it, systems) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            .toList()

    private fun gameOf(file: File, systems: List<PcSystem>): PcGame? {
        val ext = file.extension.lowercase()
        PcCatalog.forExtension(ext, systems)?.let { return PcGame(title(file.nameWithoutExtension), it, file) }
        if (ext != "zip") return null
        // Tệp nén hỏng hoặc đang tải dở: bỏ qua, không làm hỏng cả lượt quét.
        val entry = runCatching {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory }
                    .firstOrNull { PcCatalog.forExtension(it.name.substringAfterLast('.', ""), systems) != null }?.name
            }
        }.getOrNull() ?: return null
        val system = PcCatalog.forExtension(entry.substringAfterLast('.'), systems) ?: return null
        return PcGame(title(file.nameWithoutExtension), system, file, entry)
    }

    private fun title(name: String): String = GameMeta.cleanTitle(name.replace('_', ' '))
}
