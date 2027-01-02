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

### 10. RAM và lúc mở (0.2.2)

Cách đo như mục 9, thêm kiểu `Mở app` (300 game có ảnh bìa nằm sẵn trên đĩa) và `Mở game` (lõi thật, game thử của dự án). Mỗi ô là **0.2.0 → 0.2.2**. Lượt đo: Actions 53274159288.

**RAM**

|Số đo|0.2.0 → 0.2.2|Đổi|
|---|---|---|
| RAM của Monika và trình chạy game, lúc chơi GBA (MB) | 413 → 111 | −73% |
| Như trên, theo cột Memory của Task Manager (MB) | 314 → 68 | −78% |
| RAM lúc chơi game Java, cả hai tiến trình (MB) | 625 → 172 | −73% |
| RAM ở trang chủ (MB) | 297 → 105 | −65% |
| Như trên, theo Task Manager (MB) | 217 → 58 | −73% |
| RAM ở Thư viện sau khi cuộn hết 300 game (MB) | 843 → 158 | −81% |
| Như trên, theo Task Manager (MB) | 639 → 111 | −83% |

**Tốc độ**

|Số đo|0.2.0 → 0.2.2|Nhanh hoặc nhẹ gấp|
|---|---|---|
| Mở app tới lúc thấy trang chủ (ms) | 3393 → 975 | 3,5 lần |
| Mở app tới lúc thấy cửa sổ (ms) | 2490 → 836 | 3,0 lần |
| CPU để mở app (ms) | 5875 → 2086 | 2,8 lần |
| Bấm phím tới lúc hình đổi, GBA (ms) | 100,8 → 36,4 | 2,8 lần |
| Bấm phím tới lúc hình đổi, game Java (ms) | 66,8 → 45,7 | 1,5 lần |
| CPU của Monika và trình chạy lúc chơi GBA (% một nhân) | 126,5 → 58,9 | 2,1 lần |
| CPU lúc chơi game Java (% một nhân) | 72,4 → 35,1 | 2,1 lần |
| Mở Thư viện (ms) | 400 → 249 | 1,6 lần |
| CPU để cuộn hết 300 game (ms) | 13297 → 8359 | 1,6 lần |

**Mở game (ms)**

|Game|Lần đầu|Mở lại|
|---|---|---|
| GBA | 147 → 108 | 118 → 73 |
| GBA 32 MB trong .zip | 400 → 157 | 320 → 171 |
| Nintendo DS | 250 → 145 | 187 → 151 |
| Nintendo DS trong .zip | 224 → 154 | 191 → 150 |
| Nintendo DS 256 MB | 574 → 507 | 438 → 431 |
| Nintendo DS 256 MB trong .zip | 1733 → 593 | 1656 → 411 |
| Game Boy | 201 → 128 | 144 → 126 |
| NES | 165 → 89 | 156 → 88 |
| PC Engine | 143 → 117 | 102 → 77 |
| Atari 2600 | 176 → 105 | 114 → 87 |
| Atari 7800 | 149 → 102 | 109 → 47 |
| WonderSwan | 164 → 93 | 83 → 64 |
| Neo Geo Pocket | 188 → 97 | 91 → 75 |
| Atari Lynx | 156 → 102 | 79 → 74 |
| PS1 | 189 → 102 | 128 → 59 |
| PS1 600 MB | 200 → 321 | 113 → 74 |
| PS1 600 MB trong .zip | 3044 → 1815 | 2904 → 65 |
| Dreamcast | 330 → 291 | 271 → 224 |
| Dreamcast 1 GB | 348 → 274 | 269 → 230 |
| Java | 1049 → 396 | 762 → 371 |

PS1 600 MB: hai lần đo lần đầu ra 546 và 96 ms, lần chậm là lần chạy đầu tiên trên máy vừa chép app vào.

**Mã nguồn**

|Chỉ số|0.2.0 → 0.2.2|
|---|---|
| Cảnh báo của bộ phân tích C (`gcc -fanalyzer`) ở khung chơi | 6 → 0 |
| Hàm quá dài hoặc quá rắc rối (trên 60 dòng hoặc trên 15 nhánh) | 20 → 8 |
| Phần mã khung chơi có bài kiểm chạy qua | 68,7% → 83,1% |
| Số bài kiểm tự động, Kotlin và Python | 124 → 159 |
| Cảnh báo của detekt (bỏ luật về số, độ dài dòng, tên hàm) | 111 → 105 |
| Đoạn mã lặp từ 50 từ trở lên | 5 → 5 |

