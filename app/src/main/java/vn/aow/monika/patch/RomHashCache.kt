package vn.aow.monika.patch

import java.io.File

/**
 * Cache kết quả băm theo `uri + size + mtime` (đặc tả mục 4.7): đổi một trong ba thì băm lại.
 * Lưu dạng TSV trong thư mục cache của app; hỏng/không đọc được thì coi như rỗng. Không bao giờ gửi ra ngoài.
 */
internal class RomHashCache(private val file: File, private val maxEntries: Int = 4000) {
    private data class Key(val uri: String, val size: Long, val mtime: Long)

    private val map = LinkedHashMap<Key, RomInfo>(64, 0.75f, true)
    private var loaded = false
    private var dirty = false

    @Synchronized fun get(uri: String, size: Long, mtime: Long): RomInfo? {
        load()
        return map[Key(uri, size, mtime)]
    }

    @Synchronized fun put(info: RomInfo, mtime: Long) {
        load()
        if (listOf(info.uri, info.name).any { s -> s.any { it == '\t' || it == '\n' || it == '\r' } }) return
        map[Key(info.uri, info.size, mtime)] = info
        while (map.size > maxEntries) map.remove(map.keys.first())
        dirty = true
    }

    /** Ghi ra đĩa (tệp tạm rồi đổi tên). Lỗi ghi chỉ làm mất cache, không ảnh hưởng kết quả quét. */
    @Synchronized fun save() {
        if (!dirty) return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.bufferedWriter().use { w ->
                w.write(HEADER); w.newLine()
                for ((k, v) in map) {
                    w.write(listOf(k.uri, k.size, k.mtime, v.name, v.crc32, v.sha1, v.headerlessCrc32 ?: "", v.headerlessSha1 ?: "").joinToString("\t"))
                    w.newLine()
                }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            dirty = false
        }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.isFile) return
            file.bufferedReader().useLines { lines ->
                val it = lines.iterator()
                if (!it.hasNext() || it.next() != HEADER) return
                while (it.hasNext()) {
                    val p = it.next().split('\t')
                    if (p.size != 8) continue
                    val size = p[1].toLongOrNull() ?: continue
                    val mtime = p[2].toLongOrNull() ?: continue
                    if (!isHex(p[4], 8) || !isHex(p[5], 40)) continue
                    map[Key(p[0], size, mtime)] = RomInfo(p[0], p[3], size, p[4], p[5], p[6].ifEmpty { null }, p[7].ifEmpty { null })
                }
            }
        }
    }

    private fun isHex(s: String, len: Int) = s.length == len && s.all { it in '0'..'9' || it in 'a'..'f' }

    private companion object { const val HEADER = "monika-rom-hash-v1" }
}
