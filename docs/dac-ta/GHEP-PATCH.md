# V-GHEP — Ghép bản Việt hóa theo hash (đặc tả G0)

- Người làm: Haiku 5.5 (phiên tăng cường), duyệt: PM
- Thiết kế gốc: #337 comment 7692723093 (kế hoạch G0–G5)
- Trạng thái: Nháp (chờ PM duyệt G0)

### 1. Mục tiêu
Người chơi mở một gói patch Việt hóa bằng Monika. Monika tự quét ROM trong máy, tìm đúng ROM theo hash, ghép patch rồi đưa game vào Thư viện. Nếu chưa có ROM đúng, Monika chỉ hiện tên và hash cần tìm, không đưa link tải ROM.

### 2. Ngoài phạm vi (G0)
- Không viết mã app. Chỉ tài liệu, hợp đồng Kotlin (chữ ký), tệp test mẫu.
- Không làm Monika Pack (G4) và trang web chạy trình duyệt (G5): PM chỉ định G5 sau G0 và tài liệu hash, dùng chung manifest với app. G0 chỉ chừa chỗ cho hai mục này.
- Không làm xdelta/PPF (G1b). Hợp đồng chỉ chừa chỗ `XDELTA`, `PPF`.
- Không có link tải ROM ở bất kỳ đâu trong gói, manifest hay chuỗi hiển thị.

### 3. Gói patch `.monikapatch`
Gói là một tệp zip, gồm đúng hai mục (thêm mục nào khác thì từ chối):

```
ten-game.monikapatch
├── manifest.json
└── patch.bps        (tên khai báo trong manifest.patchFile)
```

`manifest.json` (UTF-8, tối đa 64 KB):

```json
{
  "formatVersion": 1,
  "id": "aow-ten-game-vi",
  "game": "Tên game gốc",
  "system": "snes",
  "patchFormat": "BPS",
  "patchFile": "patch.bps",
  "patchSha256": "<64 ký tự hex, chữ thường>",
  "version": "1.0.0",
  "outputName": "Tên game (Việt hóa).sfc",
  "sources": [
    {
      "crc32": "a1b2c3d4",
      "sha1": "<40 hex>",
      "size": 1048576,
      "headerless": false,
      "disc": 1,
      "nameHint": "Tên game (USA).sfc"
    }
  ],
  "patchUrl": "https://..."
}
```

Quy tắc trường:
- `formatVersion`: bắt buộc, hiện là `1`. Bản đọc được số lớn hơn thì từ chối và báo "cần cập nhật Monika".
- `system`: id hệ máy trong `config/monika-config.json`. Không biết id thì từ chối.
- `patchFormat`: `IPS` | `BPS` | `UPS` | `XDELTA` | `PPF` | `APS` | `RUP`. `XDELTA` là xdelta/VCDIFF. Nhận diện theo chữ ký đầu tệp, đuôi chỉ để gợi ý. Định dạng nào chưa có bộ áp thì G1/G1b báo "chưa hỗ trợ", không đoán.
- `patchSha256`: bắt buộc. Băm tệp patch sau khi giải nén, sai thì không ghép.
- `sources`: danh sách ROM được chấp nhận, ít nhất 1 mục. Mỗi mục cần ít nhất `crc32` hoặc `sha1`. `size` nên có.
- `headerless`: `true` nếu hash tính trên ROM đã bỏ header (xem mục 4).
- `disc`: số thứ tự đĩa, mặc định `1`. Game nhiều đĩa có nhiều mục, mỗi đĩa một mục. Chi tiết ghép nhiều đĩa để G1b quyết; G0 chỉ chốt cấu trúc.
- `nameHint`: chỉ để hiển thị gợi ý tên tệp. Không dùng để khớp.
- `patchUrl`: không bắt buộc. Chỉ dùng khi là `https://` và host nằm trong `downloadHosts` của config. Bản Play bỏ qua hoàn toàn trường này.

### 4. Luật khớp hash (`PatchMatcher`)
Hash luôn viết chữ thường, CRC32 đúng 8 ký tự hex, SHA-1 đúng 40 ký tự hex.

1. Quét ROM: chỉ đọc theo luồng (streaming), không nạp cả ISO vào RAM.
2. Với mỗi tệp ứng viên, tính `size` và `crc32`/`sha1` trên toàn tệp (`headerless=false`).
3. Nếu tệp có header cần bỏ, tính thêm hash trên phần đã bỏ (`headerless=true`):
   - SNES (`.smc`/`.sfc`): `size % 1024 == 512` thì bỏ 512 byte đầu.
   - NES iNES: 4 byte đầu là `NES\x1A`, bỏ 16 byte đầu.
   - Hệ khác: không bỏ header.