"Mở game" tính từ lúc bấm Chơi tới hình đầu tiên trên màn, sau khi trang của game đã mở được một giây.

**Đã chốt.**

| Việc | Cách làm |
|---|---|
| Lớp Java | Đọc từ kho dựng sẵn (CDS) thay vì nạp và dịch từng lớp. JDK 21 ghi vào kho đường dẫn tuyệt đối và giờ sửa của từng `.jar`, nên kho phải dựng trên máy người dùng: bộ cài gọi `MonikaGame.exe --ghi-kho`, bản `.zip` thì app tự dựng sau 20 giây. Gói chỉ mang danh sách lớp |
| Trang nhớ của kho | `ArchiveRelocationMode=0`: các trang đọc thẳng từ tệp, không bị chép thành bộ nhớ riêng, bớt khoảng 45 MB |
| Cỡ gói | ProGuard bỏ phần thư viện không dùng, không đổi tên lớp |
| Máy Java | Chỉ dịch mã một bước (C1), heap nhỏ. SHA-1 của game lớn thì gọi Windows |
| Ảnh bìa | Giải mã đúng cỡ ô, tổng tối đa 24 MB, vào game thì bỏ hết |
| Tệp game trong RAM | `khung.c` trỏ thẳng vào tệp và trả lại sau khi lõi đã chép, trừ khi lõi xin giữ |
| Game trong `.zip` | Giải nén từ lúc mở trang game, giữ bản đã giải nén tới 2 GB hoặc một phần tư chỗ trống của ổ đĩa |
| Game Java | Mở sẵn tiến trình từ lúc mở trang game, dựng rào và nạp game xong thì đứng chờ. Rời trang thì tắt |
| Máy vẽ bằng CPU | Bỏ tranh động trong cửa sổ và đoạn chuyển mờ giữa các trang |

**Đã thử, không dùng.**

| Cách | Kết quả |
|---|---|
| Đóng gói luôn kho lớp | Ra thư mục khác là máy Java từ chối |
| Bỏ chú thích của Kotlin và bảng tên biến khỏi các `.jar` | Bớt thêm 5 MB, đổi lại một công cụ riêng dựa vào phần nội bộ của JDK |
| Thư viện giải nén nhanh hơn (libdeflate) | Nhanh gần gấp đôi, nhưng đĩa nén 600 MB vẫn hơn 1 giây, mà thêm một phần mã máy phải theo dõi |
| Giải nén song song | Một tệp trong `.zip` là một dòng nén liền, không chia ra được |
| Bắt Windows dọn bộ nhớ của app | Số trong Task Manager đẹp hơn nhưng app phải đọc lại ngay sau đó, không phải nhẹ thật |

**Chưa tới.** RAM lúc chơi GBA giảm khoảng ba phần tư chứ chưa tới 80%: phần còn lại là kho lớp 53 MB, heap 17 MB và mã đã dịch 10 MB của máy Java. Mục 11 làm nốt phần này.

### 11. Bỏ máy Java khỏi giao diện (0.3.0)

`MonikaPC.exe` là bản dịch thẳng của đúng mã Kotlin hiện có, bằng GraalVM native-image (bản Community, GPLv2 kèm ngoại lệ Classpath). Máy Java còn lại trong gói chỉ để `MonikaGame.exe` chạy game Java cho điện thoại, và chỉ bật khi mở loại game đó.

**So các đường.**

| Đường | Kết quả | Chọn |
|---|---|---|
| Dịch thẳng app hiện có (GraalVM native-image) | Làm thật, số đo bên dưới. Giữ trọn mã, save và cài đặt | Có |
| Nucleus 3 (Compose trên cửa sổ không AWT, vẫn dịch bằng GraalVM) | Phải lên Compose 1.13, Kotlin 2.4 và Gradle 9, mà phiên bản thư viện dùng chung với Android. Bớt được phần AWT, khoảng 7 MB mã | Để sau |
| Compose trên Kotlin/Native (SDL3) | Còn thử nghiệm, không có `java.*` nên phải viết lại toàn bộ phần dữ liệu và mã dùng chung với Android | Không |
| Tắt giao diện lúc đang chơi | Không giúp gì ở trang chủ và Thư viện, mà thoát game phải mở lại app | Không |

