# V213 — Monika bản PC (Windows)

- Người làm: luồng "Lên kế hoạch Monika bản PC"
- Trạng thái: sếp duyệt bước 0 ngày 23/12/2026; các bước sau chờ sếp thử bản chạy thử

### 1. Mục tiêu
Người chơi mở Monika trên máy tính Windows, chọn thư mục game và bấm là chơi. Bản PC dùng lại mã, cấu hình và giao diện của app Android nhiều nhất có thể.

### 2. Ngoài phạm vi
macOS, Linux, Microsoft Store (cấm app giả lập), tự viết máy chơi riêng, game APK.

### 3. Tiêu chí đạt (bước 0)
- [ ] Giải nén là chạy, không cần cài Java hay RetroArch.
- [ ] Quét được `.nds`, `.gba` và `.zip` chứa game, kể cả thư mục và tên tệp có dấu tiếng Việt.
- [ ] CI mở game thử NDS và GBA bằng đúng tệp `.exe` giao cho người dùng, ảnh chụp đúng màu.
- [ ] Không sửa tệp nào trong `app/`; Gradle gốc không biết tới `pc/`.
- [ ] Sếp chơi được game thật trên máy của mình, tay cầm nhận.

### 4. Bản Play
`không`.

### 5. Config
Không đổi ở bước 0: đọc `systems` trong `config/monika-config.json`. Bước 2 thêm mục link lõi Windows kèm SHA-256.

### 6. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Bước 0: bản chạy thử NDS, GBA (kèm đặc tả này) | — | PR này |
| 2–4 | Bước 1: tách phần chung khỏi `:app`, chỉ dời tệp, không đổi hành vi | 1, sếp thử đạt | |
| 5–9 | Bước 2: thư viện, tự tải lõi, ghép Việt hóa, đủ 20 hệ giả lập | 2–4 | |
| 10–11 | Bước 3: bộ cài, báo bản mới, trang tải | 5–9 | |
| 12–14 | Bước 4: game Java, game `.exe`, chuyển save với điện thoại | 10–11 | |

### 7. Rủi ro
Save nằm ở `%LOCALAPPDATA%\AowVN Monika PC\save`, ngoài thư mục app, nên thay bản mới không mất. Không gọi Worker. RetroArch và hai lõi (melonDS DS GPLv3, mGBA MPL 2.0) là bản gốc, kèm giấy phép trong thư mục `giay-phep`. Bộ này chưa ký số nên Windows sẽ cảnh báo khi mở lần đầu.
