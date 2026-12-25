# V216 — Game Java (J2ME) trên Monika PC

- Người làm: luồng "Lên kế hoạch Monika bản PC"
- Trạng thái: Nháp, mới khảo sát (25/12/2026), chờ PM chốt. Chưa viết mã.

**Đề xuất: đóng kèm FreeJ2ME-Plus, chạy như chương trình riêng giống RetroArch, 3 PR, thêm khoảng 3–5 MB [ƯỚC LƯỢNG].** Không chuyển `j2me/` sang PC. PR 1 là phép thử: không đạt thì dừng ở đó.

### 1. Mục tiêu
Người chơi bỏ tệp `.jar` vào thư mục game, thấy game trong Thư viện, bấm là chơi bằng bàn phím hoặc tay cầm, thoát rồi mở lại vẫn còn save.

### 2. Ngoài phạm vi
Game Java nhiều người chơi, Bluetooth, tin nhắn, camera, cảm biến. Chuyển save Java giữa điện thoại và PC (xem mục 7).

### 3. Kết quả khảo sát
**Dùng lại `j2me/` được bao nhiêu.** Đo trên main 1aad69bb bằng JDK 21, bỏ dần tệp không biên dịch được khi không có Android:

| Phần | Tệp | Dòng |
|---|---|---|
| Cả `j2me/src/main/java` | 643 | 75.513 |
| Biên dịch được nguyên trạng | 314 | 20.714 (27%) |

- 27% đó chủ yếu là khung API: khai báo âm thanh, mạng, cảm biến, danh bạ và lớp riêng của các hãng máy. Phần làm game hiện hình thì gắn chặt Android: trong 13.144 dòng `lcdui`, 11.766 dòng nằm ở tệp có gọi Android.
- 3D và âm thanh là mã C/C++ dựng cho Android (khoảng 111.600 dòng, kể cả thư viện kèm), phải dựng lại cho Windows. `dexlib/` không cần vì Java trên PC chạy thẳng `.jar`.
- Dùng lại được ngay: đoán cỡ màn hình theo từng game (`runner/J2meScreen.kt` trong `:app`), nhãn và link trong config, luật kiểm save RMS trong `SaveFormats.validateRms`.

**Trình chạy có sẵn**

| Trình chạy | Giấy phép | Hợp GPLv3 | Nhận xét |
|---|---|---|---|
| FreeJ2ME-Plus | GPLv3 ([tài liệu libretro](https://docs.libretro.com/library/freej2me_plus/)) | có | Viết bằng Java, có 3D M3G và Mascot Capsule v3, đang được bảo trì. **Chọn** |
| FreeJ2ME gốc | GPLv3 (tệp `.info` trong RetroArch 1.22.2) | có | Bản trên SourceForge từ 2018; bản Plus là nhánh nối tiếp |
| MicroEmulator | LGPL 2.1 / Apache 2.0 ([Wikipedia](https://en.wikipedia.org/wiki/MicroEmulator)) | có | Ngừng phát triển |
| KEmulator nnmod | chưa tìm thấy giấy phép | không dùng | Không rõ giấy phép thì không được đóng kèm |
| Chuyển `j2me/` sang PC | Apache-2.0 | có | Phải viết lại phần hình, phím, âm thanh và dựng lại 3D; ước lượng từ 8 PR |

**Cách ghép.** Lõi libretro của FreeJ2ME-Plus chỉ là vỏ: nó gọi `javaw` có sẵn trên máy, mà người chơi thường không có Java. RetroArch 1.22.2 đang đóng kèm cũng không có lõi này. Vì vậy Monika mở thẳng bản cửa sổ (AWT) của FreeJ2ME-Plus bằng bộ Java đã nằm trong gói, ở một tiến trình riêng. Bộ Java đó có sẵn `java.desktop` nên không cần thêm module [CHƯA KIỂM bằng cách chạy thật].

**Dung lượng.** Bản FreeJ2ME gốc nén 2,8 MB (SourceForge). Bản Plus chưa đo; PR 1 ghi số thật. Bộ cài hiện là 105 MB.

### 4. Tiêu chí đạt
- [ ] PR 1: CI Windows mở một MIDlet tự viết bằng đúng tệp `.exe`, ảnh chụp đúng màu; MIDlet ghi RMS, chạy lần hai đọc lại được.
- [ ] Đường dẫn và tên người dùng Windows có dấu vẫn chạy.
- [ ] Save nằm trong `%LOCALAPPDATA%\AowVN Monika PC\save`, thay bản app không mất; hai game trùng tên không chung save.
- [ ] Game hỏng thì báo lỗi rõ, không đứng im.
- [ ] Mã nguồn đúng commit đã đóng kèm được ghi link, kèm tệp giấy phép.
- [ ] Game `.jar` không đọc, ghi được tệp ngoài thư mục của nó (mục 7).
- [ ] Sếp chơi thử ít nhất 3 game Java thật, trong đó 1 game 3D.

### 5. Bản Play và config
Bản Play: `không`. Config: dùng hệ `java` có sẵn, đọc `extensions`, `labels` và cỡ màn mặc định `j2meScreen`. Trình chạy ghim theo commit và SHA-256 trong `pc/dong-goi/`, không đổi `config/`.

### 6. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Dựng FreeJ2ME-Plus từ commit đã ghim, MIDlet thử tự viết, chạy thật trên CI; đo dung lượng, kiểm cách ly | — | |
| 2 | Hệ `java` trong Thư viện: quét `.jar`, mở game, cỡ màn, phím và tay cầm, chỗ lưu save | 1 đạt | |
| 3 | Giấy phép, hướng dẫn, báo lỗi, đưa vào bộ cài; sửa theo game sếp thử | 2 | |

### 7. Rủi ro
- **An toàn, quan trọng nhất.** Trên Android game Java bị hệ điều hành nhốt lại. Trên PC, `.jar` là mã chạy với đủ quyền của người dùng nếu trình chạy không chặn. PR 1 phải thử bằng một `.jar` cố đọc tệp ngoài và mở chương trình khác; chặn không được thì không phát hành.
- **Tương thích.** Android dùng JL-Mod, PC dùng FreeJ2ME-Plus nên có game chạy bên này mà lỗi bên kia. Chưa thử game thật nào [CHƯA KIỂM].
- **Save không dùng chung.** Hai trình chạy lưu RMS theo cách riêng, nên chưa có nút chuyển save cho Java. Làm bộ đổi định dạng là việc riêng, sau PR 3.
- **Chưa xác nhận:** tệp LICENSE tại đúng commit sẽ ghim, tùy chọn dòng lệnh của bản AWT, độ trễ âm thanh. Kiểm ở PR 1.
- Không gọi Worker, không đụng save của các hệ đang có.
