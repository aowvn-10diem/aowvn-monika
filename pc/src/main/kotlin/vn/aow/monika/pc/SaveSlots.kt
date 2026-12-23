package vn.aow.monika.pc

import java.io.File
import java.util.Properties

/**
 * RetroArch đặt tên save theo tên tệp game, nên hai tệp trùng tên ở hai thư mục (hoặc `Zelda.gba` và `Zelda.zip`) từng ghi đè
 * save của nhau. Ở đây game mở trước giữ chỗ save cũ, không đổi tên hay dời tệp nào; game trùng tên mở sau có thư mục riêng.
 */
class SaveSlots(private val data: PcData) {
    private val file = File(data.dir, "chu-save.properties")

    /** Tên thư mục con chứa save của [game]; rỗng là chỗ chung như trước. [library] là các game đang thấy trong thư viện. */
    @Synchronized
    fun slotOf(game: PcGame, library: List<PcGame>): String {
        val book = Properties().apply { if (file.isFile) file.reader(Charsets.UTF_8).use { load(it) } }
        val name = game.saveName
        val path = game.file.absolutePath
        book.getProperty("$name|$path")?.let { return it }

        val owner = book.getProperty(name)?.split('|')
        val moved = owner != null && !File(owner[0]).isFile && owner[1] == game.file.length().toString()
        val slot = if (owner == null || owner[0] == path || moved) "" else "$name-${path.hashCode().toUInt().toString(16)}"
        when {
            slot.isEmpty() -> {
                // Trước bản này hai game trùng tên đã dùng chung một save: giữ lại một bản cho game kia, vì không biết save là của game nào.
                if (owner == null && library.any { it.saveName == name && it.file.absolutePath != path }) copy(name, "", shared(name))
                book.setProperty(name, "$path|${game.file.length()}")
            }
            else -> {
                copy(name, shared(name), slot)
                book.setProperty("$name|$path", slot)
            }
        }
        book.storeSafely(file)
        return slot
    }

    private fun shared(name: String) = "$name-dung-chung"

    /** Chép save và save nhanh của [name]; không bao giờ đè lên tệp đã có. */
    private fun copy(name: String, from: String, to: String) {
        for (root in listOf(data.saves, data.states)) {
            // Tên save là tên game, rồi tới dấu chấm: Zelda.srm, Zelda.state1, Zelda.state.png.
            File(root, from).listFiles { f -> f.isFile && f.name.lowercase().startsWith("$name.") }?.forEach {
                val target = File(File(root, to).apply { mkdirs() }, it.name)
                if (!target.exists()) it.copyTo(target)
            }
        }
    }

    /** Windows không phân biệt chữ hoa, chữ thường trong tên tệp. */
    private val PcGame.saveName get() = file.nameWithoutExtension.lowercase()
}
