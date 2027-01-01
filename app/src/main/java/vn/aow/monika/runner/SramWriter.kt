package vn.aow.monika.runner

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicLong

/**
 * V202 PR3: ghi SRAM nguyên tử — ghi `.tmp`, fsync, rồi đổi tên đè tệp cũ.
 * Không xoá `.srm` cũ trước khi biết chắc tệp mới đã sẵn sàng: lỗi giữa chừng thì save cũ vẫn nguyên.
 */
internal object SramWriter {

    /** V202 PR3: chỉ một lượt ghi tại một thời điểm — hai lượt `saveSram` sát nhau không tranh `.tmp`. */
    @Synchronized
    fun writeAtomic(file: File, bytes: ByteArray): Boolean {
        val dir = file.parentFile ?: return false
        val tmp = File(dir, file.name + ".tmp")
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            move(tmp, file)
            true
            // diag: bỏ qua lỗi ghi tệp tại đây — nơi gọi nhận false và báo Diagnostics (không nuốt im lặng).
        } catch (error: Exception) {
            tmp.delete()
            false
        }
    }

    /** Android API 26+: đổi tên đè nguyên tử; hệ tệp không hỗ trợ thì đổi tên đè thường (không xoá trước). */
    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            // diag: bỏ qua lỗi ATOMIC_MOVE khi hệ tệp không hỗ trợ — chuyển sang đổi tên đè thường ngay dưới.
        } catch (_: Exception) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/**
 * Nơi ghi `.srm` của một phiên chơi.
 *
 * [unread] = lúc mở game có tệp `.srm` mà **không đọc được** ([SramLoad.Outcome.Unreadable]): bộ nhớ save của lõi đang
 * trống, ghi đè như thường là xoá mất save của người chơi. Khi đó save trống thì không ghi; có nội dung mới thì dời
 * tệp cũ sang `<tên>.giu-lai[-n]` rồi mới ghi; dời không được thì thôi, giữ tệp cũ.
 */
internal class SramFile(private val file: File) {
    @Volatile var unread = false

    private val tickets = AtomicLong()
    private var newest = 0L
    private var onDisk: ByteArray? = null
    private var lastSeen: ByteArray? = null

    /** Số thứ tự lượt chụp, lấy TRƯỚC khi chụp: bản chụp cũ tới đĩa muộn không được đè bản mới hơn. */
    fun ticket(): Long = tickets.incrementAndGet()

    /** Nội dung `.srm` vừa đọc lúc mở game → [autoSave] không ghi lại đúng nội dung đó. */
    @Synchronized
    fun loaded(bytes: ByteArray) { onDisk = bytes }

    /**
     * Ghi định kỳ khi đang chơi. Chỉ ghi khi nội dung khác trên đĩa **và** giống hệt lượt chụp trước: game ghi save
     * kéo dài nhiều khung hình, chụp giữa chừng mà ghi ngay là thay save tốt bằng save dở. Save trống thì để lúc rời game.
     */
    @Synchronized
    fun autoSave(bytes: ByteArray, ticket: Long = ticket()): Boolean {
        if (ticket < newest || bytes.isEmpty()) return true
        val settled = lastSeen?.contentEquals(bytes) == true
        lastSeen = bytes
        if (!settled || onDisk?.contentEquals(bytes) == true || isBlank(bytes)) return true
        return write(bytes, ticket)
    }

    @Synchronized
    fun write(bytes: ByteArray, ticket: Long = ticket()): Boolean {
        if (ticket < newest) return true
        newest = ticket
        if (unread) {
            if (isBlank(bytes)) return true
            if (file.exists() && !file.renameTo(keptName())) return false
        }
        return SramWriter.writeAtomic(file, bytes).also {
            if (it) {
                unread = false
                onDisk = bytes
            }
        }
    }

    private fun isBlank(bytes: ByteArray) = bytes.all { it == bytes[0] }

    private fun keptName(): File = generateSequence(1) { it + 1 }
        .map { File(file.parentFile, file.name + KEPT + if (it == 1) "" else "-$it") }.first { !it.exists() }

    private companion object { const val KEPT = ".giu-lai" }
}
