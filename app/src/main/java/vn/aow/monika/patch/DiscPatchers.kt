package vn.aow.monika.patch

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * PPF 1.0/2.0/3.0 (bản vá ảnh đĩa PS1/PS2): ghi đè từng khối lên bản sao ROM.
 * PPF2 kiểm kích thước ảnh gốc; PPF2/PPF3 có "block check" thì so 1024 byte của ảnh gốc. PPF không có tổng kiểm đầu ra.
 * Khối ghi quá cuối ảnh thì tệp dài ra (giống Rom Patcher JS), có trần.
 */
internal object PpfPatcher {
    /** Trần cho phần PPF ghi thêm sau cuối ảnh gốc: gấp đôi ảnh, ít nhất thêm 64 MB [CHƯA KIỂM]. */
    private const val PPF_MIN_GROW = 64L * 1024 * 1024
    private const val PPF_RESERVE_STEP = 16L * 1024 * 1024
    private const val BEGIN_DIZ = "@BEGIN_FILE_ID.DIZ"
    private const val END_DIZ = "@END_FILE_ID.DIZ"

    fun apply(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit, reserve: (Long) -> Unit = {}) {
        val len = patch.length()
        val head = ByteArray(minOf(len, 1084L).toInt())
        RandomAccessFile(patch, "r").use { it.readFully(head) }
        if (head.size < 56 || head[0] != 'P'.code.toByte() || head[1] != 'P'.code.toByte() || head[2] != 'F'.code.toByte())
            throw PatchException("Không phải bản vá PPF.")
        val version = head[3] - '0'.code.toByte()
        var dataStart: Int
        var blockOffset = -1L
        var undo = false
        when (version) {
            1 -> dataStart = 56
            2 -> {
                if (head.size < 1084) throw PatchException("Bản vá PPF bị cắt cụt.")
                val imageSize = le32(head, 56)
                if (imageSize != source.size) throw PatchException("ROM không đúng bản mà bản vá PPF này yêu cầu (sai kích thước ảnh đĩa).")
                blockOffset = 0x9320; dataStart = 1084
            }
            3 -> {
                if (head.size < 60) throw PatchException("Bản vá PPF bị cắt cụt.")
                val imageType = head[56].toInt() and 0xFF
                val blockCheck = head[57].toInt() != 0
                undo = head[58].toInt() != 0
                dataStart = 60
                if (blockCheck) {
                    if (head.size < 1084) throw PatchException("Bản vá PPF bị cắt cụt.")
                    blockOffset = if (imageType == 1) 0x80A0 else 0x9320
                    dataStart = 1084
                }
            }
            else -> throw PatchException("Bản vá PPF phiên bản $version: chưa hỗ trợ.")
        }
        if (blockOffset >= 0) {
            val want = head.copyOfRange(dataStart - 1024, dataStart)
            val have = ByteArray(1024)
            if (source.read(blockOffset, have, 0, 1024) != 1024 || !have.contentEquals(want))
                throw PatchException("ROM không đúng bản mà bản vá PPF này yêu cầu (sai khối kiểm tra).")
        }
        val dataEnd = len - dizLength(patch, len, version)
        if (dataEnd < dataStart) throw PatchException("Bản vá PPF bị hỏng.")

        PatchIo.copyInto(source, out, source.size, reserve)
        // Bản vá PPF tạo từ ROM đích dài hơn (vd. Rom Patcher JS) ghi quá cuối ảnh gốc: cho tệp dài ra như các bộ áp khác,
        // nhưng có trần để bản vá lạ không đòi tệp khổng lồ, và kiểm dung lượng trống mỗi lần vượt mức đã kiểm.
        val maxGrow = maxOf(source.size * 2, source.size + PPF_MIN_GROW)
        var reserved = source.size
        PatchInput(patch, dataEnd).use { p ->
            p.skip(dataStart.toLong())
            val buf = ByteArray(255)
            while (p.remaining > 0) {
                val offset = if (version == 3) p.u64le() else p.u32le()
                val n = p.u8()
                p.readFully(buf, 0, n)
                if (undo) p.skip(n.toLong())
                if (offset < 0 || offset + n > maxGrow) throw PatchException("Bản vá PPF ghi quá xa cuối ảnh đĩa (ROM không đúng bản hoặc bản vá hỏng).")
                if (offset + n > reserved) { reserved = minOf(maxGrow, offset + n + PPF_RESERVE_STEP); reserve(reserved) }
                out.seek(offset); out.write(buf, 0, n)
                onProgress((p.pos * 100 / dataEnd.coerceAtLeast(1)).toInt())
            }
        }
    }

