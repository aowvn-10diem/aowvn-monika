# V213 — Monika bản PC (Windows)

- Người làm: luồng "Lên kế hoạch Monika bản PC"
- Trạng thái: bước 0 đạt, sếp đã thử và chạy được game (#872). Từ 24/12/2026 làm tiếp theo [A117] ở #337

### 1. Mục tiêu
Người chơi mở Monika trên máy tính Windows, chọn thư mục game và bấm là chơi. Bản PC dùng lại mã, cấu hình và giao diện của app Android nhiều nhất có thể.

### 2. Ngoài phạm vi
macOS, Linux, Microsoft Store (cấm app giả lập), game APK. (Khung chơi tự làm nay thuộc [V217](V217-monika-pc-khung-choi.md).)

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
| 4 | Trang chủ: các kệ như Android, đọc feed aow.vn, bấm tải thì mở trình duyệt | 3 | #910, đã gộp |
| 5 | Thư viện: tìm, lọc, sắp xếp, trang một game, chơi gần đây, nhiều thư mục | 4 | #911, đã gộp |
| 6 | Dùng thẳng mã Android qua `maChung`, không dời tệp (mục 8, [A122]) | — | làm dần trong từng PR |
| 7 | Ảnh bìa game (`boxArt`) | 5, 6 | #915, #918, đã gộp |
| 8 | Thêm hệ giả lập, lõi đóng kèm trong gói ([A125], [A126]): 12 hệ | 5 | #926, #929, đã gộp |
| 9 | Ghép Việt hóa bằng gói Monika Pack | 2 | #902, đã gộp |
| 10 | Báo bản mới, workflow phát hành bản nháp ([A131]) | 8 | #937, #938, đã gộp |
| 11 | Bộ cài, mục Windows trên trang tải | 10 | #942, #943, #944, đã gộp |
| 12 | Chuyển save với điện thoại ([A135], mục 9): GBA, NDS, PS1; bản 0.1.2 | 5 | #945, đã gộp |
| Sau | Lõi tải khi cần; game Java ([V216](V216-game-java-pc.md), chờ chốt), game `.exe` | 8 | |

Hệ chưa đưa vào ([A129], [A130]): N64 và 3DS vì lõi bản Windows chưa kèm đủ giấy phép để phát hành lại; PSP và RPG Maker 2000 vì chưa biết lõi dựng từ commit nào; SNES và Mega Drive vì giấy phép không cho dùng thương mại, chờ sếp quyết.

### 7. Rủi ro
Save nằm ở `%LOCALAPPDATA%\AowVN Monika PC\save`, ngoài thư mục app, nên thay bản mới không mất. Không gọi Worker. RetroArch và các lõi là bản gốc, kèm giấy phép trong thư mục `giay-phep`. Bộ này chưa ký số nên Windows sẽ cảnh báo khi mở lần đầu.

### 8. Mã Android dùng cho bản PC
[A122]: không tạo module chung và không dời tệp khỏi `:app`. Tác vụ `maChung` trong `pc/build.gradle.kts` biên dịch thẳng tệp từ `app/`, nên không có bản sao. Hàm nào chỉ vướng một dòng `android.*` thì tách hàm thuần ngay trong `:app`, PR nhỏ, có test so trước và sau.

Đo trên main `f0d845a`: 61 tệp (5.148 dòng) biên dịch được cho desktop mà không phải sửa. Tệp bản PC dùng hoặc sẽ dùng (dưới `app/src/main/java/vn/aow/monika/`):

| Tệp | Để làm gì | Trạng thái |
|---|---|---|
| `library/GameMeta.kt`, `library/NdsContent.kt`, `feed/Thumbs.kt` | Thư viện, ảnh | đã dùng |
| `config/HomeConfig.kt` | Trang chủ | đã dùng |
| `config/PatchEntry.kt`, `ghep/PackFile.kt`, 9 tệp trong `patch/`, 3 tệp trong `ui/ghep/` | Ghép Việt hóa | đã dùng (#902) |
| `library/GameName.kt`, `library/BoxArts.kt`, `library/NdsBanner.kt`, `library/DiscSet.kt` | Ảnh bìa, icon NDS, game nhiều đĩa | đã dùng |
| `library/RomSniff.kt` | Đoán hệ máy | sau |
| `library/SavePack.kt`, `library/SaveFormats.kt`, `library/ConsoleSaveFormats.kt`, `config/SaveTransferConfig.kt` | Chuyển save với điện thoại | đã dùng |

Đổi tên hay xóa một tệp đã dùng thì phải sửa `maChung` và `paths` của `.github/workflows/monika-pc.yml` cùng lúc.

### 9. Chuyển save với điện thoại
Trang game có "Xuất save" và "Nhập save", dùng đúng gói `.zip` của app Android (`ram.srm` và `monika-save.json`). Người dùng tự chép tệp giữa hai máy, không qua máy chủ. Phần đọc, kiểm và ghi gói nằm ở `SavePack.kt` trong `:app`, tách từ `GameSaveTransfer.kt`, cả hai bên cùng gọi.

| Hệ | Có nút | Vì sao |
|---|---|---|
| GBA, NDS | có | Cùng lõi (`mgba`, `melondsds`), save là cùng một vùng nhớ; CI cho game thử tự ghi save, xuất, sửa, nhập rồi chơi tiếp để biết game có đọc save đã nhập |
| PS1 | có | Cùng lõi `pcsx_rearmed`, save là nguyên thẻ nhớ 128 KiB; CI xuất, nhập, chơi tiếp rồi so từng byte |
| Dreamcast | không | App Android chưa có phần chuyển save Dreamcast (`saveTransfer` không có `dc`), nên chưa có định dạng nào để khớp. Trên máy tính, lõi ghi vào thẻ VMU dùng chung cho mọi game (`he-thong/dc/vmu_save_A1.bin`), nhập cho một game sẽ đè save của game khác |
| Hệ khác | không | Cũng chưa có trong `saveTransfer` |

- Save nhanh không chuyển: nó gắn với đúng bản dựng của lõi. Gói từ điện thoại có save nhanh thì máy tính bỏ qua phần đó và nói rõ.
- Mã game là SHA-256 của chính ROM, kể cả khi ROM nằm trong `.zip` trên máy tính.
- Trước mỗi lần nhập, save cũ được chép vào `save-sao-luu/<tên game> <lúc nhập>/`, giữ nguyên tên nên nhập lại được ngay. Save tự động của RetroArch cũng dời vào đó, vì nó có thể che mất save vừa nhập.
- Có game đang chạy, kể cả từ cửa sổ Monika khác, thì không cho xuất hay nhập.
- RetroArch xếp save vào thư mục con mang tên lõi (`save/mGBA/…`). Trang game trước đây tìm ở ngoài nên luôn báo "Chưa có save nào", và phần chia save cho hai game trùng tên không chép được save cũ. Nay cả hai đọc đúng chỗ; cách xếp này được ghim trong cấu hình bắt buộc.
