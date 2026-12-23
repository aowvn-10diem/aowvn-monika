# V213 — Monika bản PC (Windows)

- Người làm: luồng "Lên kế hoạch Monika bản PC"
- Trạng thái: bước 0 đạt, sếp đã thử và chạy được game (#872). Từ 24/12/2026 làm tiếp theo [A117] ở #337

### 1. Mục tiêu
Người chơi mở Monika trên máy tính Windows, chọn thư mục game và bấm là chơi. Bản PC dùng lại mã, cấu hình và giao diện của app Android nhiều nhất có thể.

### 2. Ngoài phạm vi
macOS, Linux, Microsoft Store (cấm app giả lập), tự viết máy chơi riêng, game APK.

### 3. Tiêu chí đạt (bước 0)
- [x] Giải nén là chạy, không cần cài Java hay RetroArch.
- [x] Quét được `.nds`, `.gba` và `.zip` chứa game, kể cả thư mục và tên tệp có dấu tiếng Việt.
- [x] CI mở game thử NDS và GBA bằng đúng tệp `.exe` giao cho người dùng, ảnh chụp đúng màu.
- [x] Không sửa tệp nào trong `app/`; Gradle gốc không biết tới `pc/`.
- [x] Sếp chơi được game thật trên máy của mình (PM báo ở [A117]).
- [ ] Tay cầm thật nhận trên máy Windows [CHƯA KIỂM].

### 4. Bản Play
`không`.

### 5. Config
Không đổi ở bước 0: đọc `systems` trong `config/monika-config.json`. Bước 2 thêm mục link lõi Windows kèm SHA-256.

### 6. Chia PR
Mỗi PR một việc, có ảnh trước và sau.

| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Bước 0: bản chạy thử NDS, GBA | — | #872, đã gộp |
| 2 | Cửa sổ và khung app: tỉ lệ 100–200%, nhớ chỗ, phím tắt, tay cầm | 1 | #883, đã gộp |
| 3 | Hai game trùng tên tệp không dùng chung save | 2 | #899, đã gộp |
| 4 | Trang chủ: các kệ như Android, đọc feed aow.vn, bấm tải thì mở trình duyệt | 3 | #910 |
| 5 | Thư viện: tìm, lọc, sắp xếp, trang một game, chơi gần đây, nhiều thư mục | 4 | #911 |
| 6 | Tách phần chung khỏi `:app`, chỉ dời tệp (mục 8) | PM khóa tệp | |
| 7 | Ảnh bìa game (`boxArt`) | 5, 6 | |
| 8 | Tải lõi Windows khi cần, đủ hệ giả lập | 5 | |
| 9 | Ghép Việt hóa bằng gói Monika Pack | 2 | #902, đã gộp |
| Sau | Bộ cài, báo bản mới, trang tải; game Java, game `.exe`, chuyển save với điện thoại | 8 | |

### 7. Rủi ro
Save nằm ở `%LOCALAPPDATA%\AowVN Monika PC\save`, ngoài thư mục app, nên thay bản mới không mất. Không gọi Worker. RetroArch và hai lõi (melonDS DS GPLv3, mGBA MPL 2.0) là bản gốc, kèm giấy phép trong thư mục `giay-phep`. Bộ này chưa ký số nên Windows sẽ cảnh báo khi mở lần đầu.

### 8. Tệp dời khỏi `:app`
Đo trên main `f0d845a`: 61 tệp (5.148 dòng) biên dịch được cho desktop mà không phải sửa. Chỉ dời tệp bản PC thật sự dùng; phần còn lại (cài APK, chẩn đoán Android, tài khoản) để nguyên trong `:app`. Tên gói giữ nguyên nên nơi gọi không đổi.

| Lượt | Tệp (dưới `app/src/main/java/vn/aow/monika/`) | Để làm gì |
|---|---|---|
| 1 | `library/GameMeta.kt`, `library/NdsContent.kt`, `library/NdsBanner.kt`, `library/DiscSet.kt`, `library/RomSniff.kt`, `feed/Thumbs.kt`, `config/HomeConfig.kt` | Trang chủ, Thư viện |
| 2 | `patch/DiscPatchers.kt`, `patch/PatchApplier.kt`, `patch/PatchIo.kt`, `patch/PatchModels.kt`, `patch/RomHashCache.kt`, `patch/RomPatcher.kt`, `patch/XdeltaPatcher.kt`, `ui/ghep/RomRegion.kt`, `util/SafeZipPath.kt` | Ghép Việt hóa |
| 3 | `library/SaveFormats.kt`, `library/ConsoleSaveFormats.kt` | Chuyển save với điện thoại |

Lượt 2 đi kèm `config/PatchEntry.kt`, `ghep/PackFile.kt` và các tệp `patch/`, `ui/ghep/` mà #902 đã dùng (xem `maChung` trong `pc/build.gradle.kts`).

Ảnh bìa cần thêm `library/GameInfoResolver.kt` và `library/BoxArts.kt`; `BoxArts.kt` còn dùng `android.net.Uri` nên phải sửa nhỏ trước, làm PR riêng sau #894 (PM đã đồng ý khóa hai tệp này cho Duet). Trước khi có module chung, `pc/` biên dịch thẳng tệp cần dùng từ `app/` (tác vụ `maChung`), nên không có bản sao.
