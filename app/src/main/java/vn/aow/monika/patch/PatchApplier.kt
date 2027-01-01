package vn.aow.monika.patch

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Nhận diện định dạng patch theo chữ ký đầu tệp (đuôi tệp chỉ để gợi ý, đặc tả mục 3). */
object PatchFormats {
    /** Số byte đầu cần đọc để nhận diện. */
    const val HEAD = 8

    fun detect(head: ByteArray): PatchFormat? = when {
        head.startsWith("PATCH") -> PatchFormat.IPS
        head.startsWith("BPS1") -> PatchFormat.BPS
        head.startsWith("UPS1") -> PatchFormat.UPS
        head.size >= 4 && head.copyOf(4).contentEquals(XdeltaPatcher.MAGIC) -> PatchFormat.XDELTA
        head.startsWith("PPF") && head.size >= 5 && head[3].toInt() in 0x31..0x33 && head[4] == '0'.code.toByte() -> PatchFormat.PPF
        ApsPatcher.isN64(head) || ApsPatcher.isGba(head) -> PatchFormat.APS
        head.startsWith(RupPatcher.MAGIC) -> PatchFormat.RUP
        else -> null
    }

    fun detect(file: File): PatchFormat? = detect(readHead(file))

    /** Lời báo cho người chơi khi không nhận ra định dạng: nêu tên nếu là định dạng đã biết nhưng chưa có bộ áp. */
    fun unsupportedMessage(head: ByteArray): String = when {
        head.startsWith("BSDIFF40") -> "Bản vá BSDiff: chưa hỗ trợ."
        head.startsWith("%XDZ") -> "Bản vá xdelta 1 (cũ): chưa hỗ trợ."
        head.startsWith("NINJA") -> "Bản vá NINJA đời cũ: chưa hỗ trợ (chỉ hỗ trợ RUP NINJA 2.0)."
        else -> "Không nhận ra định dạng bản vá (hỗ trợ IPS, BPS, UPS, xdelta, PPF, APS, RUP)."
    }

    internal fun readHead(file: File): ByteArray = RandomAccessFile(file, "r").use { raf ->
        ByteArray(minOf(raf.length(), HEAD.toLong()).toInt()).also { raf.readFully(it) }
    }

    private fun ByteArray.startsWith(s: String) = size >= s.length && s.indices.all { this[it] == s[it].code.toByte() }
}

/**
 * G1b: áp mọi định dạng patch của Ghép bản Việt hóa, ghi ra tệp mới (không đụng ROM gốc).
 * IPS/BPS/UPS dùng [RomPatcher] trong RAM (ROM ≤ 256 MB); xdelta, PPF, APS, RUP đọc/ghi theo luồng cho ảnh đĩa lớn.
 * Mọi lỗi người chơi đọc được là [PatchException]; định dạng chưa có bộ áp thì báo "chưa hỗ trợ", không đoán.
 */
object PatchApplier {
    /** Giới hạn cho IPS/BPS/UPS (áp trong RAM), giống [PatchFlow]. */
    const val MAX_IN_MEMORY = 256L * 1024 * 1024
    /** Chừa thêm dung lượng trống ngoài kích thước đầu ra dự kiến. */
    private const val SPACE_MARGIN = 16L * 1024 * 1024
    /** Chừa thêm RAM cho phần còn lại của app khi cấp mảng lớn. */
    private const val HEAP_MARGIN = 16L * 1024 * 1024

