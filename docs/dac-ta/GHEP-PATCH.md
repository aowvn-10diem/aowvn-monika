# G0 — Gói patch Việt hóa `.monikapatch` (ghép bản Việt hóa)

- Người làm: Thi công OpenCode
- Thiết kế gốc: [A59] kho gợi ý theo game (config `patches`), [A65] bản Play, [A66] mọi thứ trong APK là công khai
- Trạng thái: Nháp (chờ PM duyệt)

## 1. Mục tiêu

Người chơi mở một tệp patch Việt hóa của AowVN bằng Monika; app tự tìm đúng ROM gốc trong máy (khớp hash), ghép patch, thêm bản đã ghép vào Thư viện. Không có ROM đúng thì app nói rõ cần bản ROM nào (tên + hash) và **không** đưa link tải ROM.

## 2. Ngoài phạm vi

- Không tải ROM, không link tải ROM, không commit ROM/game vào repo (chỉ hash).
- Không thêm lượt gọi Worker mới (chỉ đọc config đã ký).
- Không tự chạy game sau khi ghép (người chơi bấm mở như bình thường).
- Gói Monika Pack (G4) và bản PC rút gọn (G5) chờ sếp trả lời ở noibo#20.

## 3. Hiện trạng trong mã (đọc trước khi làm)

| Tệp | Đang có | Thiếu |
|---|---|---|
| `patch/RomPatcher.kt` | IPS/BPS/UPS, nhận dạng theo chữ ký, BPS/UPS kiểm CRC32 | xdelta/PPF cho ISO lớn |
| `patch/PatchFlow.kt` | vá theo Uri, ghi cạnh ROM "(Việt hóa)", giới hạn 256 MB trong RAM | quét ROM theo hash, gói patch |
| `library/DiscSet.kt` | nhận diện cue/m3u, cảnh báo thiếu đĩa | hash theo bộ đĩa |
| `library/GameMeta.kt` | `.monika.json` (title/cover/postUrl/postId/labels) | không lưu hash ROM |
| `config/monika-config.json` | `downloadHosts` (mode direct/browser) | chưa có `patches` |

## 4. Định dạng gói `.monikapatch`

Zip thường (không mật khẩu), tối đa **16 MB**, tối đa **8 tệp**:

```
manifest.json          # bắt buộc, UTF-8
patch/<ten>.ips|bps|ups|xdelta|ppf   # 1..4 tệp, đặt trong patch/
cover.png              # tùy chọn, ≤ 512 KB (ảnh bìa bản Việt hóa)
```

### 4.1 `manifest.json` (schemaVersion 1)

```json
{
  "schemaVersion": 1,
  "id": "aowvn-viethoa-<game>-<phienban>",
  "game": { "title": "Tên game hiển thị", "system": "snes", "postUrl": "https://aow.vn/..." },
  "patch": { "file": "patch/viethoa.bps", "format": "bps", "version": "1.0", "note": "..." },
  "rom": {
    "crc32": "1a2b3c4d",
    "sha1": "40 ký tự hex (tùy chọn nhưng nên có)",
    "size": 3145728,
    "headerVariants": ["raw", "strip512", "strip16"],
    "name": "Tên ROM gợi ý (không phải link)"
  },
  "output": { "name": "Ten game (Viet hoa).sfc" },
  "source": { "url": "https://.../viethoa.bps", "mirror": [] }
}
```

Quy tắc: `schemaVersion` > 1 → từ chối kèm thông điệp "bản Monika cũ, hãy cập nhật". `id` chỉ dùng để nhận diện, **không** dùng làm đường dẫn tệp. `source.url` chỉ dùng khi người chơi mở bằng link, phải thuộc `downloadHosts` của config đã ký.

## 5. Khớp hash ROM

1. Tính **CRC32 + SHA-1 + size** theo luồng 1 MB, không nạp cả tệp vào RAM; cache theo `(uri, size, lastModified)`.
2. Thử các biến thể header theo `headerVariants`: `raw`; `strip512` (SNES copier header); `strip16` (iNES/nes 16 byte). Ghi rõ biến thể khớp trong kết quả.
3. Đĩa nhiều CD (PS1/PSP...): dùng `DiscSet` để lấy danh sách đĩa; hash **đĩa 1** (hoặc tệp `.cue`/`.m3u` trỏ tới) và khớp theo tập; manifest có thể khai `rom.discs[]` thay cho `crc32/sha1` đơn.
4. Ưu tiên khớp **SHA-1**; chỉ có CRC32 + size thì chấp nhận nhưng hiện cảnh báo "khớp yếu" trước khi ghép.
5. Không khớp: hiện tên + hash mong đợi + hash tệp đang xét, gợi ý "chọn ROM khác" hoặc "bỏ header". Không tự sửa ROM gốc.

