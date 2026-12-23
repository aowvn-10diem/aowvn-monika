package vn.aow.monika.ui.ghep

import android.net.Uri

/**
 * G2 "Ghép bản Việt hóa": mô hình hiển thị tách khỏi lõi quét/ghép (G1, thư mục patch).
 * Giao diện chỉ biết các kiểu dưới đây, nên test được bằng [GhepEngine] giả; lõi thật gắn vào qua bộ nối khi G1 gộp.
 *
 * Luật cứng: KHÔNG có link tải ROM ở bất kỳ chuỗi nào; màn "Cần ROM" chỉ hiện tên gợi ý + hash (A65/A66).
 */

/** Một ROM gốc mà gói patch chấp nhận (đã được lõi chuẩn hóa hash về chữ thường). */
data class WantedRom(
    val nameHint: String,
    val crc32: String? = null,
    val sha1: String? = null,
    val size: Long? = null,
    /** Số thứ tự đĩa (game nhiều đĩa); 1 = mặc định. */
    val disc: Int = 1,
    /** Nước phát hành cần dùng, đã viết cho người đọc (vd "Mỹ (USA)"); rỗng = gói không ghi. */
    val region: String = "",
)

/** Thông tin gói patch đã đọc xong, đủ để hiển thị. */
data class PatchInfo(
    val id: String,
    val game: String,
    val system: String,
    val version: String = "",
    val outputName: String = "",
    val wanted: List<WantedRom> = emptyList(),
    /** Gói mở từ tệp: AowVN ký hay không. null = không áp dụng (bản vá khai trong app/gói Pack). */
    val signed: Boolean? = null,
)

/** ROM tìm thấy trong máy (khớp hash). */
data class FoundRom(val uri: String, val name: String, val size: Long = 0)

/** Lỗi người chơi đọc được (gói hỏng, cần cập nhật Monika, patch sai hash…). */
class GhepException(message: String) : Exception(message)

/** Cổng sang lõi G1/G1b. Mọi hàm chạy trên luồng nền, ném [GhepException] với lời tiếng Việt. */
interface GhepEngine {
    /** Đọc + kiểm gói patch (`.monikapatch`) hoặc patch trần (`.ips`/`.bps`/`.ups`). */
    suspend fun open(source: Uri): PatchInfo

    /**
     * G4a: bản vá khai trong `monika-pack.json`/config (chỉ có hash + URL). Lõi tải patch từ [entry].patchUrl khi cần
     * (URL đã qua [vn.aow.monika.config.PatchEntry.safePatchUrl]; bản Play không tải) rồi đọc như gói thường.
     */
    suspend fun openEntry(entry: vn.aow.monika.config.PatchEntry): PatchInfo = throw GhepException("Chưa hỗ trợ mở bản vá này.")

    /**
     * Quét ROM theo hash: Thư viện của Monika + [extraRoots] người chơi đã chọn (SAF).
     * Trả về mọi ROM khớp (0, 1 hoặc nhiều). [onProgress] 0..100.
     */
    suspend fun findRoms(info: PatchInfo, extraRoots: List<Uri>, onProgress: (Int) -> Unit): List<FoundRom>

    /** Vì sao lượt quét vừa rồi có thể bỏ sót (tệp nén chưa mở được…), hoặc null. */
    fun scanNote(): String? = null

    /** Ghép, ghi tệp mới cạnh ROM gốc (không đụng ROM gốc), thêm vào Thư viện. Trả lời nhắn cho người chơi. */
    suspend fun apply(info: PatchInfo, rom: FoundRom): String
}

/** Các màn của luồng. */
sealed interface GhepState {
    data object Idle : GhepState
    data class Reading(val fileName: String = "") : GhepState
    /** Gói hỏng/không hỗ trợ. [retry]: mở từ lời mời (gói Pack) thì cho thử lại, vì thường chỉ do mất mạng. */
    data class Invalid(val message: String, val retry: Boolean = false) : GhepState
    data class Scanning(val info: PatchInfo, val percent: Int = 0) : GhepState
    /** Không thấy ROM đúng hash: hiện tên + hash, nút chọn tệp/thư mục. [note]: vì sao tệp vừa chọn không dùng được. */
    data class NeedRom(val info: PatchInfo, val note: String? = null) : GhepState
    /** Nhiều ROM trùng hash: người chơi chọn 1. */
    data class Choose(val info: PatchInfo, val candidates: List<FoundRom>) : GhepState
    /** Đã có đúng 1 ROM, chờ người chơi bấm Ghép (tránh tự ghi tệp khi chưa xác nhận). */
    data class Ready(val info: PatchInfo, val rom: FoundRom) : GhepState
    data class Patching(val info: PatchInfo) : GhepState
    data class Done(val info: PatchInfo, val message: String) : GhepState
    data class Failed(val info: PatchInfo, val message: String) : GhepState
}