**Số đo.** Cùng máy Windows của GitHub, cách đo như mục 10; mỗi ô là **0.2.0 → 0.3.0**. "RAM đã xin" là phần Windows phải giữ chỗ cho app; "Task Manager" là cột Memory, tức phần thật sự nằm trong RAM.

| Màn | RAM đã xin (MB) | Đổi | Task Manager (MB) | Đổi |
|---|---|---|---|---|
| Trang chủ | 297 → 79 | −73% | 217 → 27 | −88% |
| Thư viện, mới mở | 298 → 85 | −72% | 231 → 30 | −87% |
| Thư viện, cuộn hết 300 game | 774 → 112 | −86% | 608 → 59 | −90% |
| Chơi GBA, cả hai tiến trình | 408 → 82 | −80% | 297 → 29 | −90% |
| Chơi game Java, cả hai tiến trình | 629 → 135 | −79% | 407 → 63 | −85% |

Trong phần đã xin có khoảng 40 MB là vùng dữ liệu đóng sẵn trong tệp `.exe`, phần lớn không bao giờ được đụng tới nên không chiếm RAM thật. Vì vậy trang chủ mới giảm 73% nếu tính theo cột này.

| Số đo | 0.2.0 → 0.3.0 | Nhanh hoặc nhẹ gấp |
|---|---|---|
| Mở app tới trang chủ (ms) | 3479 → 281 | 12,4 |
| CPU để mở app (ms) | 6078 → 563 | 10,8 |
| Mở Thư viện (ms) | 487 → 169 | 2,9 |
| CPU để cuộn hết 300 game (ms) | 13964 → 6755 | 2,1 |
| Mở game GBA (ms) | 242 → 113 | 2,1 |
| Mở game Java (ms) | 963 → 346 | 2,8 |
| Bấm phím tới hình, GBA (ms) | 86 → 39 | 2,2 |
| CPU lúc chơi GBA (% một nhân) | 95 → 32 | 3,0 |

Mở game tới khi có hình, tính bằng ms, kể cả chờ Monika (0.2.0 → 0.3.0, lần đầu): GBC 200 → 147, NES 163 → 116, PC Engine 162 → 36, Atari 2600 179 → 76, Atari 7800 185 → 46, WonderSwan 179 → 35, Neo Geo Pocket 156 → 47, Lynx 162 → 68, GBA 158 → 99, GBA lớn nén 383 → 186, NDS 276 → 181, NDS lớn 583 → 467, NDS lớn nén 1850 → 548, PS1 222 → 88, PS1 600 MB nén 4554 → 3163 (từ lần hai 69), Dreamcast 506 → 291, game Java 1364 → 452. Riêng đĩa PS1 nén chưa dưới 1 giây ở lần đầu khi bấm Chơi ngay; đứng ở trang game vài giây trước khi bấm thì đĩa đã được giải nén sẵn.


**Cách làm.**

| Việc | Cách làm |
|---|---|
| Dịch | `dich-thang/dich.py dich <gói>`, chạy sau `tao-lop.py`. Thay `MonikaPC.exe`, đặt thư viện `.dll` cạnh nó, bỏ các `.jar` mà game Java không cần |
| Thứ được gọi bằng tên | native-image chỉ giữ những gì nó thấy có người gọi. Mã Java gọi bằng tên thì khai ở `dich-thang/khai/`, ghi lại bằng `dich.py ghi-nhan`. Mã C gọi thì `QuetDll.java` tự tìm trong các tệp `.dll` mỗi lần dựng |
| Lỗi chỉ lộ lúc chạy | Thiếu một mục khai thì app vẫn dịch được, chỉ hỏng khi người chơi bấm tới. Vì vậy `dich.py thu` dùng app như người chơi (chuột lăn, gõ, chép dán, hộp chọn thư mục, phóng to, chơi, đóng giữa lúc chơi), và cả bộ kiểm cũ cũng chạy trên tệp `.exe` này. **Thêm chức năng dùng lớp mới của Java thì thêm bước vào `di_vong`.** |
| Hộp chọn tệp, hộp hỏi | Gọi thẳng Windows (`Dialogs.kt`), vì bản của Java cần Swing |
| Ảnh, biểu tượng | `Pictures.kt` thay `painterResource` |
| Lỗi không ai đỡ | Ghi `nhat-ky/loi-app.txt`, báo bằng tiếng Việt rồi đóng |
| Game Java (0.3.0; từ 0.4.0 xem mục 12) | Máy Java 21 như cũ, vì rào an toàn cần SecurityManager mà bản mới hơn đã bỏ. Bớt phần bộ nhớ xin sẵn |

