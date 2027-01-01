package vn.aow.monika.patch

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Adler32

/**
 * Giải mã xdelta3 / VCDIFF (RFC 3284) theo từng cửa sổ: ROM gốc đọc theo vị trí, đầu ra ghi tuần tự, chỉ giữ một
 * cửa sổ đích trong RAM. Hỗ trợ bảng mã mặc định, bộ nhớ địa chỉ near/same, cửa sổ VCD_SOURCE/VCD_TARGET,
 * phần đầu ứng dụng, tổng kiểm Adler-32 và nén thứ cấp LZMA (mặc định của xdelta3 có liblzma) của xdelta3.
 * Nén thứ cấp DJW/FGK và bảng mã riêng: báo chưa hỗ trợ.
 */
internal object XdeltaPatcher {
    val MAGIC = byteArrayOf(0xD6.toByte(), 0xC3.toByte(), 0xC4.toByte(), 0x00)
    /** Cửa sổ đích lớn nhất giữ trong RAM. xdelta3 mặc định 8 MB, tối đa 16 MB. */
    const val MAX_TARGET_WINDOW = 64L * 1024 * 1024

    private const val VCD_DECOMPRESS = 0x01
    private const val VCD_CODETABLE = 0x02
    private const val VCD_APPHEADER = 0x04
    private const val VCD_SOURCE = 0x01
    private const val VCD_TARGET = 0x02
    private const val VCD_ADLER32 = 0x04

    private const val NOOP = 0
    private const val ADD = 1
    private const val RUN = 2
    private const val COPY = 3
    private const val NEAR = 4
    private const val SAME = 3

    /** Bảng mã mặc định (RFC 3284 mục 5.6): mỗi mục 6 số type1,size1,mode1,type2,size2,mode2. */
    private val TABLE: IntArray = IntArray(256 * 6).also { t ->
        var i = 0
        fun add(t1: Int, s1: Int, m1: Int, t2: Int = NOOP, s2: Int = 0, m2: Int = 0) {
            t[i * 6] = t1; t[i * 6 + 1] = s1; t[i * 6 + 2] = m1; t[i * 6 + 3] = t2; t[i * 6 + 4] = s2; t[i * 6 + 5] = m2; i++
        }
        add(RUN, 0, 0)
        for (s in 0..17) add(ADD, s, 0)
        for (m in 0..8) { add(COPY, 0, m); for (s in 4..18) add(COPY, s, m) }
        for (m in 0..5) for (a in 1..4) for (c in 4..6) add(ADD, a, 0, COPY, c, m)
        for (m in 6..8) for (a in 1..4) add(ADD, a, 0, COPY, 4, m)
        for (m in 0..8) add(COPY, 4, m, ADD, 1, 0)
        check(i == 256)
    }

