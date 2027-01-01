# V217 — Monika PC: màn chào, cửa sổ bo góc, chơi trong khung

- Người làm: luồng "Làm mới Monika PC"
- Trạng thái: Mã xong, đã có bản nháp `pc-v0.2.0` chờ sếp thử; chưa phát hành. Sếp giao 01/01/2027; PM hết hạn mức tới trưa 03/01 nên đợt này tự duyệt, ghi lại ở đây và ở #337.

### 1. Mục tiêu
Mở Monika PC thấy màn chào riêng rồi chuyển mượt vào Trang chủ. Cửa sổ bo tròn bốn góc. Bấm chơi thì game hiện ngay trong cửa sổ Monika, có thanh và menu như bản Android, không bị ép toàn màn hình, không nhảy sang cửa sổ RetroArch.

### 2. Ngoài phạm vi
Thêm hệ máy, đổi lõi, chuyển save nhanh sang điện thoại, phủ bóng kiểu màn hình cũ, đăng bản công khai (chờ sếp thử).

### 3. Tiêu chí đạt
- [x] Màn chào là tranh Monika tự vẽ bằng mã, hiện trước khi cửa sổ sẵn sàng, không làm app mở chậm hơn; Windows tắt hiệu ứng thì đứng yên.
- [x] Bốn góc trong suốt ở mức phóng 100, 125, 150, 200%, trên Windows 10 và 11; phóng to hay toàn màn hình thì vuông góc.
- [x] Kéo, kéo giãn, xếp sát mép, bóng, nút thu nhỏ, phóng to, đóng vẫn như cửa sổ Windows thường. Cài đặt có nút quay về khung của Windows.
- [x] Game của các hệ đang có chạy trong cửa sổ Monika, đúng tỉ lệ hình, đổi cỡ được, F11 để toàn màn hình.
- [x] Menu trong game: chơi tiếp, lưu và tải theo ô, tốc độ, mã cheat, tùy chọn giả lập, đổi đĩa, chơi lại, thoát về Thư viện.
- [x] Save cũ, save nhanh cũ của RetroArch đọc được; đường dẫn có dấu chạy được.
- [x] Game Java cũng nằm trong khung, rào an toàn của V216 giữ nguyên.
- [x] `choi-thu.yml` lượt Windows đạt; ảnh chụp từ tệp `.exe` thật.

### 4. Bản Play
`không`.

### 5. Config
Không đổi `config/`. Cài đặt riêng của bản PC thêm "Khung cửa sổ" và "Nơi chơi".

### 6. Chọn cách làm
**Cửa sổ.** Đã xem compose-fluent-ui, aurora, gkd. Cả ba đều giữ khung thật của Windows rồi bắt thông điệp, nên góc bo chỉ có từ Windows 11. Monika dùng cửa sổ trong suốt, tự vẽ góc và bóng, còn việc kéo, giãn, xếp sát mép vẫn trả về cho Windows (`WindowFrame.kt`), nên Windows 10 và 11 giống nhau.

**Khung chơi.**

| Cách | Dự án tham khảo | Nhận xét |
|---|---|---|
| Nhét cửa sổ RetroArch vào cửa sổ Monika (`SetParent`) | các launcher kiểu EmulationStation chỉ mở ngoài | Hai chương trình chung hàng đợi phím nên một bên treo là treo cả hai; menu Monika không vẽ đè lên được; RetroArch tưởng mất tiêu điểm rồi tự dừng |
| Nạp lõi thẳng trong Monika | Ludo, LibretroDroid (bản Android đang dùng) | Nhanh nhất, nhưng lõi lỗi là cả Monika đóng theo, mất cả menu |
| Tiến trình riêng chạy lõi, gửi hình về cho Monika vẽ | OpenEmu | **Chọn.** Lõi lỗi thì chỉ game dừng; menu, góc bo, tỉ lệ đều do Monika vẽ |

Trình chạy lõi là `pc/khung/khung.c`, dùng lại đúng lõi và `SDL2.dll` đang đóng kèm. RetroArch vẫn nằm trong gói, chọn lại được trong Cài đặt.

**Game Java.** FreeJ2ME-Plus vẫn chạy trong tiến trình có rào như V216, chỉ khác là không mở cửa sổ: `JavaStage.kt` lấy hình từ bộ đệm màn hình của nó, gửi về bằng đúng giao thức của `monika-khung`. Không sửa thêm dòng nào của FreeJ2ME-Plus.

### 7. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Đặc tả này | — | #997 |
| 2 | Màn chào, cửa sổ bo góc | 1 | #998 |
| 3 | Trình chạy lõi, khung chơi cho các hệ giả lập và game Java, Monika PC 0.2.0 | 2 | #999 |

### 8. Rủi ro
- Save: trình chạy mới ghi đúng tệp `.srm` mà RetroArch đang dùng, ghi qua tệp tạm rồi mới thay. Save nhanh mới ghi cùng định dạng để RetroArch mở lại được.
- Máy quá yếu hoặc card đồ họa lạ: chọn lại RetroArch hoặc khung của Windows trong Cài đặt.
- Không gọi Worker.
- Chưa kiểm được trên CI: nghe tiếng thật, tay cầm thật, nhiều màn hình, Windows 10 bản dành cho máy bàn [CHƯA KIỂM].
