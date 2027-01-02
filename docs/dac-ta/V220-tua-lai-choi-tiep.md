## V220 — Chơi tiếp đúng chỗ và tua lại (Android)

- Người làm: phiên "Thêm tính năng giả lập khác chưa có" (D4)
- Thiết kế gốc: lệnh của sếp 02/01/2027 (Monika phải có thứ giả lập khác chưa có)
- Trạng thái: Đang làm

### 1. Mục tiêu
Mở lại game là vào đúng khung hình lúc thoát, kể cả khi Android tự tắt app. Chơi hỏng thì bấm "Tua lại", kéo thanh về trước và thấy hình game ngay, buông tay là chơi tiếp từ đó. Dải ảnh bên dưới giữ các lúc đã chơi, kể cả hôm qua.

### 2. Ngoài phạm vi
Game Java, Flash, web, RPG Maker, Ren'Py, Kirikiri (lõi không chụp được trạng thái). 3DS chạy bằng Azahar. Monika PC làm sau. Giảm độ trễ phím (run-ahead).

### 3. Tiêu chí đạt
- [ ] Thoát rồi mở lại: game hiện đúng màn lúc thoát. Máy ảo Android 11 và 14, cột "Chơi tiếp" của `choi-thu-android.py`.
- [ ] Save trong máy mới hơn điểm tự lưu (vừa nhập save khác) thì không tự chơi tiếp, save mới được giữ.
- [ ] Lõi đổi phiên bản, tệp hỏng, hay app tắt giữa lúc chơi tiếp: game mở như thường từ đầu.
- [ ] Tua lại rồi tiến lại được. Trước khi nhảy về lúc cũ, lúc hiện tại được giữ lại.
- [ ] Đang chơi có thành tựu kiểu hardcore thì tắt hẳn.
- [ ] Số đo: chụp điểm tua chiếm dưới 2% thời gian một khung hình; RAM thêm không quá 12 MB; tắt trong Cài đặt thì không tốn gì.

### 4. Bản Play
`có`: dùng chung mã.

### 5. Config
Không đổi.

### 6. Chọn cách làm
| Cách | Dự án | Nhận xét |
|---|---|---|
| Vòng đệm trong RAM, mỗi điểm chỉ giữ phần khác điểm trước | RetroArch, binjgb | **Dùng** cho khoảng một phút gần nhất. Phần khác nhau tính bằng XOR nên đi lùi hay đi tới đều được |
| Chụp trọn mỗi vài giây, giữ 20 điểm trong RAM | PPSSPP | 35 tới 70 MB mỗi điểm, thoát là mất |
| Tự lưu lúc thoát | Lemuroid | **Dùng**, thêm phần so save để không đè save mới nhập |
| Ghi điểm kèm ảnh ra đĩa, càng cũ càng thưa | chưa thấy giả lập nào | **Dùng** cho các lúc cũ hơn |

Phần chụp chạy trên luồng của lõi, phần so và nén chạy ở luồng riêng. Lõi chụp quá lâu (PSP, N64…) thì tự bỏ vòng đệm trong RAM và chỉ ghi điểm lúc mở menu hoặc rời game, là lúc người chơi không thấy khựng.

### 7. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Vòng đệm tua trong `:libretrodroid`, tạm dừng lõi, nạp trạng thái trước hình đầu, test native và số đo trên lõi thật | — | sau |
| 2 | Kho điểm trên đĩa và tự chơi tiếp | 1 | sau |
| 3 | Bảng "Tua lại", nút trong menu, mục trong Cài đặt, bài thử máy ảo | 2 | sau |

### 8. Rủi ro
Save: trạng thái cũ mang theo cả save cũ trong nó, nên nhảy về trước sẽ đưa save trong game về lúc đó; vì vậy luôn giữ điểm ngay trước khi nhảy. Điểm trên đĩa nằm trong thư mục riêng, không đụng tệp save hay ô lưu. Có giới hạn dung lượng mỗi game và toàn bộ. Không gọi Worker.