**Giữ lại vì nơi khác cần.** `app/MonikaPC.cfg` (chỉ còn số phiên bản) và `chao.png`: `scripts/build-pack.py` coi gói thiếu hai tệp này là gói hỏng.

### 12. Game Java bằng nano_j2me (0.4.0)

Sếp chốt ngày 02/01/2027: chạy song song hai trình. Mặc định là nano_j2me; máy Java (FreeJ2ME-Plus) giữ cho game mà nano_j2me chạy chưa đúng.

**Vì sao không bỏ hẳn máy Java.** Mới thử được với 113 game mã nguồn mở: hai bên vào game như nhau. Game thương mại và game Việt hóa thật thì [CHƯA KIỂM].

**Số đo, 0.3.0 → 0.4.0.** Đo trên cùng một máy ảo Windows, hai bản chạy xen kẽ, game thử của dự án.

| Lúc chơi game Java | Trước → sau |
|---|---|
| Từ lúc bấm Chơi tới hình đầu tiên, lần đầu (ms) | 595 → 52 |
| Như trên, mở lại (ms) | 378 → 33 |
| RAM cả hai tiến trình, cột Memory của Task Manager (MB) | 60 → 30 |
| RAM đã xin, cả hai tiến trình (MB) | 131 → 118 |
| CPU của Monika (% một nhân) | 30 → 29 |
| Bấm phím tới hình (ms) | 46 → 51 |
| Hai hình cách nhau, chậm nhất trong 99% số hình (ms); đều thì là 33 | 38 → 34 |
| Lần khựng lâu nhất (ms) | 383 tới 850 → 34 tới 49 |

RAM đã xin giảm ít vì nano_j2me xin trước trọn 32 MB cho game dù chưa dùng. Bấm phím chậm hơn 5 ms vì lõi chạy theo nhịp 60 lượt mỗi giây, còn máy Java vẽ lúc nào cũng được. Trang chủ, Thư viện và game GBA không đổi.

**Cách làm.**

| Việc | Cách làm |
|---|---|
| Lõi | `dong-goi/dung-nano.py` dựng từ đúng commit đã ghim, không dùng tệp dựng sẵn. Chỗ sửa ghi ở `SUA` trong tệp đó và phát kèm thành `SUA-DOI.txt`. Không bật phần mạng; dựng xong kiểm lõi chỉ cần `kernel32` và `msvcrt` |
| Chạy | Là một lõi libretro nên chạy luôn trong `monika-khung` như các hệ khác. Phím điện thoại đi bằng lệnh `K`, tay cầm vẫn do Monika đọc |
| Hàng rào | Lời dặn `rao=<thư mục save>`: tiến trình tự hạ xuống mức tin cậy thấp của Windows trước khi nạp game, nên chỉ ghi được vào thư mục save của đúng game đó, và không mở được chương trình con. Không dựng được rào thì không chạy, chuyển sang máy Java. Game vẫn đọc được tệp trên máy, nhưng không có mạng để gửi đi |
| Chọn trình | `JavaEngine.kt`. Nhớ theo từng game bằng tệp `dung-may-java.txt` trong thư mục save của game. Nút đổi ở trang game |
| Tự quay về | Lõi không nhận game, hoặc game hỏng trong 15 giây đầu: đổi sang máy Java, mở lại ngay và nhớ từ đó. Hỏng muộn hơn thì báo và chỉ chỗ đổi |
| Save | `JavaSaves.kt` chuyển hai chiều, bên nào mới hơn thì theo bên đó. Save của trình kia không bị đụng; bản bị thay cất vào `save-cu`. Kho không đọc được thì game ở lại máy Java |
| Chữ | Arial của Windows, phông mà máy Java vẫn dùng. Để mặc định thì nano_j2me lấy phông Trung: nặng thêm 38 MB và mất chữ Việt |
| Màu | Vẽ 32 bit màu như máy Java; mặc định của lõi là 16 bit, chuyển màu bị thành vệt |
| Đồng hồ | Trên Windows bản gốc đo giờ bằng `GetTickCount64`, chỉ nhích 15,6 ms một lần, nên bốn lần mỗi giây game bị lệch một lượt. Đổi sang `QueryPerformanceCounter`: số hình ra lệch 3 lượt từ 20 trong 212 còn 0 |
| Độ trễ phím | Bản gốc hay đưa ra hình của lượt trước. Sửa để chờ game vẽ xong ngay trong lượt (nhiều nhất 4 ms, game ngủ thì thôi): từ 35 còn 13 tới 16 ms, tính tới lúc `monika-khung` có hình |
| Bộ nhớ, nhịp hình | 32 MB cho game, tối đa 60 hình mỗi giây. Cỡ màn lấy từ `J2meScreenDetector` như trước |

