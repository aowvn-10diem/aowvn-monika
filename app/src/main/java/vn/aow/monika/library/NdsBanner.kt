package vn.aow.monika.library

import vn.aow.monika.patch.SeekableSource

/** Banner nằm trong ROM NDS: icon 4bpp 32×32 (4×4 ô 8×8) + bảng 16 màu BGR555; tên tiếng Anh UTF-16 "Tên\nPhụ đề\nHãng". */
internal object NdsBanner {
    const val SIDE = 32
    private const val HEADER = 0x6C
    private const val BANNER = 0x440

    /** [icon]: ARGB [SIDE]×[SIDE], null khi banner trống. */
    class Banner(val title: String?, val icon: IntArray?)

    /** Null khi tệp không có banner (quá ngắn, không phải ROM NDS). Chỉ đọc vài trăm byte. */
    fun read(src: SeekableSource): Banner? {
        val header = ByteArray(HEADER)
        if (src.read(0, header, 0, HEADER) < HEADER) return null
        val off = le32(header, 0x68).toLong()
        if (off <= 0 || off + BANNER > src.size) return null
        val banner = ByteArray(BANNER)
        if (src.read(off, banner, 0, BANNER) < BANNER) return null
        val lines = String(banner, 0x340, 0x100, Charsets.UTF_16LE).trim('\u0000', ' ').lines().map { it.trim() }.filter { it.isNotEmpty() }
        val title = (if (lines.size >= 2) lines.dropLast(1) else lines).joinToString(" ").takeIf { it.isNotBlank() }
        val palette = IntArray(16) { i ->
            val c = (banner[0x220 + i * 2].toInt() and 0xff) or ((banner[0x221 + i * 2].toInt() and 0xff) shl 8)
            if (i == 0) 0 else (0xff shl 24) or (((c and 0x1f) * 255 / 31) shl 16) or ((((c shr 5) and 0x1f) * 255 / 31) shl 8) or (((c shr 10) and 0x1f) * 255 / 31)
        }
        val px = IntArray(SIDE * SIDE)
        for (t in 0 until 16) for (i in 0 until 64) {
            val b = banner[0x20 + t * 32 + i / 2].toInt() and 0xff
            val idx = if (i % 2 == 0) b and 0x0f else b shr 4
            px[((t / 4) * 8 + i / 8) * SIDE + (t % 4) * 8 + i % 8] = palette[idx]
        }
        return Banner(title, px.takeIf { p -> p.any { it != 0 } })
    }

    private fun le32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
}