    /** Độ dài khối FILE_ID.DIZ ở cuối tệp (0 nếu không có). PPF2 ghi độ dài 4 byte, PPF3 ghi 2 byte; kiểm cả hai dấu mở/đóng. */
    private fun dizLength(patch: File, len: Long, version: Int): Long {
        if (version < 2) return 0
        RandomAccessFile(patch, "r").use { raf ->
            for (lenBytes in if (version == 2) intArrayOf(4, 2) else intArrayOf(2, 4)) {
                val endMark = len - lenBytes - END_DIZ.length
                if (endMark < 0) continue
                val mark = ByteArray(END_DIZ.length + lenBytes)
                raf.seek(endMark); raf.readFully(mark)
                if (String(mark, 0, END_DIZ.length, Charsets.ISO_8859_1) != END_DIZ) continue
                var textLen = 0L
                for (i in 0 until lenBytes) textLen = textLen or ((mark[END_DIZ.length + i].toLong() and 0xFF) shl (8 * i))
                val total = BEGIN_DIZ.length + textLen + END_DIZ.length + lenBytes
                if (total > len) continue
                val begin = ByteArray(BEGIN_DIZ.length)
                raf.seek(len - total); raf.readFully(begin)
                if (String(begin, Charsets.ISO_8859_1) == BEGIN_DIZ) return total
            }
        }
        return 0
    }

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)
}

/**
 * APS: biến thể N64 (`APS10`, ghi đè/RLE, kiểm mã cart + CRC trong header ROM) và biến thể GBA (`APS1`,
 * khối XOR 64 KB có CRC16 nguồn/đích). Thứ tự byte nhỏ trước.
 */
internal object ApsPatcher {
    private const val GBA_BLOCK = 0x10000

    fun isN64(head: ByteArray) = head.size >= 6 && String(head, 0, 5, Charsets.ISO_8859_1) == "APS10" && head[5].toInt() in 0..1
    fun isGba(head: ByteArray) = head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "APS1"

    fun apply(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit, reserve: (Long) -> Unit = {}) {
        val head = ByteArray(minOf(patch.length(), 8L).toInt())
        RandomAccessFile(patch, "r").use { it.readFully(head) }
        when {
            isN64(head) -> applyN64(source, patch, out, onProgress, reserve)
            isGba(head) -> applyGba(source, patch, out, onProgress, reserve)
            else -> throw PatchException("Không phải bản vá APS.")
        }
    }

    private fun applyN64(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit, reserve: (Long) -> Unit) {
        PatchInput(patch).use { p ->
            p.skip(5)
            val type = p.u8()
            p.u8() // cách mã hóa mô tả
            p.skip(50) // mô tả
            if (type == 1) {
                p.u8() // định dạng ROM N64 gốc
                val cartId = p.bytes(3); val crc = p.bytes(8); p.skip(5)
                val haveCart = ByteArray(3); val haveCrc = ByteArray(8)
                if (source.read(0x3C, haveCart, 0, 3) != 3 || source.read(0x10, haveCrc, 0, 8) != 8 ||
                    !haveCart.contentEquals(cartId) || !haveCrc.contentEquals(crc)
                ) throw PatchException("ROM không đúng bản mà bản vá APS này yêu cầu (sai mã cart hoặc CRC).")
            }
            val outSize = p.u32le()
            PatchIo.copyInto(source, out, outSize, reserve)
            val total = patch.length().coerceAtLeast(1)
            val buf = ByteArray(255)
            while (p.remaining > 0) {
                val offset = p.u32le()
                val n = p.u8()
                if (n == 0) {
                    val value = p.u8().toByte(); val count = p.u8()
                    if (offset + count > outSize) throw corrupt()
                    java.util.Arrays.fill(buf, 0, count, value)
                    out.seek(offset); out.write(buf, 0, count)
                } else {
                    p.readFully(buf, 0, n)
                    if (offset + n > outSize) throw corrupt()
                    out.seek(offset); out.write(buf, 0, n)
                }
                onProgress((p.pos * 100 / total).toInt())
            }
        }
    }

    private fun applyGba(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit, reserve: (Long) -> Unit) {
        PatchInput(patch).use { p ->
            p.skip(4)
            val srcSize = p.u32le(); val outSize = p.u32le()
            if (srcSize != source.size) throw PatchException("ROM không đúng bản mà bản vá APS này yêu cầu (sai kích thước).")
            PatchIo.copyInto(source, out, outSize, reserve)
            val total = patch.length().coerceAtLeast(1)
            val src = ByteArray(GBA_BLOCK); val xor = ByteArray(GBA_BLOCK)
            while (p.remaining > 0) {
                val offset = p.u32le()
                val srcCrc = p.u16le(); val dstCrc = p.u16le()
                p.readFully(xor)
                if (offset >= maxOf(srcSize, outSize)) throw corrupt()
                source.readPadded(offset, src, 0, GBA_BLOCK)
                if (crc16(src) != srcCrc) throw PatchException("ROM không đúng bản mà bản vá APS này yêu cầu (sai CRC16).")
                for (i in 0 until GBA_BLOCK) src[i] = (src[i].toInt() xor xor[i].toInt()).toByte()
                if (crc16(src) != dstCrc) throw PatchException("Vá xong nhưng kết quả sai CRC16. Bản vá APS hỏng.")
                val n = minOf(GBA_BLOCK.toLong(), outSize - offset).toInt()
                if (n > 0) { out.seek(offset); out.write(src, 0, n) }
                onProgress((p.pos * 100 / total).toInt())
            }
        }
    }