    fun apply(source: SeekableSource, patch: File, out: RandomAccessFile, onProgress: (Int) -> Unit) {
        out.setLength(0)
        PatchInput(patch).use { p ->
            val magic = ByteArray(4).also { p.readFully(it) }
            if (!magic.contentEquals(MAGIC)) throw PatchException("Không phải bản vá xdelta/VCDIFF.")
            val hdr = p.u8()
            // Có khai bộ nén thứ cấp nhưng cửa sổ nào không nén (Delta_Indicator = 0) vẫn giải được.
            val secondary = if (hdr and VCD_DECOMPRESS != 0) p.u8() else 0
            if (hdr and VCD_CODETABLE != 0) throw PatchException("Bản vá xdelta dùng bảng mã riêng: chưa hỗ trợ.")
            if (hdr and 0xF8 != 0) throw PatchException("Bản vá xdelta bị hỏng (cờ lạ).")
            if (hdr and VCD_APPHEADER != 0) p.skip(p.varintBE())

            var outPos = 0L
            val total = patch.length().coerceAtLeast(1)
            while (true) {
                val winInd = p.u8OrEnd()
                if (winInd < 0) break
                if (winInd and 0xF8 != 0 || (winInd and VCD_SOURCE != 0 && winInd and VCD_TARGET != 0)) throw PatchException("Bản vá xdelta bị hỏng (cửa sổ lạ).")
                var segLen = 0L; var segPos = 0L
                if (winInd and (VCD_SOURCE or VCD_TARGET) != 0) { segLen = p.varintBE(); segPos = p.varintBE() }
                val fromTarget = winInd and VCD_TARGET != 0
                if (fromTarget) {
                    if (segPos + segLen > outPos) throw PatchException("Bản vá xdelta bị hỏng (đoạn đích chưa có).")
                } else if (segLen > 0 && segPos + segLen > source.size) {
                    throw PatchException("ROM không đúng bản mà bản vá xdelta này yêu cầu (ROM ngắn hơn).")
                }
                p.varintBE() // độ dài phần mã hóa delta
                val targetLen = p.varintBE()
                if (targetLen > MAX_TARGET_WINDOW) throw PatchException("Bản vá xdelta có cửa sổ quá lớn (${targetLen / (1024 * 1024)} MB).")
                val deltaInd = p.u8()
                if (deltaInd and 0xF8 != 0) throw PatchException("Bản vá xdelta bị hỏng (cờ lạ).")
                if (deltaInd != 0 && secondary != LZMA_ID) throw PatchException("Bản vá xdelta dùng nén thứ cấp ${secondaryName(secondary)}: chưa hỗ trợ. Hãy tạo lại bản vá với tùy chọn -S none.")
                val dataLen = p.varintBE(); val instLen = p.varintBE(); val addrLen = p.varintBE()
                val adler = if (winInd and VCD_ADLER32 != 0) p.u32be() else null
                // Giới hạn theo độ dài cửa sổ: dữ liệu ADD/RUN không thể dài hơn đích; mã lệnh và địa chỉ
                // của bản vá thật nhỏ hơn đích nhiều. Bản vá tự khai số lớn hơn thì coi là hỏng, không cấp mảng.
                val data = section(p.bytes(dataLen), deltaInd and 0x01 != 0, targetLen)
                val inst = section(p.bytes(instLen), deltaInd and 0x02 != 0, 2 * targetLen + 64)
                val addr = section(p.bytes(addrLen), deltaInd and 0x04 != 0, 4 * targetLen + 64)
                PatchApplier.requireMemory(targetLen)
                val target = ByteArray(targetLen.toInt())
                Window(source, out, fromTarget, segPos, segLen, data, inst, addr, target).run()
                if (adler != null) {
                    val a = Adler32().also { it.update(target) }.value
                    if (a != adler) throw PatchException("Vá xong nhưng kết quả sai tổng kiểm. Có thể ROM không đúng bản.")
                }
                out.seek(outPos)
                out.write(target)
                outPos += target.size
                onProgress((p.pos * 100 / total).toInt())
            }
            out.setLength(outPos)
        }
    }

    private const val LZMA_ID = 2

    /**
     * Mục nén LZMA của xdelta3: số nguyên VCDIFF = độ dài sau giải nén, rồi một luồng .xz bị cắt sau lần xả đồng bộ
     * (không có chỉ mục/chân luồng). Chỉ đọc đúng số byte đã khai, không đòi hết luồng.
     */
    private fun section(raw: ByteArray, compressed: Boolean, max: Long): ByteArray {
        if (!compressed) {
            if (raw.size > max) throw PatchException("Bản vá xdelta bị hỏng (khối quá lớn).")
            return raw
        }
        var i = 0; var size = 0L
        while (true) {
            if (i >= raw.size || i >= 9) throw PatchException("Bản vá xdelta bị hỏng.")
            val x = raw[i++].toInt() and 0xFF
            size = (size shl 7) or (x and 0x7F).toLong()
            if (x and 0x80 == 0) break
        }
        if (size > max) throw PatchException("Bản vá xdelta bị hỏng (khối quá lớn).")
        PatchApplier.requireMemory(size)
        val out = ByteArray(size.toInt())
        try {
            org.tukaani.xz.SingleXZInputStream(java.io.ByteArrayInputStream(raw, i, raw.size - i), XZ_MEMORY_KB).use { xz ->
                var n = 0
                while (n < out.size) {
                    val r = xz.read(out, n, out.size - n)
                    if (r < 0) break
                    n += r
                }
                if (n != out.size) throw PatchException("Bản vá xdelta bị hỏng (sai độ dài khối nén).")
            }
        } catch (e: org.tukaani.xz.MemoryLimitException) {
            throw PatchException("Bản vá xdelta cần quá nhiều bộ nhớ để giải nén.")
        } catch (e: PatchException) {
            throw e
        } catch (e: java.io.IOException) {
            throw PatchException("Bản vá xdelta bị hỏng (khối nén LZMA).")
        }
        return out
    }

