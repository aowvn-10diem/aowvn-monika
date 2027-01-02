package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * RetroArch đặt tên save theo tên tệp game, nên hai tệp trùng tên ở hai thư mục (hoặc `Zelda.gba` và `Zelda.zip`) từng ghi đè
 * save của nhau. RetroArch còn tự xếp save vào thư mục con mang tên lõi ([PcSystem.coreFolder]). Ở đây game mở trước giữ chỗ save cũ, không đổi tên hay dời tệp nào; game trùng tên mở sau có thư mục riêng.
 * Sổ nhớ cả mã SHA-256 của từng tệp, để đổi tên thư mục hay ổ rời đổi chữ (E: thành F:) thì game vẫn về đúng chỗ save của nó.
 */
class SaveSlots(private val data: PcData) {
    private val file = File(data.dir, "chu-save.json")
    private val older = File(data.dir, "chu-save.json.cu")

    /** @param slot thư mục con chứa save; rỗng là chỗ chung như trước. [sha256] null khi chưa kịp tính. */
    @Serializable
    private data class Entry(val name: String, val path: String, val slot: String, val size: Long, val modified: Long, val sha256: String? = null)

    /** Thư mục con chứa save của [game]; rỗng là chỗ chung. [library] là các game đang thấy trong thư viện. */
    @Synchronized
    fun slotOf(game: PcGame, library: List<PcGame>): String {
        val book = load()
        val path = game.file.absolutePath
        book.find { it.path == path }?.let { return it.slot }

        val name = game.saveName
        val twins = library.any { it.saveName == name && it.file.absolutePath != path }
        val same = book.filter { it.name == name }
        if (same.none { it.slot.isEmpty() }) {
            // Sổ từng bị hỏng hay bị xóa: chỗ riêng của game này còn trên đĩa thì về lại đúng chỗ đó.
            ownFolderOf(game, book)?.let { (slot, sha) -> save(book + entry(game, slot, sha)); return slot }
            // Trước bản này hai game trùng tên đã dùng chung một save: giữ lại một bản cho game kia, vì không biết save là của game nào.
            if (twins) copy(name, "", shared(name))
            save(book + entry(game, "", null))
            return ""
        }

        // Từ đây mới cần mã băm: game này trùng tên với game khác, hoặc chính là game cũ vừa bị dời chỗ.
        val sha = sha256(game.file.inputStream())
        val known = book.map { if (it in same && it.sha256 == null && it.isUnchanged()) it.copy(sha256 = sha256(File(it.path).inputStream())) else it }
        val gone = known.filter { it.name == name && it.size == game.file.length() && !File(it.path).isFile }
        val moved = gone.find { it.sha256 == sha } ?: gone.singleOrNull()?.takeIf { it.sha256 == null && same.size == 1 && !twins }
        if (moved != null) {
            save(known - moved + entry(game, moved.slot, sha))
            return moved.slot
        }
        val slot = "$name-${sha.take(8)}".let { s -> if (known.any { it.slot == s }) "$s-${path.hashCode().toUInt().toString(16)}" else s }
        // Bản chép y hệt của một game đã chơi thì mang theo save của game đó.
        copy(name, known.find { it.name == name && it.sha256 == sha }?.slot ?: shared(name), slot)
        save(known + entry(game, slot, sha))
        return slot
    }

    /**
     * Các tệp save và save nhanh hiện có của [game], mới nhất trước. Chưa chơi lần nào trên bản này thì xem chỗ chung,
     * trừ khi chỗ chung đang là của một game khác trùng tên.
     */
    fun filesOf(game: PcGame): List<File> {
        val book = synchronized(this) { load() }
        val own = book.find { it.path == game.file.absolutePath }
        if (own == null && book.any { it.name == game.saveName && it.slot.isEmpty() && File(it.path).isFile }) return emptyList()
        if (game.system.isJava) return listOfNotNull(javaSaves(File(data.saves, own?.slot.orEmpty()), game.saveName))
        return listOf(data.saves, data.states).flatMap { root -> filesOf(game.saveName, File(File(root, own?.slot.orEmpty()), game.system.coreFolder)) }.sortedByDescending { it.lastModified() }
    }

    /** Save trong game đang có; null khi chưa có. */
    fun ramOf(game: PcGame): File? = filesOf(game).find { it.name.equals("${game.file.nameWithoutExtension}.srm", ignoreCase = true) }

    /** Đúng tệp mà RetroArch sẽ đọc ở lần chơi tới, dù đã có hay chưa. */
    fun ramFile(game: PcGame, library: List<PcGame>) =
        File(File(File(data.saves, slotOf(game, library)), game.system.coreFolder), "${game.file.nameWithoutExtension}.srm")

    /** Thư mục riêng của một game Java; mọi thứ game ghi đều nằm trong đó. */
    fun javaDir(game: PcGame, library: List<PcGame>) = File(File(File(data.saves, slotOf(game, library)), game.system.coreFolder), game.saveFolder)

    /** Như [javaDir] nhưng không giữ chỗ cho game: null khi phải chơi thật mới biết save nằm đâu. */
    @Synchronized
    fun knownJavaDir(game: PcGame, library: List<PcGame>): File? {
        val book = load()
        val path = game.file.absolutePath
        val slot = book.find { it.path == path }?.slot ?: "".takeIf { book.none { it.name == game.saveName } && library.none { it.saveName == game.saveName && it.file.absolutePath != path } } ?: return null
        return File(File(File(data.saves, slot), game.system.coreFolder), game.saveFolder)
    }

