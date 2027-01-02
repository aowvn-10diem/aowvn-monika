## V218 — Nhẹ RAM, mở game dưới 1 giây (Android)

- Người làm: phiên "Tối ưu giả lập Android"
- Thiết kế gốc: lệnh của sếp 02/01/2027 (RAM giảm tới 80%, nhanh gấp 3, mã tốt gấp 3, mọi game mở dưới 1 giây)
- Trạng thái: Đang làm

### 1. Mục tiêu
Bấm Chơi là thấy hình game ngay. Game nặng đỡ bị Android tắt vì hết RAM. Mốc so sánh là bản 0.8.37.

### 2. Ngoài phạm vi
Thời gian tải lõi và game từ mạng, hoạt cảnh mở đầu nằm trong game, Monika PC (thread riêng), phát hành và đăng gói lõi (chờ sếp đồng ý).

### 3. Tiêu chí đạt
- [ ] `scripts/do-mo-game.py` đo mọi hệ trong `choi-thu-android.py`, lần đầu và mở lại, tính từ lệnh mở màn chơi tới hình đầu của game (không tính màn chờ).
- [ ] Mỗi hệ dưới 1000 ms; hệ nào chưa tới thì bảng ghi số thật và lý do.
- [ ] `scripts/do-app.py`, `scripts/do-giai-lap.py`: RAM khi chơi, đỉnh và ở Trang chủ, Thư viện không tăng ngoài phần ghi ở mục 7.
- [ ] `choi-thu.yml` đạt mọi hệ: vào game, bấm phím, ô lưu, thoát, mở lại còn save, cheat.
- [ ] Lõi NDS tự dựng: hình và tiếng từng khung, ô lưu, save pin giống lõi đang dùng.
- [ ] Cảnh báo phân tích tĩnh, hàm quá dài và phần mã lõi có test được đếm trước và sau.

### 4. Bản Play
`có`: dùng chung mã mở game và dựng sẵn tiến trình.

### 5. Config
Không đổi. Cấu hình 92 (#1007) để riêng, chờ sếp đồng ý.

### 6. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Bài đo RAM, khởi động; bản thử cài cạnh app thật | — | #1008 |
| 2 | Bỏ bản chép ROM trong RAM, quét thư viện nhanh, mở game song song, dựng sẵn tiến trình, bài đo mở game | 1 | #1009 |
| 3 | Lõi NDS tự dựng ít RAM (dựng và đo, chưa đăng) | 2 | sau |
| 4 | Java, Flash, game web và phần còn trên 1 giây theo số đo | 2 | sau |

### 7. Rủi ro
Save: khóa kho save, đọc `.srm`, chốt không ghi đè khi lõi từ chối save giữ nguyên thứ tự; chỉ đổi luồng đọc. Tiến trình `:game` dựng sẵn nằm chờ trong bộ nhớ đệm của Android (đo ở cột riêng), đọc lại thiết lập và cấu hình mỗi lần mở game; tắt được bằng công tắc "Tải trước game". Không thêm lượt gọi Worker.
