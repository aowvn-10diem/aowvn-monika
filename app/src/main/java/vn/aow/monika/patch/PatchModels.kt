package vn.aow.monika.patch

/**
 * Hợp đồng G1 "Ghép bản Việt hóa" (docs/dac-ta/GHEP-PATCH.md mục 6). Kiểu thuần Kotlin, không phụ thuộc Android,
 * để test JVM được. Hash luôn chữ thường: CRC32 đúng 8 hex, SHA-1 đúng 40 hex.
 */
enum class PatchFormat { IPS, BPS, UPS, XDELTA, PPF, APS, RUP }

/** Một ROM gốc mà gói patch chấp nhận. Khi [headerless] = true thì hash và [size] tính trên ROM đã bỏ header. */
data class RomSource(
    val crc32: String?,
    val sha1: String?,
    val size: Long?,
    val headerless: Boolean = false,
    val disc: Int = 1,
    /** Chỉ để hiển thị gợi ý tên tệp, không dùng để khớp. */
    val nameHint: String = "",
    /** Nước phát hành của ROM (vd "USA"), chỉ để hiển thị; lấy từ mục `patches.romRegion`. */
    val region: String = "",
    /** Gói `.monikapatch` dạng 2: chỗ của tệp vá cho bản này trong `patches.bin`. */
    val offset: Long = 0,
    val length: Long = 0,
    /** Monika Pack dạng 2: tệp vá riêng của bản này. */
    val patchSha256: String? = null,
)

data class PatchManifest(
    val formatVersion: Int,
    val id: String,
    val game: String,
    val system: String,
    val patchFormat: PatchFormat,
    val patchFile: String,
    val patchSha256: String,
    val version: String,
    val outputName: String,
    val sources: List<RomSource>,
    /** null khi không có, không hợp lệ, host ngoài danh sách cho phép, hoặc bản Play. */
    val patchUrl: String? = null,
    /** true khi gói mang chữ ký AowVN đúng, false khi không ký; null khi app chưa có khóa để kiểm ([PackSignature]). */
    val signed: Boolean? = null,
    /** Gói dạng 2 ghim ROM kết quả; gói dạng 1 không có. */
    val outputSha1: String? = null,
    val outputSize: Long? = null,
)

/** Kết quả băm 1 tệp ROM. headerless* != null khi tệp có header cần bỏ (SNES 512 byte, NES iNES 16 byte). */
data class RomInfo(
    val uri: String,
    val name: String,
    val size: Long,
    val crc32: String,
    val sha1: String,
    val headerlessCrc32: String?,
    val headerlessSha1: String?,
)

sealed interface MatchResult {
    data class Found(val rom: RomInfo, val source: RomSource) : MatchResult
    data class Ambiguous(val candidates: List<RomInfo>) : MatchResult
    data class NotFound(val wanted: List<RomSource>) : MatchResult
}
