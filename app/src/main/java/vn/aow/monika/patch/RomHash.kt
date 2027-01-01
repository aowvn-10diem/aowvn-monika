package vn.aow.monika.patch

import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * Băm ROM theo luồng (bộ đệm 64 KB, không nạp cả ISO vào RAM): size + CRC32 + SHA-1 toàn tệp, và cùng lượt đó
 * băm bản đã bỏ header (đặc tả mục 4): NES iNES (4 byte đầu `NES\x1A`) bỏ 16 byte; SNES (`.smc`/`.sfc`/`.swc`/`.fig`)
 * có `size % 1024 == 512` thì bỏ 512 byte. Hệ khác không bỏ header.
 */
internal object RomHash {
    const val BUFFER = 64 * 1024
    const val NES_HEADER = 16
    const val SNES_HEADER = 512
    private val SNES_EXT = setOf("smc", "sfc", "swc", "fig")
    private val NES_MAGIC = byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'S'.code.toByte(), 0x1A)

    /**
     * [size] chỉ để tham khảo (-1 nếu chưa biết); kích thước trả về là số byte đọc thật.
     * [onBytes] gọi sau mỗi khối với số byte vừa đọc (tiến độ, và để ném CancellationException khi bị hủy).
     */
    fun hash(input: InputStream, size: Long, name: String = "", uri: String = "", onBytes: (Int) -> Unit = {}): RomInfo {
        val crc = CRC32(); val sha = MessageDigest.getInstance("SHA-1")
        val hCrc = CRC32(); val hSha = MessageDigest.getInstance("SHA-1")
        val buf = ByteArray(BUFFER)
        // Đọc đủ 4 byte đầu trước khi quyết định header (luồng có thể trả từng mẩu nhỏ).
        var n = 0
        while (n < NES_MAGIC.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        val skip = when {
            n >= NES_MAGIC.size && NES_MAGIC.indices.all { buf[it] == NES_MAGIC[it] } -> NES_HEADER
            name.substringAfterLast('.', "").lowercase() in SNES_EXT -> SNES_HEADER // còn phải kiểm size % 1024 ở cuối
            else -> 0
        }
        var pos = 0L
        while (n >= 0) {
            if (n > 0) {
                crc.update(buf, 0, n); sha.update(buf, 0, n)
                if (skip > 0 && pos + n > skip) {
                    val from = if (pos >= skip) 0 else (skip - pos).toInt()
                    hCrc.update(buf, from, n - from); hSha.update(buf, from, n - from)
                }
                pos += n
                onBytes(n)
            }
            n = input.read(buf)
        }
        val hasHeader = when (skip) {
            NES_HEADER -> pos >= NES_HEADER
            SNES_HEADER -> pos > SNES_HEADER && pos % 1024 == SNES_HEADER.toLong()
            else -> false
        }
        return RomInfo(
            uri = uri,
            name = name,
            size = pos,
            crc32 = crcHex(crc.value),
            sha1 = hex(sha.digest()),
            headerlessCrc32 = if (hasHeader) crcHex(hCrc.value) else null,
            headerlessSha1 = if (hasHeader) hex(hSha.digest()) else null,
        )
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun crcHex(v: Long): String = "%08x".format(v and 0xFFFFFFFFL)
}