## 6. Luồng người dùng

- **Mở gói**: intent filter `application/x-monikapatch` (đuôi `.monikapatch`), và `.ips/.bps/.ups/.xdelta/.ppf` khi mở trực tiếp; mở từ trang game qua `postUrl`.
- **Tìm ROM**: quét thư mục người chơi chọn (SAF, giữ quyền) + Thư viện hiện có; dừng ở ROM khớp đầu tiên, ưu tiên ROM trong Thư viện.
- **Ghép**: ROM ≤ 256 MB → `RomPatcher` (RAM); lớn hơn → xdelta/PPF theo luồng (G1b), ghi tệp tạm rồi đổi tên nguyên tử.
- **Kết quả**: ghi cạnh ROM gốc, tên theo `output.name`, thêm vào Thư viện, gắn nhãn "Việt hóa"; ROM gốc giữ nguyên.
- **Không thấy ROM**: màn hướng dẫn chỉ hiện **tên + hash + hệ máy**, không link tải.

## 7. Thông báo "có bản Việt hóa" (G3)

Config mới `patches` (mặc định `[]`), tăng `configVersion`:

```json
{ "patches": [ { "system": "snes", "rom": { "crc32": "...", "sha1": "...", "size": 0 },
  "patch": { "title": "Việt hóa ...", "version": "1.0", "url": "https://.../viethoa.bps", "format": "bps" } } ] }
```

- So khớp khi mở Thư viện/trang game; chỉ đọc config đã ký, **không** gọi Worker.
- `url` phải thuộc `downloadHosts`; sai host → ẩn gợi ý, ghi vệt.

## 8. Mô hình đe dọa

| Rủi ro | Chặn |
|---|---|
| Zip slip (`../`, đường dẫn tuyệt đối) | Chuẩn hoá, chỉ nhận `manifest.json` + `patch/*` + `cover.png`; từ chối còn lại |
| Zip bomb | Giới hạn 16 MB nén, 64 MB giải nén, tỉ lệ nén > 100× → từ chối |
| Manifest độc | Kiểm schema, độ dài trường, `id` không dùng làm đường dẫn; JSON ≤ 64 KB |
| URL ngoài `downloadHosts` | Từ chối tải; chỉ https; config phải hợp lệ chữ ký |
| Patch độc hại | Patch chỉ sửa dữ liệu ROM trong biên; offset/size kiểm; BPS/UPS tự kiểm CRC; không thực thi gì từ gói |
| Ghi đè tệp người dùng | Tên ra phải mới; trùng thì thêm hậu tố, không ghi đè |
| Bản Play | Chỉ ghép patch có sẵn trong máy; không tải patch/ROM ngoài (A65) |

## 9. Phân kỳ & cách kiểm

| Kỳ | Việc | Kiểm |
|---|---|---|
| G0 | Đặc tả này | PM đọc, duyệt |
| G1 | Lõi: đọc manifest, chỉ mục hash (CRC32/SHA-1 streaming, cache), test ca sai hash/header/tệp hỏng | JUnit JVM |
| G1b | xdelta/PPF theo luồng cho ISO lớn | JUnit + tệp mẫu tự sinh |
| G2 | Giao diện: mở gói → quét → ghép → Thư viện; màn hướng dẫn không link | Robolectric, token `Monika.*` |
| G3 | Config `patches` + thông báo | Test config, tăng `configVersion` |
| G4/G5 | Monika Pack, bản PC | Chờ sếp |

## 10. Câu hỏi mở (cần PM chốt)

1. Có ký gói patch bằng Ed25519 như `config.signed.json` không? (đề xuất: có, khóa công khai nhúng sẵn; gói không ký vẫn cho ghép nhưng hiện cảnh báo).
2. Định dạng ưu tiên cho ISO lớn: xdelta3 (nhỏ, cần thư viện native) hay PPF (thuần Java, dễ)?
3. Có cho phép gói chứa nhiều patch cho nhiều bản ROM (cùng game, khác vùng) trong 1 `.monikapatch` không?