    /** Giới hạn bộ nhớ bộ giải .xz (KiB). xdelta3 dùng mức nén thấp nên từ điển nhỏ. */
    private const val XZ_MEMORY_KB = 64 * 1024

    private fun secondaryName(id: Int) = when (id) { 1 -> "DJW"; 2 -> "LZMA"; 16 -> "FGK"; else -> "#$id" }

    private class Window(
        val source: SeekableSource, val out: RandomAccessFile, val fromTarget: Boolean,
        val segPos: Long, val segLen: Long,
        val data: ByteArray, val inst: ByteArray, val addr: ByteArray, val target: ByteArray,
    ) {
        var dataPos = 0; var instPos = 0; var addrPos = 0; var t = 0
        val near = LongArray(NEAR); var nextSlot = 0
        val same = LongArray(SAME * 256)

        fun run() {
            while (instPos < inst.size) {
                val e = (inst[instPos++].toInt() and 0xFF) * 6
                exec(TABLE[e], TABLE[e + 1], TABLE[e + 2])
                exec(TABLE[e + 3], TABLE[e + 4], TABLE[e + 5])
            }
            if (t != target.size || dataPos != data.size || addrPos != addr.size) throw PatchException("Bản vá xdelta bị hỏng (sai kích thước cửa sổ).")
        }

        private fun exec(type: Int, size0: Int, mode: Int) {
            if (type == NOOP) return
            val size = if (size0 == 0) instVarint() else size0.toLong()
            if (size > target.size - t) throw PatchException("Bản vá xdelta bị hỏng (ghi vượt cửa sổ).")
            val n = size.toInt()
            when (type) {
                ADD -> {
                    if (n > data.size - dataPos) throw corrupt()
                    System.arraycopy(data, dataPos, target, t, n); dataPos += n; t += n
                }
                RUN -> {
                    if (dataPos >= data.size) throw corrupt()
                    java.util.Arrays.fill(target, t, t + n, data[dataPos++]); t += n
                }
                COPY -> copy(decodeAddr(mode, segLen + t), n)
            }
        }

        private fun copy(a: Long, n: Int) {
            var from = a; var left = n
            if (from < segLen) {
                val k = minOf(left.toLong(), segLen - from).toInt()
                if (fromTarget) PatchIo.readExactly(out, segPos + from, target, t, k)
                else if (source.read(segPos + from, target, t, k) != k) throw PatchException("ROM không đúng bản mà bản vá xdelta này yêu cầu.")
                t += k; from += k; left -= k
            }
            var s = (from - segLen).toInt()
            repeat(left) { target[t++] = target[s++] } // chép từng byte: được phép chồng lên vùng vừa ghi
        }

        private fun decodeAddr(mode: Int, here: Long): Long {
            val a = when (mode) {
                0 -> addrVarint()
                1 -> here - addrVarint()
                in 2 until 2 + NEAR -> near[mode - 2] + addrVarint()
                in 2 + NEAR until 2 + NEAR + SAME -> {
                    if (addrPos >= addr.size) throw corrupt()
                    same[(mode - 2 - NEAR) * 256 + (addr[addrPos++].toInt() and 0xFF)]
                }
                else -> throw corrupt()
            }
            if (a < 0 || a >= here) throw corrupt()
            near[nextSlot] = a; nextSlot = (nextSlot + 1) % NEAR
            same[(a % (SAME * 256)).toInt()] = a
            return a
        }

        private fun instVarint(): Long = varint(inst, instPos).also { instPos = it.second }.first
        private fun addrVarint(): Long = varint(addr, addrPos).also { addrPos = it.second }.first

        private fun varint(b: ByteArray, start: Int): Pair<Long, Int> {
            var v = 0L; var i = start
            repeat(9) {
                if (i >= b.size) throw corrupt()
                val x = b[i++].toInt() and 0xFF
                v = (v shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) return v to i
            }
            throw corrupt()
        }

        private fun corrupt() = PatchException("Bản vá xdelta bị hỏng.")
    }
}
