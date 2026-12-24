package vn.aow.monika.patch

import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * ROM bị cắt đuôi (thiếu phần đệm) hoặc đệm thừa 0xFF: đưa về đúng cỡ gói khai rồi kiểm mã như cũ. Chỉ đọc.
 * Chỉ áp cho mục khai cả SHA-1 lẫn `size` và không bỏ header: CRC32 không đủ để tin một tệp đã dựng lại.
 * Lúc ghép dùng [SeekableSource.resize] để áp bản vá lên đúng nội dung đã kiểm.
 */
object RomResize {
    private const val PAD = 0xFF.toByte()
    private const val TAIL = 64 * 1024

    /** @param rom ROM đã đưa về cỡ khớp một mục của gói (`size` là cỡ đó); null = không khớp. @param crc32 của tệp như đang có. */
    class Result(val rom: RomInfo?, val crc32: String)

    /** Các cỡ gói khai mà một tệp [size] byte có thể đưa về. */
    fun targets(manifest: PatchManifest, size: Long): List<Long> =
        if (size <= 0) emptyList()
        else manifest.sources.filter { !it.headerless && it.sha1 != null }.mapNotNull { it.size }.filter { it != size }.distinct()

    /** [targets] sau khi xem thử đuôi tệp: cỡ nhỏ hơn tệp mà đoạn cuối không toàn 0xFF thì khỏi đọc cả tệp. */
    fun targets(manifest: PatchManifest, source: SeekableSource): List<Long> {
        val all = targets(manifest, source.size)
        if (all.none { it < source.size }) return all
        val buf = ByteArray(TAIL)
        return all.filter { want ->
            if (want > source.size) return@filter true
            val len = minOf(TAIL.toLong(), source.size - want).toInt()
            val n = source.read(source.size - len, buf, 0, len)
            n == len && (0 until n).all { buf[it] == PAD }
        }
    }

    /** Đọc [input] đúng một lượt, tính mã cho mọi cỡ trong [targets] cùng lúc. */
    fun read(
        manifest: PatchManifest, input: InputStream, targets: List<Long>,
        name: String = "", uri: String = "", onBytes: (Int) -> Unit = {},
    ): Result {
        class Sum(val want: Long) {
            val crc = CRC32()
            val sha: MessageDigest = MessageDigest.getInstance("SHA-1")
            fun update(b: ByteArray, len: Int) { crc.update(b, 0, len); sha.update(b, 0, len) }
        }
        val sums = targets.map { Sum(it) }
        val whole = CRC32()
        val buf = ByteArray(RomHash.BUFFER)
        var pos = 0L
        var lastData = -1L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            whole.update(buf, 0, n)
            for (s in sums) {
                val k = minOf(n.toLong(), s.want - pos).toInt()
                if (k > 0) s.update(buf, k)
            }
            for (i in n - 1 downTo 0) if (buf[i] != PAD) { lastData = pos + i; break }
            pos += n
            onBytes(n)
        }
        val pad = ByteArray(RomHash.BUFFER) { PAD }
        val rom = sums.firstNotNullOfOrNull { s ->
            // Phần bị cắt bỏ có dữ liệu thật thì đây không phải tệp đệm thừa.
            if (lastData >= s.want) return@firstNotNullOfOrNull null
            var left = s.want - pos
            while (left > 0) {
                val k = minOf(left, pad.size.toLong()).toInt()
                s.update(pad, k)
                onBytes(0)
                left -= k
            }
            val info = RomInfo(
                uri = uri, name = name, size = s.want, crc32 = RomHash.crcHex(s.crc.value),
                sha1 = s.sha.digest().joinToString("") { "%02x".format(it) },
                headerlessCrc32 = null, headerlessSha1 = null,
            )
            info.takeIf { i -> manifest.sources.any { it.sha1 != null && PatchMatcher.matches(it, i) } }
        }
        return Result(rom, RomHash.crcHex(whole.value))
    }
}