    /** CRC-16/CCITT-FALSE (đa thức 0x1021, khởi tạo 0xFFFF). [CHƯA KIỂM] với bản vá APS GBA thật. */
    internal fun crc16(b: ByteArray): Int {
        var crc = 0xFFFF
        for (x in b) {
            crc = crc xor ((x.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }

    private fun corrupt() = PatchException("Bản vá APS bị hỏng.")
}

/**
 * RUP (NINJA 2.0): khối XOR theo tệp, có MD5 nguồn và đích. Gói nhiều tệp thì chọn mục có MD5 nguồn khớp ROM.
 * Kiểm MD5 đầu ra, nên cài đặt sai cũng chỉ báo lỗi chứ không ra tệp hỏng.
 */
internal object RupPatcher {
    const val MAGIC = "NINJA2"
    private const val HEADER = 0x800

    fun apply(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit, reserve: (Long) -> Unit = {}) {
        val srcMd5 = md5(source.size) { pos, buf, n -> source.read(pos, buf, 0, n) }
        onProgress(10)
        var applied = false
        var active = false
        var targetSize = 0L
        var targetMd5: ByteArray? = null
        PatchInput(patch).use { p ->
            val magic = String(p.bytes(6), Charsets.ISO_8859_1)
            if (magic != MAGIC) throw PatchException("Không phải bản vá RUP (NINJA 2.0).")
            p.skip((HEADER - 6).toLong())
            val total = patch.length().coerceAtLeast(1)
            val a = ByteArray(PatchIo.CHUNK); val b = ByteArray(PatchIo.CHUNK)
            loop@ while (true) {
                when (val cmd = p.u8()) {
                    0x00 -> break@loop
                    0x01 -> {
                        if (active) break@loop // đã áp xong tệp khớp
                        p.skip(vlv(p)) // tên tệp
                        p.u8() // loại ROM
                        val inSize = vlv(p); val outSize = vlv(p)
                        val inMd5 = p.bytes(16); val outMd5 = p.bytes(16)
                        var overflowMode = 0; var overflowLen = 0L
                        if (inSize != outSize) { overflowMode = p.u8(); overflowLen = vlv(p) }
                        if (inSize == source.size && inMd5.contentEquals(srcMd5)) {
                            active = true; applied = true; targetSize = outSize; targetMd5 = outMd5
                            PatchIo.copyInto(source, out, outSize, reserve)
                            if (overflowMode == 'A'.code) {
                                // Phần nối thêm khi đích dài hơn nguồn: dữ liệu lưu dạng XOR 0xFF.
                                if (inSize + overflowLen > outSize) throw corrupt()
                                var pos = inSize; var left = overflowLen
                                while (left > 0) {
                                    val n = minOf(left, a.size.toLong()).toInt()
                                    p.readFully(a, 0, n)
                                    for (i in 0 until n) a[i] = (a[i].toInt() xor 0xFF).toByte()
                                    out.seek(pos); out.write(a, 0, n); pos += n; left -= n
                                }
                            } else {
                                p.skip(overflowLen)
                            }
                        } else {
                            p.skip(overflowLen)
                        }
                    }
                    0x02 -> {
                        val offset = vlv(p); var left = vlv(p)
                        if (!active) { p.skip(left); continue@loop }
                        if (offset + left > targetSize) throw corrupt()
                        var pos = offset
                        while (left > 0) {
                            val n = minOf(left, a.size.toLong()).toInt()
                            p.readFully(a, 0, n)
                            source.readPadded(pos, b, 0, n)
                            for (i in 0 until n) b[i] = (b[i].toInt() xor a[i].toInt()).toByte()
                            out.seek(pos); out.write(b, 0, n); pos += n; left -= n
                        }
                        onProgress(10 + (p.pos * 80 / total).toInt())
                    }
                    else -> throw PatchException("Bản vá RUP bị hỏng (lệnh $cmd).")
                }
            }
        }
        if (!applied) throw PatchException("ROM không đúng bản mà bản vá RUP này yêu cầu (sai MD5).")
        val outMd5 = md5(targetSize) { pos, buf, n -> PatchIo.readExactly(out, pos, buf, 0, n); n }
        if (!outMd5.contentEquals(targetMd5)) throw PatchException("Vá xong nhưng kết quả sai MD5. Có thể ROM không đúng bản.")
        onProgress(100)
    }

    /** Số độ dài biến đổi của NINJA2: 1 byte số lượng byte, rồi giá trị byte thấp trước. */
    private fun vlv(p: PatchInput): Long {
        val n = p.u8()
        if (n > 7) throw corrupt()
        var v = 0L
        for (i in 0 until n) v = v or (p.u8().toLong() shl (8 * i))
        return v
    }

    private inline fun md5(size: Long, read: (Long, ByteArray, Int) -> Int): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(PatchIo.CHUNK)
        var pos = 0L
        while (pos < size) {
            val n = minOf(buf.size.toLong(), size - pos).toInt()
            val r = read(pos, buf, n)
            if (r != n) throw PatchException("Không đọc đủ dữ liệu ROM.")
            md.update(buf, 0, n); pos += n
        }
        return md.digest()
    }

    private fun corrupt() = PatchException("Bản vá RUP bị hỏng.")
}
