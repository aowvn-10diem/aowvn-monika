package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Một lõi Windows tải khi cần: mục `pcCores.<id>` trong `config/monika-config.json`, id trùng `systems[].core`. */
@Serializable
data class PcCore(val url: String = "", val sha256: String = "", val version: String = "") {
    val valid: Boolean get() = Web.secure(url) != null && SHA.matches(sha256) && VERSION.matches(version)

    private companion object {
        val SHA = Regex("[0-9a-f]{64}")
        val VERSION = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,80}")
    }
}

/**
 * Lõi đóng kèm trong app và lõi tải thêm. Lõi tải thêm nằm trong [dir] theo `<id>/<phiên bản>`,
 * chỉ được giải nén khi tệp tải về đúng SHA-256 trong config.
 */
class CoreStore(
    private val bundled: File,
    private val dir: File,
    /** `system_directory` của RetroArch: lõi như PPSSPP cần thêm tệp ở đây, gói để trong `he-thong/`. */
    private val system: File,
    private val cores: Map<String, PcCore>,
    private val download: (url: String, to: File, onBytes: (Long) -> Unit) -> Unit = { url, to, onBytes -> Web.download(url, to, MAX_ZIP, onBytes) },
) {
    /** Tệp lõi dùng được ngay, null khi phải tải. */
    fun find(id: String): File? = File(bundled, "${id}_libretro.dll").takeIf { it.isFile } ?: cores[id]?.takeIf { it.valid }?.let { coreIn(folder(id, it)) }

    /** Chưa có trong máy nhưng tải được. */
    fun canDownload(id: String): Boolean = find(id) == null && cores[id]?.valid == true

    /** Tải, kiểm rồi giải nén. Đứt giữa chừng hay sai mã thì không để lại gì ngoài tệp tạm, lần sau tải lại. */
    @Synchronized
    fun fetch(id: String, onBytes: (Long) -> Unit = {}): File {
        find(id)?.let { return it }
        val core = cores[id]?.takeIf { it.valid } ?: throw IOException("Chưa có bản Windows của lõi này")
        val target = folder(id, core)
        val zip = File(dir, "$id.tai-do")
        val temp = File(dir, "$id.giai-nen")
        try {
            zip.parentFile.mkdirs()
            download(core.url, zip, onBytes)
            if (sha256(zip) != core.sha256) throw IOException("Tệp tải về không khớp mã kiểm tra")
            temp.deleteRecursively()
            unpack(zip, temp)
            coreIn(temp) ?: throw IOException("Gói tải về không có lõi")
            File(temp, "he-thong").takeIf { it.isDirectory }?.copyRecursively(system, overwrite = true)
            target.deleteRecursively()
            target.parentFile.mkdirs()
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            zip.delete()
            temp.deleteRecursively()
        }
        target.parentFile.listFiles()?.filter { it != target }?.forEach { it.deleteRecursively() } // bản cũ
        return checkNotNull(coreIn(target))
    }

    private fun folder(id: String, core: PcCore) = File(dir, "$id/${core.version}")

    private fun coreIn(folder: File): File? = folder.listFiles()?.singleOrNull { it.name.endsWith("_libretro.dll") }

    private fun unpack(zip: File, to: File) = openZip(zip).use { z ->
        var total = 0L
        z.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
            val out = File(to, entry.name)
            if (!out.canonicalFile.toPath().startsWith(to.canonicalFile.toPath())) throw IOException("Gói tải về có đường dẫn lạ")
            out.parentFile.mkdirs()
            z.getInputStream(entry).use { input ->
                out.outputStream().use { o ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNPACKED) throw IOException("Gói tải về quá lớn")
                        o.write(buffer, 0, n)
                    }
                }
            }
        }
    }

    companion object {
        const val MAX_ZIP = 200L shl 20
        const val MAX_UNPACKED = 600L shl 20
    }
}
