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
| 4 | Tối ưu tốc độ khung chơi, Monika PC 0.2.1 | 3 | #1006 |

### 8. Rủi ro
- Save: trình chạy mới ghi đúng tệp `.srm` mà RetroArch đang dùng, ghi qua tệp tạm rồi mới thay. Save nhanh mới ghi cùng định dạng để RetroArch mở lại được.
- Máy quá yếu hoặc card đồ họa lạ: chọn lại RetroArch hoặc khung của Windows trong Cài đặt.
- Không gọi Worker.
- Chưa kiểm được trên CI: nghe tiếng thật, tay cầm thật, nhiều màn hình, Windows 10 bản dành cho máy bàn [CHƯA KIỂM].

### 9. Tốc độ (0.2.1)

Đo bằng `pc/dong-goi/do-toc-do.py` trên máy Windows của GitHub: không card đồ họa, màn 1024x768 ở 64 Hz, không loa. Hai bản chạy xen kẽ trên cùng một máy, lõi đo là `pc/khung/loi-do.c`. Lượt đo: Actions 53242084014. Mỗi ô là **0.2.0 → 0.2.1**.

| Số đo | 240x160 | 640x480 | 1280x960 | Game Java |
|---|---|---|---|---|
| Từ lúc bấm phím tới lúc vẽ hình, giữa (ms) | 93,2 → 37,1 | 90,6 → 39,8 | 94,4 → 36,5 | 65,7 → 48,4 |
| Khoảng cách giữa hai hình, 95% (ms) | 47,0 → 17,0 | 46,0 → 17,0 | 40,8 → 17,0 | 35,9 → 36,1 |
| CPU của Monika (% một nhân) | 114,6 → 51,2 | 99,1 → 59,9 | 77,3 → 50,9 | 53,0 → 25,0 |
| CPU của trình chạy game (% một nhân) | 3,6 → 0,7 | 4,9 → 1,3 | 10,2 → 2,3 | 4,1 → 1,9 |
| RAM của Monika (MB) | 408 → 171 | 415 → 177 | 2492 (*) → 175 | 282 → 158 |
| RAM của trình chạy game (MB) | 1,3 → 1,7 | 6,2 → 4,5 | 20,9 → 12,2 | 346 → 91 |
| Mở game (ms) | 229 → 165 | 205 → 174 | 183 → 173 | 1003 → 879 |
| CPU của trình chạy game lúc dừng (% một nhân) | 5,7 → 0 | 5,7 → 0 | 6,2 → 0 | 0,3 → 0,5 |

(*) Hai lần đo 0.2.0 ra 532 và 4453 MB, tùy lúc bộ dọn rác chạy. Bản 0.2.1 ra 174 và 177 MB.

Hình đứng yên: CPU của Monika 110 → 0,7%. Game có nhịp đúng bằng màn hình (64 Hz): khoảng cách giữa hai hình, 95% là 46,9 → 15,8 ms, bấm phím tới hình 99,5 → 37,7 ms. Tiếng không bị ngắt ở cả hai bản, đệm tiếng 33 → 31 ms. Game Java thử chỉ đổi hình khoảng 30 lần mỗi giây nên khoảng cách hình giữ nguyên.

**Đã chốt.**

| Việc | Cách làm |
|---|---|
| Đưa hình | Ba ô nhớ dùng chung giữa trình chạy game và Monika thay cho ống dữ liệu. Không mở được ô nhớ chung thì tự về ống như cũ. Monika phải chép hình ra trước khi vẽ: `Image.makeFromPixmap` của Skia chỉ trỏ vào ô nhớ, game đóng là Monika đứng |
| Nhịp | Nhịp game lệch nhịp màn không quá 1,2% thì chạy theo màn, tiếng co giãn tối đa 0,5% quanh nhịp đó. Lệch hơn, hoặc có từ hai màn hình, thì chạy theo đồng hồ riêng |
| Tay cầm | Đọc ở luồng riêng, không đợi lượt hình |
| Máy không có card đồ họa | Vẽ bằng CPU (`SOFTWARE_FAST`), phóng hình theo cách nhẹ, bóng đổ của khung vẽ sẵn một lần |
| Trong game | Tắt lần chờ màn hình của bộ vẽ, ra menu thì bật lại |
| Bộ nhớ | Bộ dọn rác Serial cho Monika và cho game Java |

**Đã thử, không dùng.**

| Cách | Kết quả |
|---|---|
| Giữ Direct3D trên máy không card | Bấm phím tới hình 48–74 ms, hình cách nhau khoảng 31 ms, CPU gấp hai rưỡi tới bốn rưỡi |
| OpenGL | Máy đo không có, tự rơi về vẽ bằng CPU |
| Chỉnh bộ dọn rác G1 | Vẫn nhiều RAM hơn Serial |
| Đưa hình 16 bit thẳng cho bộ vẽ | 4,7 ms mỗi hình, đổi sang 32 bit trước còn 0,17 ms |

**Cần máy thật [CHƯA KIỂM].** Máy có card đồ họa rời hoặc card trong CPU, màn 60 và 144 Hz, hai màn hình, loa thật, tay cầm thật. Số đo trên không suy ra được cho các máy này.
