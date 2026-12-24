## V214 — Một gói Việt hóa nhận nhiều bản ROM

- Người làm: Luồng A
- Thiết kế gốc: nghiên cứu 24/12 (cách 2), PM chốt [A124]; đặc tả ghép `docs/dac-ta/GHEP-PATCH.md`
- Trạng thái: Nháp

### 1. Mục tiêu
Người chơi có bản ROM nào trong số gói khai (USA, Europe, Rev 1…) cũng ghép được và ra cùng một game Việt hóa. Người làm gói đưa mỗi bản ROM một tệp vá, cùng một ROM kết quả.

### 2. Ngoài phạm vi
- Một tệp vá hợp mọi ROM (không có). ROM chưa khai trong gói vẫn bị từ chối.
- Cách 3 (vá từng tệp trong ROM NDS, nhận cả bản lạ nếu tệp gốc trùng hash): bước sau, V214 không viết mã.
- Game nhiều đĩa (app chưa ghép được); mục `patches` trong config.

### 3. Định dạng gói 2
**Gói `.monikapatch`**: vẫn là zip **đúng 2 mục**, `manifest.json` và `patches.bin` (các tệp vá nối liền nhau).

| Trường manifest | Nghĩa |
|---|---|
| `formatVersion` | 2 |
| `patchFile`, `patchSha256` | `patches.bin` và SHA-256 của cả tệp |
| `outputSha1`, `outputSize` | ROM kết quả chung, bắt buộc |
| `sources[]` | như cũ (`crc32`, `sha1`, `size`, `headerless`, `nameHint`), thêm `offset`, `length` của tệp vá cho bản đó; tối đa 16 |

`patchFormat` chung cho mọi tệp vá. `offset + length` phải nằm trong `patches.bin`, `length > 0`. JSON vẫn sâu tối đa 3 cấp.

**`monika-pack.json`** (APK Pack, gói PC): `formatVersion` 2; mỗi mục giữ các trường cũ cho ROM chính, thêm `outputSha1`, `outputSize`, `otherRoms[]` (`romCrc32`, `romSha1`, `romSize`, `romRegion`, `patchSha256`, `patchUrl`). Mỗi tệp vá vẫn nằm ở `assets/monika-patch/<sha256>`.

### 4. Luật
- **Gói dạng 1 chạy y như cũ.**
- **App cũ gặp gói `.monikapatch` dạng 2**: báo "Gói patch cần Monika mới hơn" (nhờ giữ đúng 2 mục và `formatVersion` 2). APK Pack mang app đi kèm; `build-pack` chỉ nhận gói dạng 2 khi APK chính thức có dấu `assets/monika-patch/goi-2.txt`.
- **Chữ ký** không đổi cách tính (ký `manifest.json`): manifest ghim SHA-256 của cả `patches.bin` và `offset`/`length` nên phủ mọi tệp vá.
- **Kết quả**: ghép xong tính SHA-1 và cỡ; khác `outputSha1`/`outputSize` thì xóa bản vừa tạo và báo lỗi.
- **Bản vá lớn bất thường** (có thể chứa gần cả game): từ chối khi một tệp vá > 8 MB **và** > 50% cỡ ROM nguồn (ROM không ghi cỡ thì tính theo `outputSize`). Kiểm ở trang tạo gói, `build-pack.py`, `sign-pack.py` và app. Ngưỡng [CHƯA KIỂM] với game thật.

### 5. Tiêu chí đạt
- [ ] Ba ROM giả khác hash, một gói dạng 2: mỗi ROM được vá bằng đúng tệp của nó và ra cùng một tệp (test JVM).
- [ ] ROM sai hash không được nhận, màn ghép báo sai bản như hiện nay.
- [ ] Tệp vá ra kết quả sai: báo lỗi, không còn thư mục game dở.
- [ ] `offset`/`length` vượt tệp, thiếu `outputSha1`, bản vá quá lớn, chữ ký sai: từ chối gói.
- [ ] Toàn bộ test gói dạng 1 hiện có vẫn đạt, không sửa kỳ vọng.
- [ ] Android và PC cùng đọc được (mã dùng chung qua `maChung`, [A122]).
- [ ] Trang tạo gói và `build-pack.yml` dựng được APK Pack và gói `.exe` từ nhiều tệp vá.
- [ ] Chỉ dùng ROM giả sinh trong test; không có ROM hay link game trong repo.

### 6. Bản Play
`có`: mở được gói dạng 2; không tải gì thêm.

### 7. Config
Không đổi.

### 8. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Đặc tả này | — | |
| 2 | App Android và PC đọc, ghép gói 2, kèm test; thêm `goi-2.txt` | 1 | |
| 3 | Trang tạo gói, trang ghép trên web, `build-pack.py`/`.yml`, `sign-pack.py`, hướng dẫn | 2 đã lên bản chính thức | |

### 9. Rủi ro
Không đụng save, phím, bố cục; ROM gốc giữ nguyên; không thêm lượt gọi Worker. Chưa thử với game thật [CHƯA KIỂM].