    /** Một game Java có thể chia save ra nhiều kho: lấy kho ghi sau cùng. */
    private fun javaSaves(root: File, name: String): File? =
        javaDirs(root, name).flatMap { File(it, "rms").walk() + File(it, "nano").walk() }.filter { it.isFile && it.extension == "rms" }.maxByOrNull { it.lastModified() }

    private fun javaDirs(root: File, name: String) = File(root, JavaPlayer.FOLDER).listFiles { f -> f.isDirectory && f.name.equals(name, ignoreCase = true) }.orEmpty().toList()

    /** Tên save là tên game, rồi tới dấu chấm: Zelda.srm, Zelda.state1, Zelda.state.png. */
    private fun filesOf(name: String, dir: File) = dir.listFiles { f -> f.isFile && f.name.lowercase().startsWith("$name.") }.orEmpty().toList()

    /** Tính mã băm còn thiếu của [game], gọi lúc game đang chạy để người chơi không phải chờ. Tệp đã đổi nội dung thì tính lại. */
    fun remember(game: PcGame) {
        val path = game.file.absolutePath
        val old = synchronized(this) { load().find { it.path == path } } ?: return
        if (old.sha256 != null && old.isUnchanged()) return
        val fresh = entry(game, old.slot, sha256(game.file.inputStream()))
        synchronized(this) { save(load().map { if (it.path == path) fresh.copy(slot = it.slot) else it }) }
    }

    private fun entry(game: PcGame, slot: String, sha: String?) =
        Entry(game.saveName, game.file.absolutePath, slot, game.file.length(), game.file.lastModified(), sha)

    private fun Entry.isUnchanged() = File(path).let { it.isFile && it.length() == size && it.lastModified() == modified }

    /** Sổ hỏng thì đọc bản ghi lần trước. Hỏng cả hai thì cất sang một bên và lập sổ mới: không mở được game nào nữa còn tệ hơn. */
    private fun load(): List<Entry> {
        if (!file.isFile && !older.isFile) return emptyList()
        read(file)?.let { return it }
        val book = read(older) ?: emptyList()
        if (file.isFile) runCatching { Files.move(file.toPath(), File(file.path + ".hong").toPath(), StandardCopyOption.REPLACE_EXISTING) }
        return book
    }

    private fun read(from: File): List<Entry>? = if (!from.isFile) null else try {
        Json.decodeFromString<List<Entry>>(from.readText())
    } catch (_: IllegalArgumentException) { null } // tệp không còn là JSON; lỗi đọc đĩa thì vẫn ném ra như trước

    private fun save(book: List<Entry>) {
        if (read(file) != null) older.replaceWith { file.copyTo(it, overwrite = true) }
        file.replaceSafely { it.write(Json.encodeToString(book)) }
    }

    /** Thư mục save riêng `<tên>-<8 số đầu của mã game>` còn trên đĩa mà sổ không nhắc tới, kèm mã của game. */
    private fun ownFolderOf(game: PcGame, book: List<Entry>): Pair<String, String>? {
        val pattern = Regex(Regex.escape(game.saveName) + "-[0-9a-f]{8}(-[0-9a-f]+)?")
        val folders = data.saves.list { _, name -> pattern.matches(name) }.orEmpty().filter { name -> book.none { it.slot == name } }.sorted()
        if (folders.isEmpty()) return null
        val sha = sha256(game.file.inputStream())
        return folders.find { it.startsWith("${game.saveName}-${sha.take(8)}") }?.let { it to sha }
    }

    private fun shared(name: String) = "$name-dung-chung"

    /** Chép save và save nhanh của [name]; không bao giờ đè lên tệp đã có. */
    private fun copy(name: String, from: String, to: String) {
        for (root in listOf(data.saves, data.states)) for (core in PcCatalog.CORE_FOLDERS.values) {
            filesOf(name, File(File(root, from), core)).forEach {
                val target = File(File(File(root, to), core).apply { mkdirs() }, it.name)
                if (!target.exists()) target.replaceWith { half -> it.copyTo(half, overwrite = true) }
            }
        }
        for (dir in javaDirs(File(data.saves, from), name)) {
            dir.copyRecursively(File(File(data.saves, to), "${JavaPlayer.FOLDER}/${dir.name}")) { _, e -> if (e is FileAlreadyExistsException) OnErrorAction.SKIP else throw e }
        }
    }

    /** Windows không phân biệt chữ hoa, chữ thường trong tên tệp. */
    private val PcGame.saveName get() = (if (system.isJava) saveFolder else file.nameWithoutExtension).lowercase()

    /**
     * Tên thư mục save của game Java. Windows bỏ dấu chấm, dấu cách ở cuối tên, không mở chương trình trong thư mục quá sâu, và rào
     * không cho ghi vào đường dẫn có ".dll". Hai game ra cùng một tên thì được xếp chỗ riêng như hai game trùng tên.
     */
    private val PcGame.saveFolder get() = file.nameWithoutExtension.replace('.', '_').take(60).trimEnd { it == ' ' || it.isHighSurrogate() }.ifEmpty { "game" }
}
