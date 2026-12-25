package vn.aow.monika.pc

import vn.aow.monika.config.SaveProfile
import vn.aow.monika.library.GameSaveManifest
import vn.aow.monika.library.SaveFormats
import vn.aow.monika.library.SavePack
import vn.aow.monika.library.SaveTransferException
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Xuất và nhập save bằng đúng gói `.zip` của app Android; người dùng tự chép tệp giữa hai máy. */
class SaveTransfer(
    private val data: PcData,
    private val retroArch: RetroArch,
    private val profiles: Map<String, SaveProfile> = PcCatalog.config.saveTransfer.systems,
    private val write: (File, ByteArray) -> Unit = ::writeSynced,
) {
    /** @param backup thư mục giữ save cũ; null khi trước đó chưa có save. */
    class Imported(val message: String, val backup: File?)

    fun supports(game: PcGame) = game.system.id in SYSTEMS && game.system.id in profiles

    /** Đuôi tệp mà hộp chọn tệp cho thấy. */
    fun extensions(game: PcGame): List<String> = listOf("zip") + profiles.getValue(game.system.id).imports.keys

    fun export(game: PcGame, to: File) = retroArch.whileIdle {
        val ram = retroArch.slots.ramOf(game)
            ?: throw SaveTransferException("Game này chưa có save. Hãy lưu trong game, thoát game rồi xuất lại.")
        val bytes = ram.inputStream().use { SaveFormats.read(it) }
        SavePack.checkRam(bytes, game.system.id, profiles.getValue(game.system.id))
        to.replaceWith { SavePack.write(it.outputStream(), mapOf(SavePack.RAM to bytes), manifest(game)) }
    }

    /** Chỉ xuất save trong game: save nhanh gắn với đúng bản dựng của lõi, điện thoại không mở được save nhanh của máy tính. */
    internal fun manifest(game: PcGame) =
        GameSaveManifest(system = game.system.id, gameSha256 = romHash(game), core = game.system.core!!, coreVersion = "pc", files = listOf(SavePack.RAM))

    /** Đọc và kiểm xong [from] mới đụng tới save đang có; save cũ luôn được sao lưu trước. */
    fun import(game: PcGame, library: List<PcGame>, from: File): Imported {
        val (bytes, note) = read(game, from)
        return retroArch.whileIdle {
            val ram = retroArch.slots.ramFile(game, library)
            // Bật tự nạp save nhanh trong RetroArch thì bản tự động sẽ che mất save vừa nhập.
            val auto = File(File(data.states, ram.parentFile.relativeTo(data.saves).path), "${game.file.nameWithoutExtension}.state.auto")
            val backup = backUp(game, listOf(ram, auto).filter { it.isFile })
            try {
                if (auto.isFile && !auto.delete()) throw SaveTransferException("Không dời được save tự động cũ. Save cũ vẫn còn nguyên.")
                ram.parentFile.mkdirs()
                ram.replaceWith { write(it, bytes) }
            } catch (e: Exception) {
                backup?.resolve(auto.name)?.takeIf { it.isFile && !auto.exists() }?.copyTo(auto)
                throw e
            }
            Imported("Đã nhập save. $note".trim(), backup)
        }
    }

    private fun read(game: PcGame, from: File): Pair<ByteArray, String> = try {
        val profile = profiles.getValue(game.system.id)
        val files = from.inputStream().use { SavePack.read(from.name, it) }
        val pack = SavePack.open(files, game.system.id) { it == romHash(game) || (game.inZip != null && it == sha256(game.file.inputStream())) }
        if (pack == null) {
            val names = listOfNotNull(game.file.nameWithoutExtension, game.title, game.inZip?.substringAfterLast('/')?.substringBeforeLast('.'))
            val ram = SavePack.external(files, names, profile)
            SavePack.checkRam(ram, game.system.id, profile)
            ram to "Tệp này không ghi mã game nên Monika chỉ so được tên tệp."
        } else {
            val (manifest, writes) = pack
            SaveFormats.checked(!manifest.treeSnapshot, "Gói save không khớp hệ của game.")
            val ram = writes[SavePack.RAM] ?: throw SaveTransferException("Gói này chỉ có save nhanh, máy tính không dùng được. Hãy lưu trong game trên điện thoại rồi xuất lại.")
            SaveFormats.checked(manifest.core == game.system.core, "Gói save được tạo bằng lõi giả lập khác. Trên điện thoại, hãy đổi hệ ${game.system.name} về lõi mặc định, lưu trong game rồi xuất lại.")
            SavePack.checkRam(ram, game.system.id, profile)
            ram to if (writes.size > 1) "Save nhanh của điện thoại không dùng được trên máy tính nên được bỏ qua." else ""
        }
    } catch (e: SaveTransferException) {
        throw e
    } catch (e: Exception) {
        throw SaveTransferException("Không đọc được tệp này. Tệp bị hỏng hoặc không phải tệp save.").apply { initCause(e) }
    }

    /** Mỗi lần nhập một thư mục riêng, giữ nguyên tên tệp để nhập lại được ngay. */
    private fun backUp(game: PcGame, files: List<File>): File? {
        if (files.isEmpty()) return null
        val name = "${game.file.nameWithoutExtension} ${TIME.format(LocalDateTime.now())}"
        val dir = generateSequence(1) { it + 1 }.map { File(data.backups, if (it == 1) name else "$name ($it)") }.first { !it.exists() }
        if (!dir.mkdirs()) throw SaveTransferException("Không tạo được chỗ sao lưu save cũ nên chưa nhập.")
        files.forEach { old ->
            val bytes = old.readBytes()
            val copy = File(dir, old.name)
            writeSynced(copy, bytes)
            SaveFormats.checked(copy.readBytes().contentEquals(bytes), "Không sao lưu được save cũ nên chưa nhập.")
        }
        return dir
    }

    /** Mã của chính tệp game, kể cả khi nó nằm trong `.zip`: app Android tính trên tệp đã giải nén. */
    private fun romHash(game: PcGame): String = if (game.inZip == null) sha256(game.file.inputStream()) else
        openZip(game.file).use { zip -> sha256(zip.getInputStream(zip.getEntry(game.inZip))) }

    companion object {
        /** Hệ có save giống nhau ở hai bên: cùng lõi, cùng một vùng nhớ. Dreamcast lưu trong thẻ VMU mà app Android chưa chuyển. */
        private val SYSTEMS = setOf("gba", "nds", "ps1")
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")

        internal fun writeSynced(file: File, bytes: ByteArray) = file.outputStream().use { it.write(bytes); it.fd.sync() }
    }
}

internal fun sha256(source: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    source.use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
