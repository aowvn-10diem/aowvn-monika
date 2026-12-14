package vn.aow.monika.ghep

import vn.aow.monika.config.PatchEntry
import vn.aow.monika.ui.ghep.PatchInfo
import vn.aow.monika.ui.ghep.WantedRom
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/** Nguồn của lời mời ghép: kho gợi ý trong config, hoặc tệp `monika-pack.json` trong APK Pack. */
enum class OfferSource { CONFIG, PACK }

/** Một "có bản Việt hóa" để báo người chơi. [gameName] != null khi trùng ROM đã có trong Thư viện. */
data class PatchOffer(val entry: PatchEntry, val source: OfferSource, val gameKey: String? = null, val gameName: String? = null) {
    /** Khóa nhớ "đã báo": đổi phiên bản patch thì báo lại. */
    val noticeKey: String get() = "${entry.id}@${entry.version}"
}

/** ROM trong Thư viện với CRC32 đã tính (xem [RomHashing]). */
data class OwnedRom(val gameKey: String, val gameName: String, val system: String, val crc32: String, val size: Long)

fun PatchEntry.toInfo(): PatchInfo = PatchInfo(
    id = id, game = title, system = system, version = version,
    wanted = listOf(WantedRom(nameHint = title, crc32 = romCrc32.lowercase(), sha1 = romSha1.lowercase().ifEmpty { null }, size = romSize.takeIf { it > 0 })),
)

object PatchOffers {
    /** [G3] Game đã có trong Thư viện, trùng hash trong [entries], chưa báo ([notified] chứa noticeKey). */
    fun forLibrary(entries: List<PatchEntry>, owned: List<OwnedRom>, notified: Set<String>): List<PatchOffer> =
        owned.flatMap { rom ->
            entries.filter { e -> e.system.isBlank() || rom.system.isBlank() || e.system.equals(rom.system, true) }
                .filter { e -> hashMatches(e, rom) }
                .map { e -> PatchOffer(e, OfferSource.CONFIG, rom.gameKey, rom.gameName) }
        }.distinctBy { it.noticeKey + "|" + it.gameKey }
            .filter { it.noticeKey !in notified }

    /** [G4a] Lần mở đầu của APK Pack: mọi mục trong gói đều là lời mời, không cần có ROM trước; chỉ báo 1 lần mỗi phiên bản. */
    fun forPack(packed: List<PatchEntry>, notified: Set<String>): List<PatchOffer> =
        packed.map { PatchOffer(it, OfferSource.PACK) }.filter { it.noticeKey !in notified }

    /** Cần tính hash game không? Chỉ khi hệ máy có mục config và (không ràng buộc size hoặc size khớp) — tránh băm cả Thư viện. */
    fun worthHashing(entries: List<PatchEntry>, system: String, size: Long): Boolean =
        entries.any { (it.system.isBlank() || system.isBlank() || it.system.equals(system, true)) && (it.romSize <= 0L || it.romSize == size) }

    private fun hashMatches(e: PatchEntry, rom: OwnedRom): Boolean =
        norm(e.romCrc32) == norm(rom.crc32) && norm(e.romCrc32).isNotEmpty() && (e.romSize <= 0L || e.romSize == rom.size)

    private fun norm(h: String) = h.trim().lowercase().trimStart('0')
}

/** CRC32 theo luồng (bộ đệm 64 KB, không nạp cả ROM). Chỉ là cầu nối tạm cho Thư viện cho tới khi RomIndex (G1) gộp. */
object RomHashing {
    fun crc32(input: InputStream): String {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            crc.update(buf, 0, n)
        }
        return "%08x".format(crc.value)
    }

    fun crc32(file: File): String = file.inputStream().use { crc32(it) }
}

/** Hằng số Intent của luồng ghép (MainActivity ở từng flavor đọc khi nối giao diện). */
object GhepIntents {
    /** Id mục `patches` (config/Pack) để mở thẳng luồng ghép từ thông báo. */
    const val EXTRA_PATCH_ENTRY_ID = "patch_entry_id"
}
