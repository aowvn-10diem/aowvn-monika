package vn.aow.monika.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import vn.aow.monika.config.SaveProfile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Serializable
internal data class GameSaveManifest(
    val format: Int = 1,
    val system: String,
    val gameSha256: String,
    val core: String,
    val coreVersion: String,
    val files: List<String>,
    val treeSnapshot: Boolean = false,
)

/** Gói save `.zip` và save thô, phần không phụ thuộc Android. Bản PC biên dịch thẳng tệp này nên hai bên luôn cùng một định dạng. */
internal object SavePack {
    const val MANIFEST = "monika-save.json"
    const val RAM = "ram.srm"
    private val json = Json { ignoreUnknownKeys = false }

    fun filename(game: String, system: String?, date: LocalDate = LocalDate.now()): String =
        game.replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), "_").take(90).ifBlank { "game" } + "-$system-$date.zip"

    /** Nội dung tệp người dùng chọn: mọi mục nếu là ZIP, không thì một mục tên [filename]. */
    fun read(filename: String, input: InputStream): Map<String, ByteArray> {
        val buffered = input.buffered()
        buffered.mark(4); val signature = ByteArray(4); val count = buffered.read(signature); buffered.reset()
        val zipped = count == 4 && signature[0] == 0x50.toByte() && signature[1] == 0x4b.toByte()
        return if (zipped) SaveFormats.archive(buffered) else mapOf(filename to SaveFormats.read(buffered))
    }

    /** Gói do Monika xuất: đã đối chiếu hệ, file game và danh sách file. Null khi là save ngoài. */
    fun open(files: Map<String, ByteArray>, system: String, sameGame: (String) -> Boolean): Pair<GameSaveManifest, Map<String, ByteArray>>? {
        val meta = files[MANIFEST] ?: return null
        SaveFormats.checked(meta.size <= 65536, "Thông tin gói save quá lớn.")
        val manifest = json.decodeFromString<GameSaveManifest>(meta.toString(Charsets.UTF_8))
        SaveFormats.checked(manifest.format == 1 && manifest.system == system, "Gói save không khớp hệ của game.")
        SaveFormats.checked(sameGame(manifest.gameSha256), "Gói save không khớp file game này.")
        val writes = files - MANIFEST
        SaveFormats.checked(manifest.files.toSet() == writes.keys && manifest.files.size == writes.size, "Danh sách file trong gói save không khớp.")
        return manifest to writes
    }

    fun sameCore(manifest: GameSaveManifest, core: String) =
        SaveFormats.checked(manifest.core == core, "Gói save được tạo bằng lõi khác. Chọn đúng lõi trước khi nhập.")

    /** Save thô của app khác: đúng một file, tên trùng một trong [names]. */
    fun external(files: Map<String, ByteArray>, names: List<String>, profile: SaveProfile): ByteArray {
        SaveFormats.checked(files.size == 1, "ZIP ngoài phải có đúng một save của game; không nhận state ngoài.")
        val (name, bytes) = files.entries.single()
        val leaf = File(name)
        SaveFormats.checked(leaf.nameWithoutExtension.lowercase(Locale.ROOT) in names.map { it.lowercase(Locale.ROOT) }, "Tên file save không khớp game đã chọn.")
        return SaveFormats.convert(bytes, leaf.extension, profile)
    }

    fun checkRam(bytes: ByteArray, system: String, profile: SaveProfile) {
        SaveFormats.checked(bytes.size in profile.sizes, "SRAM trong gói có kích thước không khớp hệ.")
        if (system == "ps1") ConsoleSaveFormats.ps1(bytes)
    }

    fun write(output: OutputStream, files: Map<String, ByteArray>, manifest: GameSaveManifest) {
        ZipOutputStream(output.buffered()).use { zip -> (files + (MANIFEST to json.encodeToString(manifest).toByteArray())).forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
        } }
    }
}