**Kiểm.** `test-khung.py` cho lõi giả phá rào, có và không có rào. `kiem-java.py` chơi game thử bằng cả hai trình, đổi qua lại và xem save có theo sang. `JavaSavesTest.kt` kiểm từng byte của hai kiểu save.

**Chưa kiểm.** [CHƯA KIỂM] tiếng nghe bằng tai (máy thử không có loa), game thương mại, game cần hơn 32 MB. Game ghi tệp riêng qua FileConnection thì tệp đó không theo sang khi đổi trình; chỉ save RMS theo sang.

### 13. Không bao giờ đè mất save (0.4.0)

**Lỗi cũ.** Tệp save đang bị chương trình khác giữ thì `monika-khung` coi như chưa có save: game mở với save trống, rồi lượt ghi sau đè lên save thật ngay khi tệp được nhả. Lỗi có ở mọi bản chơi trong khung, 0.2.0 tới 0.3.0. nano_j2me gốc cũng vậy, lại còn xóa trắng tệp cũ trước khi ghi.

**Luật mới:** chưa đọc được save cũ thì không mở game, và không bao giờ đè lên phần mình chưa đọc.

| Lúc | Cách làm |
|---|---|
| Trước khi mở game | Monika thử mở từng tệp save, chờ tới 2 giây. Vẫn bị giữ thì không mở game, báo tên tệp, chỗ chứa và việc cần làm (`SaveHeldException`). Áp dụng cho cả ba đường: chơi trong khung, RetroArch rời, game Java hai trình |
| Nạp save | `monika-khung` chờ thêm 2 giây; không đọc được thì thoát với mã 7 |
| Đang chơi | Mỗi giây xem một lần, chỉ ghi khi game đã ghi xong (nội dung đứng yên một giây). Ghi hỏng thì báo và thử lại sau 10 giây |
| Ghi | Ra tệp tạm, ép xuống tận đĩa, rồi mới thay tệp cũ |
| Tệp cũ dài hơn vùng nhớ của game | Cất bản gốc thành `.giu-lai` trước khi ghi |
| Thoát | Thử lại tới 3 giây. Vẫn không được thì để bản mới ở `<tệp save>.chua-ghi` và báo; lần mở sau tự nhận lại, bản cũ cất thành `.giu-lai` |
| nano_j2me | Ghi ra tệp bên cạnh rồi mới thay tệp cũ; tệp đang bị giữ thì chờ tới 2 giây. Chỗ sửa nằm trong `SUA` của `dung-nano.py` |
| Sổ `chu-save.json` | Giữ thêm bản trước đó. Hỏng cả hai thì lập sổ mới và nhận lại thư mục save riêng của từng game, không chặn mở game |

