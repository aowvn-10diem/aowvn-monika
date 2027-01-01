package vn.aow.monika.ghep

import android.content.Context
import vn.aow.monika.config.MonikaConfig
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.library.Game
import vn.aow.monika.notify.Notifier
import java.io.File

/**
 * G3b + G4a: lúc mở app, báo "có bản Việt hóa" cho (1) mục trong `monika-pack.json` của APK Pack, (2) game đã có trong Thư viện
 * trùng hash với mục `patches` của config. Chạy nền, KHÔNG gọi mạng (config đã có sẵn trong máy), mỗi mục báo 1 lần mỗi phiên bản.
 */
object GhepOfferCheck {
    private const val PREFS = "ghep_offers"
    private const val KEY_NOTIFIED = "notified"
    /** Tối đa số thông báo mỗi lượt, để không dồn một loạt khi config thêm nhiều mục. */
    const val MAX_NOTIFY = 3
    /** Tổng byte tối đa băm mỗi lượt (CRC32 theo luồng ~ vài trăm MB/s), phần còn lại để lượt sau. */
    const val MAX_HASH_BYTES = 1L shl 30

    fun run(context: Context, games: List<Game>, config: MonikaConfig) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val notified = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty().toSet()
        val cache = PrefsHashCache(prefs)
        val offers = compute(PackFile.read(context), config.patches, games.mapNotNull(::ownedCandidate), notified, cache::crc32)
        if (offers.isEmpty()) return
        val shown = offers.take(MAX_NOTIFY)
        shown.forEach { o ->
            val text = if (o.gameName != null) "${o.gameName}: đã có bản Việt hóa, bấm để ghép."
            else "${o.entry.title}: đã có patch Việt hóa, bấm để quét ROM và ghép."
            Notifier.patchAvailable(context, o.entry.id, "Có bản Việt hóa", text)
        }
        // Chỉ đánh dấu những mục đã báo; phần cắt bởi MAX_NOTIFY sẽ được báo ở lượt sau.
        prefs.edit().putStringSet(KEY_NOTIFIED, notified + shown.map { it.noticeKey }).apply()
    }

    /** Game có tệp ROM đọc được để băm; bỏ game chưa giải nén/bị dọn/khóa. */
    private fun ownedCandidate(g: Game): Candidate? {
        if (g.needsExtract || g.evicted || g.locked) return null
        val f = g.entry?.takeIf { it.isFile } ?: return null
        return Candidate(g.key, g.meta?.title?.takeIf { it.isNotBlank() } ?: g.name, g.system?.id.orEmpty(), f)
    }

    class Candidate(val key: String, val name: String, val system: String, val file: File)

    /**
     * Thuần (test được): gói Pack trước, rồi game trong Thư viện. [crc32] băm 1 tệp (có cache); ném lỗi đọc thì bỏ game đó.
     */
    internal fun compute(
        packed: List<PatchEntry>,
        entries: List<PatchEntry>,
        candidates: List<Candidate>,
        notified: Set<String>,
        crc32: (File) -> String,
    ): List<PatchOffer> {
        val pack = PatchOffers.forPack(packed, notified)
        if (entries.isEmpty()) return pack
        var budget = MAX_HASH_BYTES
        val owned = ArrayList<OwnedRom>()
        for (c in candidates) {
            val size = c.file.length()
            if (!PatchOffers.worthHashing(entries, c.system, size) || size > budget) continue
            val crc = runCatching { crc32(c.file) }.getOrNull() ?: continue
            budget -= size
            owned += OwnedRom(c.key, c.name, c.system, crc, size)
        }
        return pack + PatchOffers.forLibrary(entries, owned, notified)
    }

    /** Nhớ CRC theo đường dẫn + kích thước + mtime: đổi 1 trong 3 thì băm lại. */
    private class PrefsHashCache(private val prefs: android.content.SharedPreferences) {
        fun crc32(f: File): String {
            val key = "crc:${f.path}|${f.length()}|${f.lastModified()}"
            prefs.getString(key, null)?.let { return it }
            val crc = RomHashing.crc32(f)
            prefs.edit().putString(key, crc).apply()
            return crc
        }
    }
}
