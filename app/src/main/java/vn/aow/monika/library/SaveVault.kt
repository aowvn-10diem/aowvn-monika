package vn.aow.monika.library

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Kho lưu game do Monika quản lý, gói thành một tệp .zip (sao lưu / chuyển máy): save pin và save state của lõi
 * libretro, cheat, dữ liệu 3DS, save Ren'Py, RMS game Java và dữ liệu game web. Chỉ đọc/ghi save, không đụng lõi
 * hay cấu hình. Phần cần Android (WebView, sao lưu trước khi nhập) ở [SaveVaultFlow].
 *
 * Tên mục trong zip: đường dẫn tương đối `filesDir` (như các bản cũ), thêm `j2me/<suite>/<tệp RMS>` và [WEB_ENTRY].
 */
object SaveVault {
    /** Dữ liệu localStorage + IndexedDB của game web, mỗi dòng một bản ghi (`assets/save/webstore.js`). */
    const val WEB_ENTRY = "web/store.jsonl"
    private const val JAVA_PREFIX = "j2me/"

    /** Thư mục (tương đối filesDir) thuộc về save của người chơi. */
    private val roots = listOf("saves", "states", "cheats", "azahar/sdmc", "azahar/states", "azahar/cheats", "azahar/nand/data")

    /** Ren'Py: chỉ lấy `renpy-games/<id>/saves`, không lấy phần engine sinh ra cạnh đó. */
    private val renpySave = Regex("renpy-games/[^/]+/saves/.+")
    private val javaSave = Regex("j2me/([^/]+)/([^/]+\\.(rsh|rsr))")

    private fun files(c: Context, javaData: File?): List<Pair<String, File>> {
        val own = roots + File(c.filesDir, "renpy-games").listFiles().orEmpty().map { "renpy-games/${it.name}/saves" }
        val app = own.flatMap { root -> File(c.filesDir, root).walkTopDown().filter { it.isFile }.toList() }
            .map { it.relativeTo(c.filesDir).invariantSeparatorsPath to it }
        // RMS nằm ở <dữ liệu J2ME>/<suite>/*.rsh|rsr.
        val java = javaData?.listFiles().orEmpty().filter { it.isDirectory }.flatMap { suite ->
            suite.listFiles().orEmpty().filter { it.isFile && (it.extension == "rsh" || it.extension == "rsr") }
                .map { "$JAVA_PREFIX${suite.name}/${it.name}" to it }
        }
        return app + java
    }

    /** Số file & dung lượng đang có (hiện ở Cài đặt); không tính dữ liệu game web vì nằm trong WebView. */
    fun summary(c: Context, javaData: File?): Pair<Int, Long> =
        files(c, javaData).let { list -> list.size to list.sumOf { it.second.length() } }

    /** Ghi zip; [web] là tệp dữ liệu game web đã lấy sẵn (null hoặc rỗng thì không có). Trả số mục đã ghi. */
    fun write(c: Context, out: OutputStream, javaData: File?, web: File?): Int {
        val entries = files(c, javaData) + listOfNotNull(web?.takeIf { it.length() > 0 }?.let { WEB_ENTRY to it })
        ZipOutputStream(out.buffered()).use { zip ->
            for ((name, file) in entries) {
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return entries.size
    }

    /** Nội dung zip đã giải ra [dir] (đã lọc tên), chưa đụng vào save thật. */
    class Staged(val dir: File, val names: List<String>) {
        val web: File? get() = File(dir, WEB_ENTRY).takeIf { WEB_ENTRY in names }
        val files: List<String> get() = names.filter { it != WEB_ENTRY }
        val hasJava: Boolean get() = names.any { it.startsWith(JAVA_PREFIX) }
    }

    private fun accepted(name: String): Boolean {
        if (name.split('/').any { it == "" || it == "." || it == ".." } || '\\' in name) return false
        return name == WEB_ENTRY || javaSave.matches(name) || renpySave.matches(name) || roots.any { name.startsWith("$it/") }
    }

    /** Giải toàn bộ mục hợp lệ trước khi ghi gì: tệp zip hỏng giữa chừng thì save đang có còn nguyên. */
    fun stage(src: InputStream, dir: File): Staged {
        val root = dir.toPath().normalize()
        ZipInputStream(src.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !accepted(entry.name)) continue
                val file = File(dir, entry.name)
                // accepted() đã chặn ".."; kiểm lại trên đường dẫn thật ngay chỗ ghi.
                if (!file.toPath().normalize().startsWith(root)) continue
                if (!file.parentFile!!.isDirectory && !file.parentFile!!.mkdirs()) throw IOException("chưa tạo được thư mục tạm")
                file.outputStream().use { zip.copyTo(it) }
            }
        }
        // Danh sách lấy từ tệp đã nằm trên đĩa (không dùng tên mục zip); [dir] phải là thư mục mới.
        val names = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.sorted().toList()
        return Staged(dir, names)
    }

    /**
     * Ghi các file đã giải vào đúng chỗ (không gồm dữ liệu game web). [javaData] null thì bỏ qua mục Java.
     * Kho RMS nào có trong tệp nhập thì bản ghi cũ thừa của đúng kho đó bị xóa, tránh trộn hai bản save.
     */
    fun restoreFiles(c: Context, staged: Staged, javaData: File?): Int {
        var count = 0
        val incoming = staged.files.toSet()
        for (name in staged.files) {
            val java = javaSave.matchEntire(name)
            val target = if (java != null) {
                File(javaData ?: continue, "${java.groupValues[1]}/${java.groupValues[2]}")
            } else File(c.filesDir, name)
            if (!target.parentFile!!.isDirectory && !target.parentFile!!.mkdirs()) throw IOException("chưa tạo được thư mục save")
            replace(File(staged.dir, name), target)
            count++
            if (java != null && java.groupValues[3] == "rsh") removeStaleRecords(target, "$JAVA_PREFIX${java.groupValues[1]}", incoming)
        }
        return count
    }

    /** Chép ra tệp tạm cạnh đích rồi đổi tên đè: hết chỗ giữa chừng thì save đang có ở [target] còn nguyên. */
    private fun replace(source: File, target: File) {
        val temp = File.createTempFile(".monika-save-", ".tmp", target.parentFile)
        try {
            temp.outputStream().use { out ->
                source.inputStream().use { it.copyTo(out) }
                out.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun removeStaleRecords(header: File, prefix: String, incoming: Set<String>) {
        val store = header.name.removeSuffix(".rsh")
        header.parentFile!!.listFiles().orEmpty().filter { old ->
            old.name.startsWith("$store.") && old.name.endsWith(".rsr") &&
                old.name.removePrefix("$store.").removeSuffix(".rsr").toIntOrNull() != null &&
                "$prefix/${old.name}" !in incoming
        }.forEach { if (!it.delete()) throw IOException("chưa xóa được bản ghi Java cũ") }
    }
}