**Kiểm.** `test-khung.py` giữ tệp save bằng một tiến trình khác, trên Windows là `CreateFileW` không cho ai dùng chung; các bài này hỏng với mã cũ và đạt với mã mới. `kiem-khung-choi.py` mở Monika thật trên Windows trong lúc save GBA và save game Java bị giữ: không mở game, save còn nguyên từng byte.

### 14. Chạy trước: bớt độ trễ nằm trong chính game (0.4.0)

Game đọc nút ở lượt này nhưng thường một tới vài lượt sau hình mới đổi; máy thật cũng vậy. Phần trễ này không bớt được bằng cách vẽ nhanh hơn, nên `monika-khung` quay lại quá khứ: khi nút đổi, nạp trạng thái của N lượt trước, chạy lại N lượt đó với nút mới mà không đưa hình và tiếng ra, rồi chạy tiếp. Mã ở `khung/chay-truoc.h`.

**Đã xem cách làm của RetroArch** (run-ahead và preemptive frames). Mình theo cách thứ hai vì nút không đổi thì gần như không tốn thêm gì. Khác ở hai chỗ:

| Chỗ khác | RetroArch | Monika |
|---|---|---|
| Chọn N | Người chơi tự dò cho từng game | Mỗi lần nút đổi, chạy thử với nút cũ và nút mới từ cùng một trạng thái, xem hình khác nhau từ lượt nào. Nhảy, đi, mở menu đáp khác nhau thì N cũng khác, nên không bỏ qua hình nào |
| Save của game | Mình chưa đối chiếu | Vùng save được cất và trả lại cùng trạng thái, vì nhiều lõi không để nó trong trạng thái. Thiếu bước này thì lượt chạy thử ghi vào save thật |

**Tự tắt** khi: trạng thái cộng vùng save quá 2 MB (NDS, PS1, Dreamcast), lõi không quay lại được y như cũ (kiểm ở lượt 30, 300 và 1500), máy không kịp, game Java (có luồng riêng), hoặc người chơi tắt ở Cài đặt. Nhật ký lần chơi ghi đã bớt bao nhiêu lượt, hoặc vì sao tắt.

**Số đo.** Lõi thật của RetroArch 1.22.2, máy ảo Linux, 29 game mã nguồn mở, bấm nút ngẫu nhiên 25 giây mỗi game:

| | GB, GBC (27 game) | GBA |
|---|---|---|
| Mỗi lần bấm bớt được | 1,0 tới 2,9 lượt, tức 17 tới 48 ms | 1,0 lượt, 17 ms |
| Chép trạng thái mỗi lượt | 0,01 ms | 0,23 ms |
| Tiếng có tiếng nổ lách tách không (bước nhảy lớn mỗi triệu mẫu, tắt và bật) | như nhau | như nhau |

**Chưa kiểm.** [CHƯA KIỂM] game thương mại và cảm giác tay trên máy thật.

### 15. Mở game lớn trong tệp .zip (0.4.0)

Lần đầu mở đĩa PS1 600 MB nằm trong .zip mất hơn 3 giây, gần hết là giải nén. Giờ một tiến trình nhỏ (`khung/giai-nen.c`, dựng bằng `dung-giai-nen.py`) làm việc đó bằng libdeflate (MIT, ghim commit): tệp nén và tệp ra đều ánh xạ thẳng vào bộ nhớ, đĩa nhiều tệp thì giải nhiều tệp cùng lúc.

| Đĩa 600 MB trong .zip, máy ảo Linux 2,1 GHz | Máy Java → libdeflate |
|---|---|
| Thời gian giải nén (ms) | 3.350 → 1.780 |

**An toàn.** Monika đưa sẵn thứ tự, cỡ và mã kiểm của từng mục; tiến trình kiểm lại với mục lục và với ruột vừa giải ra, sai là thoát. Nó hỏng, thiếu, hay gặp kiểu nén lạ thì Monika giải nén bằng cách cũ. Game dưới 8 MB vẫn làm bằng cách cũ vì mở thêm tiến trình còn lâu hơn.

**Đã thử mà không dùng được:** vừa giải nén vừa chơi. Lõi PS1 đang ghim không đọc đĩa qua lớp tệp của libretro, nên không có cách nào bảo nó chờ phần chưa giải xong. Muốn làm thì phải tự dựng lõi PS1.