4. Một `source` khớp khi hash đúng theo đúng biến thể nó khai báo (`headerless`) và `size` khớp (nếu có).
5. Kết quả: `Found` (đúng 1 tệp), `Ambiguous` (nhiều tệp cùng hash, báo người dùng chọn), `NotFound` (kèm danh sách `sources` để hiện tên và hash).
6. Game nhiều đĩa: chỉ báo "sẵn sàng" khi có đủ mọi đĩa.
7. Cache kết quả theo `uri + size + mtime`. Đổi một trong ba thì băm lại.

### 5. Đường mở gói patch
- Intent `ACTION_VIEW` cho đuôi `.monikapatch`, và cho `.ips`, `.bps`, `.ups` (đường cũ của `PatchFlow`).
- Nút trong trang game (Thư viện) khi game có bản Việt hóa trong config.
- Sau khi mở: đọc manifest, kiểm định dạng, rồi tìm ROM. Chưa thấy thì hiện màn "Cần ROM" (tên + hash, không link).

### 6. Hợp đồng Kotlin (chữ ký để code song song)
Đặt trong `vn.aow.monika.patch`. Chỉ là chữ ký, phần thân do G1 viết.

```kotlin
enum class PatchFormat { IPS, BPS, UPS, XDELTA, PPF, APS, RUP }

data class RomSource(
    val crc32: String?,        // 8 hex chữ thường, có thể null
    val sha1: String?,         // 40 hex chữ thường, có thể null
    val size: Long?,
    val headerless: Boolean,   // mặc định false
    val disc: Int,             // mặc định 1
    val nameHint: String,      // chỉ để hiển thị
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
    val patchUrl: String?,     // null khi không có hoặc bản Play
)

class PatchPackException(message: String) : java.io.IOException(message)

object PatchPack {
    /** Đọc manifest từ zip. Ném PatchPackException khi sai cấu trúc, quá giới hạn, hoặc thiếu trường bắt buộc. */
    fun readManifest(zip: java.io.File): PatchManifest

    /** Giải nén đúng tệp patchFile vào dest. Kiểm zip slip, kiểm patchSha256. */
    fun extractPatch(zip: java.io.File, manifest: PatchManifest, dest: java.io.File): java.io.File
}

data class RomInfo(
    val uri: String,           // content:// hoặc đường dẫn
    val name: String,
    val size: Long,
    val crc32: String,         // toàn tệp
    val sha1: String,          // toàn tệp
    val headerlessCrc32: String?,   // null nếu không có header cần bỏ
    val headerlessSha1: String?,
)

object RomIndex {
    /** Quét các thư mục người dùng đã chọn (SAF). onProgress: 0..100. */
    suspend fun scan(
        context: android.content.Context,
        roots: List<android.net.Uri>,
        onProgress: (Int) -> Unit = {},
    ): List<RomInfo>

    /** Băm một luồng (dùng trong test). */
    fun hash(input: java.io.InputStream, size: Long): RomInfo
}

sealed interface MatchResult {
    data class Found(val rom: RomInfo, val source: RomSource) : MatchResult
    data class Ambiguous(val candidates: List<RomInfo>) : MatchResult
    data class NotFound(val wanted: List<RomSource>) : MatchResult
}

object PatchMatcher {
    /** Khớp manifest với ROM đã quét. Với game nhiều đĩa, trả NotFound nếu thiếu đĩa. */
    fun match(manifest: PatchManifest, roms: List<RomInfo>): MatchResult
}
```

Ghi chú hợp đồng: `RomSource` và `PatchManifest` là `data class` thuần, không phụ thuộc Android, để test JVM được. Chỉ `RomIndex` mới dùng `Context`.

### 7. Mô hình đe dọa
Ghi nhớ [A66]: mọi thứ trong APK đều công khai. Gói patch có thể do người lạ làm ra.

