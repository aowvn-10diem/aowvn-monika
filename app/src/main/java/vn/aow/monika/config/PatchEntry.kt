package vn.aow.monika.config

import kotlinx.serialization.Serializable

/**
 * G3: 1 bản Việt hóa cho 1 ROM gốc. Chỉ khai báo hash để nhận diện — KHÔNG ghi tên tệp/link tải ROM
 * (luật bảo vệ repo, A65: bản Play không dẫn link ngoài). [patchUrl] rỗng = người chơi tự có tệp vá (mở `.monikapatch`/`.ips`/`.bps`/`.ups`).
 */
@Serializable
data class PatchEntry(
    val id: String,
    /** Tên game hiện cho người chơi, vd "Pokémon Fire Red". */
    val title: String,
    /** Id hệ máy trong `systems` (gba, nes, snes…). */
    val system: String = "",
    /** CRC32 ROM gốc tính trên cả tệp (gồm header nếu có), hex không phân biệt hoa/thường. */
    val romCrc32: String,
    val romSha1: String = "",
    /** Kích thước cả tệp ROM gốc (byte, không bỏ header); 0 = không kiểm. */
    val romSize: Long = 0,
    val patchUrl: String = "",
    val patchSha256: String = "",
    /** Phiên bản Việt hóa, vd "1.2". */
    val version: String = "",
    /** Lời nhắn ngắn cho người chơi (không chứa link ROM). */
    val note: String = "",
    /** Nước phát hành của ROM gốc cần dùng, vd "USA", "Europe", "Japan", "UK"; rỗng = không ghi. */
    val romRegion: String = "",
    /** Gói dạng 2 (V214): SHA-1 và cỡ của ROM kết quả, mọi bản vá đều phải ra đúng tệp này. */
    val outputSha1: String = "",
    val outputSize: Long = 0,
    /** Gói dạng 2: các bản ROM gốc khác cũng ghép được, mỗi bản một tệp vá. */
    val otherRoms: List<PackRom> = emptyList(),
)

/** Một bản ROM gốc khác của cùng mục Monika Pack; tệp vá nằm sẵn trong gói theo [patchSha256]. */
@Serializable
data class PackRom(
    val romCrc32: String,
    val romSha1: String = "",
    val romSize: Long = 0,
    val romRegion: String = "",
    val patchSha256: String,
    val patchUrl: String = "",
)