    /** RAM heap còn cấp được (byte). Test thay để giả máy ít RAM. */
    internal var availableMemory: () -> Long = {
        val rt = Runtime.getRuntime()
        rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())
    }

    /** Thu gom rác trước khi đo lại. `Runtime.gc()` chứ không `System.gc()`: trên Android cái sau có thể không chạy. */
    internal var collectGarbage: () -> Unit = { Runtime.getRuntime().gc() }

    /** Báo lỗi đọc được trước khi cấp [bytes] byte nếu máy không đủ RAM, thay vì để OutOfMemoryError làm sập app. */
    internal fun requireMemory(bytes: Long) {
        if (bytes + HEAP_MARGIN <= availableMemory()) return
        // Số đo tính cả rác chưa thu gom là đang dùng: thu gom một lần rồi đo lại, vẫn thiếu mới từ chối.
        collectGarbage()
        if (bytes + HEAP_MARGIN > availableMemory()) throw PatchException(NO_MEMORY + " (cần khoảng ${(bytes + HEAP_MARGIN) / (1024 * 1024)} MB RAM trống).")
    }

    private const val NO_MEMORY = "Máy không đủ bộ nhớ để vá bản này. Hãy đóng bớt ứng dụng rồi thử lại"

    /**
     * Áp [patch] lên [source], ghi kết quả vào [out] (qua tệp `.part`, đổi tên khi xong; [out] đã có thì báo lỗi).
     * [expected]: định dạng khai trong manifest; khác chữ ký thật thì từ chối. [onProgress]: 0..100 (có thể ném
     * CancellationException để hủy). Trả về định dạng đã áp.
     */
    fun apply(
        source: SeekableSource,
        patch: File,
        out: File,
        expected: PatchFormat? = null,
        onProgress: (Int) -> Unit = {},
    ): PatchFormat {
        val head = PatchFormats.readHead(patch)
        val format = PatchFormats.detect(head) ?: throw PatchException(PatchFormats.unsupportedMessage(head))
        if (expected != null && expected != format) throw PatchException("Tệp patch là $format nhưng gói khai báo $expected. Gói hỏng hoặc bị sửa.")
        if (out.exists()) throw IOException("Tệp đầu ra đã có: ${out.name}")
        val dir = out.absoluteFile.parentFile ?: throw IOException("Không có thư mục ghi.")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Không tạo được thư mục ghi.")
        val reserve: (Long) -> Unit = { bytes ->
            val need = bytes + SPACE_MARGIN
            if (dir.usableSpace in 1 until need) throw PatchException("Không đủ dung lượng trống (cần khoảng ${need / (1024 * 1024)} MB).")
        }
        reserve(source.size)

        val tmp = File(dir, out.name + ".part")
        tmp.delete()
        var ok = false
        try {
            var last = -1
            val progress: (Int) -> Unit = { p -> val v = p.coerceIn(0, 100); if (v != last) { last = v; onProgress(v) } }
            progress(0)
            when (format) {
                PatchFormat.IPS, PatchFormat.BPS, PatchFormat.UPS -> applyInMemory(source, patch, tmp)
                else -> RandomAccessFile(tmp, "rw").use { raf ->
                    when (format) {
                        PatchFormat.XDELTA -> XdeltaPatcher.apply(source, patch, raf, progress)
                        PatchFormat.PPF -> PpfPatcher.apply(source, patch, raf, progress, reserve)
                        PatchFormat.APS -> ApsPatcher.apply(source, patch, raf, progress, reserve)
                        PatchFormat.RUP -> RupPatcher.apply(source, patch, raf, progress, reserve)
                        else -> error("không tới")
                    }
                }
            }
            if (!tmp.renameTo(out)) throw IOException("Không ghi được tệp sau khi vá.")
            ok = true
            progress(100)
            return format
        } catch (e: OutOfMemoryError) {
            // Lưới an toàn: OutOfMemoryError không phải Exception nên bộ nối không bắt được.
            throw PatchException("$NO_MEMORY.")
        } finally {
            if (!ok) tmp.delete()
        }
    }

    private fun applyInMemory(source: SeekableSource, patch: File, tmp: File) {
        if (source.size > MAX_IN_MEMORY || patch.length() > MAX_IN_MEMORY)
            throw PatchException("ROM quá lớn để vá bằng IPS/BPS/UPS (tối đa ${MAX_IN_MEMORY / (1024 * 1024)} MB).")
        // ROM + tệp vá + kết quả (cỡ ROM) cùng nằm trong RAM.
        requireMemory(source.size * 2 + patch.length())
        val rom = ByteArray(source.size.toInt())
        if (source.read(0, rom, 0, rom.size) != rom.size) throw IOException("Không đọc đủ ROM.")
        tmp.writeBytes(RomPatcher.apply(rom, patch.readBytes()))
    }
}
