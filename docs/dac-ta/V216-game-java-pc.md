# V216 — Game Java (J2ME) trên Monika PC

- Người làm: luồng "Lên kế hoạch Monika bản PC"
- Trạng thái: PR 1 (#952) đã gộp. PM chốt [A139]: làm tiếp PR 2 và PR 3 thành Monika PC 0.1.3; giữ gói PC ở JDK 21, chưa làm AppContainer.

**Đề xuất: đóng kèm FreeJ2ME-Plus, chạy như chương trình riêng giống RetroArch, 3 PR, thêm 1,6 MB (đo ở PR 1).** Không chuyển `j2me/` sang PC. PR 1 là phép thử: không đạt thì dừng ở đó.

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

**Cách ghép.** Lõi libretro của FreeJ2ME-Plus chỉ là vỏ: nó gọi `javaw` có sẵn trên máy, mà người chơi thường không có Java. RetroArch 1.22.2 đang đóng kèm cũng không có lõi này. Vì vậy Monika mở thẳng bản cửa sổ (AWT) của FreeJ2ME-Plus bằng bộ Java đã nằm trong gói, ở một tiến trình riêng. Bộ Java đó có sẵn `java.desktop` nên không cần thêm module (PR 1 đã chạy thật bằng `MonikaPC.exe`).

**Dung lượng.** `freej2me.jar` dựng từ mã đã ghim nặng 1.583.667 byte. Bộ cài hiện là 105 MB.

### 4. Tiêu chí đạt
- [x] PR 1: CI Windows mở một MIDlet tự viết bằng đúng tệp `.exe`, ảnh chụp đúng màu; MIDlet ghi RMS, chạy lần hai đọc lại được.
- [x] Đường dẫn có dấu (app, tệp game, thư mục save) vẫn chạy.
- [x] Save nằm trong `%LOCALAPPDATA%\AowVN Monika PC\save`, thay bản app không mất; hai game trùng tên không chung save.
- [x] Game hỏng, hoặc rào không dựng được, thì báo lỗi rõ bằng tiếng Việt, không chạy game, không đứng im.
- [x] Mã nguồn đúng commit đã đóng kèm được ghi link, kèm tệp giấy phép.
- [x] Game `.jar` không đọc, ghi được tệp ngoài thư mục của nó, không mở chương trình, không vào mạng (mục 8).
- [ ] Sếp chơi thử ít nhất 3 game Java thật, trong đó 1 game 3D.

### 5. Bản Play và config
Bản Play: `không`. Config: dùng hệ `java` có sẵn, đọc `extensions`, `labels` và `j2meScreen` (cùng cách đoán cỡ màn với Android). Trình chạy ghim theo commit và SHA-256 trong `pc/dong-goi/`, không đổi `config/`.

### 6. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Dựng FreeJ2ME-Plus từ commit đã ghim, MIDlet thử tự viết, chạy thật trên CI; đo dung lượng, kiểm cách ly | — | #952 |
| 2 | Hệ `java` trong Thư viện: quét `.jar`, mở game, cỡ màn, phím và tay cầm, chỗ lưu save | 1 đạt | #953 |
| 3 | Giấy phép, hướng dẫn, báo lỗi, đưa vào bộ cài; sửa theo game sếp thử | 2 | |

### 7. Rủi ro
- **An toàn.** `.jar` là mã chạy với quyền của người dùng nếu không có rào. Rào và phần còn hở: mục 8.
- **Tương thích.** Android dùng JL-Mod, PC dùng FreeJ2ME-Plus nên có game chạy bên này mà lỗi bên kia. Chưa thử game thật nào [CHƯA KIỂM].
- **Save không dùng chung.** Hai trình chạy lưu RMS theo cách riêng, nên chưa có nút chuyển save cho Java. Làm bộ đổi định dạng là việc riêng, sau PR 3.
- **Chưa kiểm:** nghe tiếng thật, độ trễ, tay cầm thật, game thật [CHƯA KIỂM].
- Không gọi Worker, không đụng save của các hệ đang có.

### 8. Kết quả PR 1
**Trình chạy đã ghim:** FreeJ2ME-Plus 1.53, commit [`52b25f75`](https://github.com/TASEmulators/freej2me-plus/tree/52b25f75824d247c23e352625be45157bfe87620). Tệp LICENSE tại đúng commit đó: GPLv3 trở lên, kèm ObjectWeb ASM (kiểu BSD). Trong mã còn có JLayer (GNU Library GPL 2 trở lên), vài tệp MIT và Apache-2.0; PR 3 phải kèm đủ. Dựng trong CI bằng `pc/dong-goi/dung-freej2me.py`, sửa bốn dòng ghi ở đầu tệp đó (PR 1 hai dòng, PR 2 thêm hai).

**Rào** (`JavaGame.kt`), dựng trước khi nạp game; không dựng được thì không chạy:
1. Quyền theo nguồn mã (SecurityManager của Java 21). Trình chạy cũng bị nhốt gần như game, vì game sửa được biến của nó để nhờ làm hộ.
2. Chặn theo việc, không xét ai gọi: đọc ngoài các thư mục cần thiết, ghi ngoài thư mục dữ liệu, mở chương trình, mạng, nạp mã máy, để lại `.dll`, gỡ rào.

**CI kiểm** bằng `kiem-java.py`: 34 cách phá trên Windows, chạy từ vị trí của game rồi từ vị trí của trình chạy đã bị chiếm, có cả lớp tự phong toàn quyền. Có rào: lọt 0, không dấu vết bên ngoài, máy chủ thử không nhận kết nối nào ([lượt chạy](https://github.com/aowvn-10diem/aowvn-monika/actions/runs/51758921402)). CI cũng chạy đúng game đó khi không rào và đòi các cách chính phải lọt, để biết bài thử là thật.

**Còn hở, ghi để cân nhắc trước PR 2:**
- SecurityManager bị bỏ từ JDK 24, nên phần này buộc gói PC ở lại JDK 21.
- Đây là rào trong máy Java, không phải của Windows: lỗi của chính máy Java có thể vượt qua. Muốn thêm một lớp thì dùng AppContainer.
- Game vẫn chiếm được CPU, RAM và ổ đĩa (ghi đầy thư mục của nó), và đọc được tên người dùng Windows, nhưng không có đường gửi đi.

**PR 2 phải nhớ:**
- Mở tiến trình với thư mục hiện hành là thư mục save của game và `JAVA_TOOL_OPTIONS=-Dfile.encoding=ISO_8859_1`; tệp game để ngoài thư mục đó.
- Game Nhật, Hàn cần bảng mã khác: trình chạy muốn tự mở lại chính nó nhưng bị rào cấm, nên Monika phải chọn bảng mã trước.
- Rào cấm đọc thư mục chứa game nên tệp `.jad` đi kèm bị bỏ qua. Tay cầm của trình chạy cần chương trình phụ, cũng bị cấm: Monika tự chuyển nút.

### 9. PR 2: vào Thư viện
| Việc | Cách làm |
|---|---|
| Nhận game | `.jar` có dòng `MIDlet-1`, kể cả nằm trong `.zip`. Chương trình Java của máy tính thì không hiện; tệp hỏng vẫn hiện để bấm Chơi là biết vì sao. Gói không kèm trình chạy thì Monika không nhận `.jar` |
| Save | `save\<chỗ riêng>\Java\<tên game>`, cùng sổ chống trùng tên với các hệ khác (`SaveSlots`) |
| Cỡ màn | Đoán như Android (`J2meScreenDetector`), phóng to theo số nguyên cho vừa màn hình |
| Phím | Thêm hàng số 0 đến 9, Backspace, Esc hai lần để thoát; còn lại là phím sẵn có của trình chạy |
| Tay cầm | Monika đọc tay cầm rồi bấm phím hộ khi cửa sổ game đang được chọn. Phần đọc tay cầm gọi mã máy nên ở lại tiến trình của Monika, không nằm chung với game |
| Báo lỗi | Kiểm tệp trước khi mở; mã thoát 90 là rào không dựng được, 91 là trình chạy không nạp được game |
| Thoát game | Game tự thoát thì cửa sổ đóng luôn, về Thư viện |

**CI kiểm** bằng `kiem-java.py`, mọi ca trừ đối chứng đều đi qua `GameScanner` và `RetroArch.play` như lúc bấm Chơi: phím thật do hệ điều hành gửi, tay cầm đóng giả ở đầu đọc, hai game khác nhau trùng tên, gói nhiều game, bốn kiểu tệp hỏng, rào không dựng được, 35 cách phá.

**Chưa kiểm được trên CI:**
- Âm thanh: máy chủ không có loa nên trình chạy không mở được đường tiếng. Chỉ biết phần này không bị rào chặn.
- Tay cầm thật: chỉ thử từ chỗ Monika nhận trạng thái nút trở đi [CHƯA KIỂM].

**Còn thiếu:** game chỉ khai báo trong `.jad`, game DoJa của Nhật và game cần bảng mã Nhật, Hàn thì chưa mở được, Monika báo rõ. Save Java chưa chuyển được giữa điện thoại và máy tính.

### 10. PR 3: vào bộ cài, Monika PC 0.1.3
- `dung-freej2me.py` đặt trình chạy vào `resources/java` và giấy phép vào `resources/giay-phep/freej2me`: link mã nguồn đúng commit, toàn văn GPLv3 kèm ASM, MIT của phần 3D, JLayer (LGPL 2.0), Apache-2.0, và `SUA-DOI.txt` sinh thẳng từ danh sách dòng đã sửa.
- `phat-hanh.py` từ chối gói thiếu trình chạy, thiếu `SUA-DOI.txt` hoặc thiếu tham số cho phép dựng rào.
- Bước chơi thử game Java nay chạy cả khi `release-pc.yml` dựng bản phát hành: rào thủng thì không có bản nháp.
- Còn chờ sếp chơi thử game thật (mục 4, dòng cuối); lỗi tìm ra sẽ sửa ở PR riêng.