| Mối đe dọa | Biện pháp bắt buộc |
|---|---|
| Zip slip (tên mục `../`, đường dẫn tuyệt đối, symlink) | Từ chối mọi mục không phải đúng `manifest.json` và `patchFile`. Chuẩn hóa đường dẫn rồi kiểm nằm trong thư mục đích. |
| Zip bomb | Giới hạn tổng dung lượng giải nén (đề xuất 256 MB cho tệp patch, 64 KB cho manifest). Vượt thì dừng. |
| Manifest độc (chuỗi quá dài, mảng quá lớn, JSON lồng sâu) | Giới hạn 64 KB, tối đa 16 mục `sources`, chuỗi tối đa 256 ký tự, từ chối trường lạ không biết. |
| `patchUrl` trỏ ra ngoài | Chỉ `https://`, host phải nằm trong `downloadHosts` của config. Bản Play bỏ qua. |
| Patch sai hoặc bị đổi | Kiểm `patchSha256` trước khi áp. Áp patch xong vẫn kiểm hash ROM đầu ra nếu manifest có khai báo (mục mở rộng). |
| Đọc tệp ngoài quyền | Mặc định chỉ quét Thư viện và thư mục/tệp người dùng chọn qua SAF. Bản GitHub được cấp quyền thì quét cả bộ nhớ trong và thẻ nhớ (chỉ đọc; ngoài thư mục quen chỉ băm tệp đúng đuôi và cỡ), có giải thích trước khi xin; bản Play không có quyền này. Không đi theo đường dẫn tương đối lạ. |
| Lộ dữ liệu người chơi | ROM không rời máy. Không gửi hash ROM ra ngoài. Không thêm lượt gọi Worker. |
| Lộ link ROM | Không có link ROM trong gói, manifest, config hay chuỗi. Màn "Cần ROM" chỉ hiện tên gợi ý và hash. |

### 8. Hướng dẫn người chơi tìm ROM theo hash
Tài liệu: `docs/HUONG-DAN-TIM-ROM-THEO-HASH.md`. Nội dung chỉ gồm:
- Đọc tên và hash trong màn "Cần ROM".
- Cách xem hash ROM trên máy (Monika có nút "Xem hash" của tệp, khi G2 xong).
- Vì sao cần đúng hash: sai bản ROM thì bản Việt hóa không ghép được.
- Không có link tải ROM trong tài liệu. Người chơi tự tìm ROM hợp pháp.

### 9. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| G0 | Đặc tả này + hướng dẫn tìm ROM + tệp test mẫu | — | (PR nháp, nhánh haiku/ghep-patch-g0) |
| G1 | Lõi: `PatchPack`, `RomIndex`, `PatchMatcher` (OpenCode) | G0 duyệt | — |
| G2 | Giao diện luồng 1 (Sonnet) | G0 duyệt | — |
| G3 | Config `patches` + thông báo (Sonnet) | G1 | — |
| G4 | Monika Pack: đọc `assets/monika-pack.json` trong APK (chỉ chừa chỗ, chưa làm) | G3 | — |
| G5 | Trang web chạy trình duyệt: ghép patch/tạo gói, dùng chung manifest với app (chưa làm, PM chỉ định sau G0) | G0 + tài liệu hash | — |

### 10. Config
Trường mới: `downloadHosts` (danh sách host được phép cho `patchUrl`), `patches` (hash ROM → gói patch, G3). Giá trị mặc định rỗng. Sửa config thì tăng `configVersion`. G0 chưa sửa config.

### 11. Rủi ro
- Save và phím của người chơi: không đụng ở G0. G2 trở đi phải không ghi đè tệp ROM gốc, chỉ ghi tệp đầu ra mới.
- Sao lưu: tệp ROM gốc giữ nguyên, tệp đầu ra đặt cạnh tệp gốc, không xóa gì.
- Lượt gọi Worker: không thêm.
- Chưa kiểm: giới hạn 256 MB có đủ cho ISO PS1 đã vá hay không. [CHƯA KIỂM]. Cần OpenCode/PM xác nhận khi làm G1b.
- Chưa kiểm: số đĩa tối đa cho game nhiều CD. [CHƯA KIỂM].

### 12. Chữ ký gói `.monikapatch` (nhãn "do AowVN ký")
- Mục đích: người chơi phân biệt gói AowVN phát hành với gói giả hoặc bị sửa. **Không** chống chép: ROM đã ghép nằm trần trên máy người chơi, mã app công khai (GPLv3).
- Chữ ký Ed25519 trên `"monika-pack-sig-v1\n" + bytes của manifest.json`, ghi ở chú thích zip: `monika-sig:v1:<128 hex>`. Bản app cũ bỏ qua chú thích nên vẫn mở được.
- Khóa [A111]: cặp khóa riêng cho gói, tách khỏi khóa config. Khóa công khai là hằng `PackSignature.PACK_ED25519_PUBKEY_HEX`; khóa bí mật là secret `PACK_ED25519_PRIVKEY` trong Environment `ky-goi`, do chủ repo tự tạo. Hằng còn rỗng thì app không gắn nhãn.
- App: đúng chữ ký → "Gói do AowVN ký". Không có → vẫn ghép được, kèm cảnh báo. Có nhưng sai → từ chối.
- Ký: Actions "Ký gói Việt hóa" (`sign-pack.yml`), chạy trên `main`, chờ chủ repo duyệt ở Environment `ky-goi`.
- Gói Pack (APK) và mục `patches` trong config không cần chữ ký này: APK đã ký, config đã ký.

