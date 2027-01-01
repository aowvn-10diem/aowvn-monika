# Hướng dẫn người chơi Aow Monika

Aow Monika là app chơi game của cộng đồng aow.vn. App **không kèm game**. Bạn tự đưa tệp game mình có vào app rồi chơi.

App có hai bản:

| | Bản GitHub | Bản Google Play |
|---|---|---|
| Tải ở đâu | Trang Releases trên GitHub | Cửa hàng Google Play |
| Tên gói | `com.aow.monika` | `com.aow.monika.play` |
| Đọc bài viết, tải game trong app | Có | Không |
| Thêm game | Chọn tệp, hoặc cho phép app tự quét cả máy | Chỉ chọn tệp (app không xin quyền đọc toàn bộ bộ nhớ) |
| Cập nhật app | App tự báo khi có bản mới | Google Play cập nhật |

Hai bản **cài cùng lúc được** trên một máy vì khác tên gói. Save của bản này không tự sang bản kia: dùng **Xuất save** rồi **Nhập save** trong menu của từng game (mục 7).

> Chữ trong ngoặc đậm là tên nút đúng như trên màn hình. Nếu bản bạn đang dùng ghi khác, làm theo chữ trên màn hình.

## 1. Cài app

### Bản GitHub
1. Mở trang [Releases của Aow Monika](https://github.com/aowvn-10diem/aowvn-monika/releases).
2. Chọn bản mới nhất **không có nhãn Pre-release** (bản ổn định). Bản có nhãn Pre-release là bản thử.
3. Tải tệp APK.
4. Mở tệp APK. Nếu Android hỏi quyền cài app từ nguồn này, bật quyền cho app đang mở tệp (Chrome, Tệp…), rồi quay lại.
5. Bấm **Cài đặt**, chờ xong rồi mở **Aow Monika**.

### Bản Google Play
Bản Google Play chưa phát hành.

Máy cần Android 8.0 trở lên.

## 2. Lần đầu mở app

- **Bản GitHub** mở ở **Trang chủ**. Thanh dưới có **Trang chủ**, **Game**, **Tìm kiếm**, **Thư viện** và **Menu**. Game bạn thêm nằm ở **Thư viện**.
- **Bản Google Play** mở thẳng **Thư viện**. Nút lưới góc trên (**Menu thư viện**) có **Cài đặt giả lập**.

Quyền app có thể hỏi:
- **Bản Google Play** không xin quyền nào lúc mở. Thêm game luôn qua cửa sổ chọn tệp, nên không cần quyền đọc bộ nhớ.
- **Bản GitHub** có thể hỏi **quyền thông báo** ngay lần mở đầu, để báo bài mới. Cho phép hay từ chối đều chơi game bình thường.
- **Bản GitHub** chỉ hỏi **quyền đọc mọi tệp** khi bạn chọn **Quét cả máy**. Từ chối vẫn thêm từng tệp được.

## 3. Thêm game

Game phải là tệp **bạn tự có**. App không tải game cho bạn ở bản Google Play.

### Chọn tệp (cả hai bản)
1. Mở **Thư viện**.
2. Bấm **+ Thêm** ở góc trên. Thư viện còn trống thì bấm **Thêm game từ máy** giữa màn hình.
3. Chọn **Thêm file từ máy**.
4. Trong cửa sổ chọn tệp của Android, chọn tệp game hoặc tệp nén (.zip, .7z; tệp .rar chỉ dùng được ở bản GitHub). Game chia nhiều phần thì chọn đủ các phần.
5. Chờ app chép và giải nén. Game hiện trong Thư viện là xong.

### Tự quét cả máy (chỉ bản GitHub)
1. Ở **Thư viện**, bấm **+ Thêm** → **Quét cả máy**.
2. Lần đầu, app hiện một hộp giải thích vì sao cần quyền: bấm **Cấp quyền**. Những lần sau, bấm **Quét cả máy** là sang thẳng trang cài đặt của Android. Ở đó bật quyền quản lý tất cả tệp cho Aow Monika, rồi quay lại app.
3. App tìm game có sẵn (Download, Zalo…) và đưa vào Thư viện. Tệp gốc không bị chép hay di chuyển.

### Tệp nén có mật khẩu
1. Trên ô game, bấm nút **⋯** (hoặc giữ lâu ô game) để mở menu game.
2. Chọn **Giải nén**, nhập **Mật khẩu** (thường ghi cuối bài đăng game), rồi bấm **Giải nén**.

### App báo "Do gỡ app rồi cài lại nên Android chặn đọc game cũ"
- Bản GitHub: bấm **Cấp quyền** trong menu game.
- Bản Google Play: bấm **Chọn lại tệp** trong menu game rồi chọn lại đúng tệp đó.

## 4. Chơi game

1. Ở **Thư viện**, bấm **Chơi** trên ô game. Game chơi gần đây hiện ở mục **Tiếp tục chơi**.
2. Lần đầu mở một hệ máy, app có thể cần chuẩn bị vài giây. Màn hình hiện từng bước đang làm.
3. Chạm vào ô game (không bấm **Chơi**) để mở **Trang game**: ảnh, mô tả, thời gian đã chơi.

### Hệ máy chơi được

| Hệ máy | Đuôi tệp | Bản GitHub | Bản Google Play |
|---|---|---|---|
| Game Java (điện thoại cũ) | .jar, .jad | Có | Có |
| RPG Maker MV/MZ, TyranoScript (game HTML5) | cả thư mục game | Có | Có |
| Game Boy Advance | .gba | Có | Chưa |
| Nintendo DS | .nds | Có | Chưa |
| PSP | .iso, .cso | Có | Chưa |
| PlayStation 1 | .cue, .pbp, .chd, .m3u | Có | Chưa |
| Flash | .swf | Có (cần mạng) | Chưa |
| Game Boy / Color, NES, SNES, Mega Drive, PC Engine, N64, 3DS, Dreamcast và hệ khác | theo hệ | Có | Chưa |
| Kirikiri, Ren'Py, RPG Maker XP/VX/Ace | cả thư mục game | Có, một số game cần app phụ | Chưa |

Ghi chú:
- Bản Google Play chỉ chơi được hệ đã có sẵn trong app. Xem trong **Cài đặt giả lập** → **Lõi giả lập**.
- Game HTML5: thêm tệp nén chứa cả thư mục game.
- Máy yếu hoặc game nặng (3DS, PSP) có thể giật. Thử **Cài đặt** → **Hiệu năng giả lập** → **Tiết kiệm**.
- Game có nhiều lõi chạy (ví dụ NDS): game lỗi hoặc giật thì vào **Cài đặt** → **Lõi giả lập** chọn lõi khác.

### Tệp .cia của 3DS (chỉ bản GitHub)
Tệp `.cia` là gói cài, không mở như game được.
1. Mở **Cài đặt** → nhóm **Nintendo 3DS**.
2. Bấm **Chọn file .cia để cài**, chọn tệp. Chờ báo cài xong.
3. Để chơi, mở bản `.3ds`, `.cci` hoặc `.cxi` của game trong Thư viện.

Không thấy nhóm **Nintendo 3DS** nghĩa là máy bạn chưa chạy được 3DS (thường là máy 32-bit).

## 5. Nút trên màn hình và tay cầm

### Trong game
- Nút **Menu** (hình lưới) mở menu game. Nút **Quay lại** của máy cũng mở menu này, để bạn không thoát nhầm.
- Menu game có: **Lưu bản tự lưu**, **Tải bản tự lưu**, **Tốc độ**, **Độ mờ phím**, **Giao diện phím**, **Tùy chọn giả lập**, **Chơi tiếp**, **Thoát game**.
- **Giao diện phím**: mở trình chỉnh tay cầm ngay trên hình game (xem mục dưới).

### Tự làm giao diện tay cầm
Mở bằng một trong hai cách: trong game vào **Menu** → **Giao diện phím**, hoặc **Cài đặt** → **Tay cầm ảo** → **Mở xưởng tay cầm** (không cần mở game).

- **Dời**: kéo nút đến chỗ mới. Màn hình game cũng dời được, bấm **Dời, đổi cỡ màn hình game** rồi kéo.
- **To, nhỏ**: chụm hai ngón, kéo chấm cam ở góc, hoặc dùng thanh **Cỡ**.
- **Đổi màu, đổi ảnh**: chạm vào nút rồi chọn màu hoặc **Chọn ảnh**. Mục **Nền** đổi ảnh hoặc màu phía sau.
- Làm sai thì bấm **Hoàn tác**. Bấm **Xong** để lưu, bấm **X** để bỏ hết thay đổi. **Trả lại bố cục gốc** đưa nút và màn hình về như lúc mới cài.
- Mỗi hệ máy có vị trí riêng, màn dọc và màn ngang cũng riêng.

**Nhờ AI vẽ** (Gemini, ChatGPT hoặc app vẽ ảnh khác):
1. Vào mục **AI vẽ**, chọn **Bộ nút** hoặc **Ảnh nền**, ghi phong cách bạn thích, ví dụ "rồng lửa đỏ đen, viền vàng".
2. Bấm **Gửi sang app AI**. App gửi ảnh mẫu kèm câu lệnh. Nếu app AI không hiện câu lệnh thì bạn dán vào, app đã chép sẵn.
3. Lưu ảnh AI vẽ về máy, quay lại chọn ảnh đó. App tự tách nền, cắt từng nút và ghi chữ A, B, X, Y.

AI vẽ thiếu hoặc lệch nút nào thì app báo tên nút đó. Bạn bảo AI vẽ lại, hoặc chọn ảnh riêng cho nút đó.

**Gói giao diện**: mục **Gói** có sẵn 4 gói. **Chia sẻ gói** gửi giao diện của bạn cho bạn bè thành một tệp `.monikaskin`; người nhận bấm **Nhập gói**.

Giới hạn hiện nay: hai màn hình của NDS và 3DS dời chung một khung. Game RPG Maker XP, VX, Ace chỉ đổi được nút. Game Java lấy hình, màu nút và nền của gói; muốn dời phím thì dùng mục sửa bố cục phím trong menu game Java. Nền chỉ hiện ở game Java khi bạn đã bấm **Dùng cho mọi hệ máy**.

### Cài đặt chung
- **Cài đặt** → **Tay cầm ảo**: rung khi bấm, hiệu ứng lún, cỡ nút, độ mờ.
- **Cài đặt** → **Màn hình**: bố cục, tỉ lệ và khoảng cách hai màn hình NDS.

### Tay cầm thật (Bluetooth hoặc cắm dây)
1. Kết nối tay cầm với máy như bình thường trong cài đặt Android.
2. Mở game. Nút trên màn hình tự ẩn khi có tay cầm, tự hiện lại khi rút ra.
3. Phím hướng, nút, núm xoay analog và nút L/R đều dùng được trong game.

## 6. Ghép bản Việt hóa

Bạn cần **ROM gốc đúng bản** mà bản Việt hóa yêu cầu. App không cung cấp ROM.

### Cách 1: tệp vá IPS, BPS hoặc UPS
1. Thêm ROM gốc vào **Thư viện** (mục 3).
2. Mở menu game (nút **⋯** hoặc giữ lâu ô game).
3. Chọn **Vá Việt hóa (IPS/BPS/UPS)**.
4. Chọn tệp vá (.ips, .bps hoặc .ups).
5. App tạo game mới tên **"<tên game> (Việt hóa)"** trong Thư viện. ROM gốc giữ nguyên.

Mục này chỉ hiện với game máy cầm tay/máy nhà (GBA, NDS, SNES…), không hiện với game Java hay HTML5. ROM lớn hơn 256 MB không vá trong app được.

### Cách 2: gói .monikapatch
1. Mở trình quản lý tệp của máy (Tệp, Files…), tìm tệp `.monikapatch`.
2. Chạm vào tệp, chọn mở bằng **Aow Monika**.
3. App hiện màn **Ghép bản Việt hóa** và tự tìm ROM đúng bản trong máy.
   - Thấy ROM: bấm **Ghép ngay**, chờ tới **Xong rồi**.
   - Có nhiều ROM khớp: chọn một tệp.
   - Không thấy ROM (**Cần ROM gốc đúng bản**): màn hình ghi mã của ROM cần có. Bấm **Chọn thư mục để quét** và chọn thư mục chứa ROM, hoặc chép ROM vào máy rồi bấm **Quét lại**.
4. Bản Việt hóa thành game mới trong Thư viện. ROM gốc giữ nguyên.

Nếu báo **Chưa ghép được**: thường do ROM không đúng bản. Kiểm tra lại nguồn ROM.

## 7. Sao lưu và chuyển save

Save (tiến trình chơi) nằm trong app. **Gỡ app là mất save**, nên sao lưu trước khi gỡ hoặc đổi máy. Mỗi loại game sao lưu một cách khác nhau:

| Loại game | Cách sao lưu |
|---|---|
| Game Java, GBA, NDS, PSP, PS1, 3DS | **Xuất save** trong menu của từng game, hoặc tệp .zip trong **Cài đặt** |
| Game HTML5 (RPG Maker MV/MZ, TyranoScript…), Flash, Ren'Py | Tệp .zip trong **Cài đặt** |
| Máy chơi game khác (Game Boy, NES, SNES, Mega Drive…) | Tệp .zip trong **Cài đặt** |
| RPG Maker 2000/2003, XP/VX/Ace, Kirikiri | Chưa sao lưu được: save nằm trong thư mục game, đừng xóa thư mục đó |

### Xuất save của từng game
1. Thoát hẳn màn chơi.
2. Ở **Thư viện**, mở menu game (nút **⋯** hoặc giữ lâu ô game).
3. Bấm **Xuất save**, chọn chỗ lưu. Nên lưu lên Google Drive hoặc gửi qua Zalo cho chính mình.

Không thấy nút **Xuất save** trong menu nghĩa là hệ máy đó chưa chuyển save được theo cách này.

### Nhập save của từng game
1. Thêm game đó vào **Thư viện** (mục 3). Game Java phải mở chơi một lần rồi mới nhập save được.
2. Mở menu game, bấm **Nhập save**, chọn tệp đã xuất.
3. Mở game là thấy tiến trình cũ. Save đang có được app sao lưu trước khi ghi đè.

Muốn chuyển save giữa bản GitHub và bản Google Play, hoặc sang máy khác, cũng dùng **Xuất save** và **Nhập save** của từng game như trên.

### Tệp .zip trong Cài đặt
Mở **Cài đặt** (bản GitHub: **Menu** → **Cài đặt**; bản Google Play: **Menu thư viện** → **Cài đặt giả lập**), nhóm **Save game** có **Xuất save ra file .zip** và **Nhập save từ file .zip**. Một tệp .zip gồm save của mọi game trong app, trừ RPG Maker 2000/2003, XP/VX/Ace và Kirikiri. Save game Java chỉ vào được tệp khi Aow Monika đã được phép truy cập tệp; sau khi xuất, app báo nếu có loại save nào chưa vào được tệp.

Nhập tệp .zip: thoát hẳn game đang chơi (cả game Java) rồi bấm **Nhập save từ file .zip**. Save đang có được app sao lưu trước khi ghi đè. Tệp .zip không dùng để chuyển save giữa bản GitHub và bản Google Play; muốn chuyển thì dùng **Xuất save** của từng game như trên.

Ghi chú:
- Khi **Xóa game**, app chép cả thư mục game vào bản sao lưu trước rồi mới xóa. Save vẫn được giữ.
- Trong game, **Lưu bản tự lưu** chỉ lưu nhanh trên máy này, không thay cho việc xuất save.

## 8. Khi gặp lỗi

| Bạn thấy | Làm gì |
|---|---|
| Không thấy game sau khi thêm | Bấm **Menu thư viện** → **Tải lại danh sách**. Vẫn không có thì thêm lại bằng **Thêm file từ máy** và chọn đúng tệp game (không phải tệp hướng dẫn). |
| Tệp nén không giải được | Chọn đủ các phần. Có mật khẩu thì dùng **Giải nén** trong menu game. Tệp .rar chỉ mở được ở bản GitHub. |
| App báo chưa nhận ra loại game | Giải nén gói game và chọn đúng tệp game. Xem đuôi tệp ở bảng mục 4. |
| Game giật, chậm | **Cài đặt** → **Hiệu năng giả lập** → **Tiết kiệm**. Đóng bớt app khác. |
| Game đen màn hoặc văng | Thử lõi khác ở **Cài đặt** → **Lõi giả lập**. |
| Hiện bảng **Game vừa dừng đột ngột** | Bấm **Gửi báo lỗi** để gửi cho nhóm, hoặc **Bỏ qua**. Bảng thường gợi ý cách thử (đổi lõi, đóng app nền). |
| Bản GitHub báo không tải được, cần mạng | Kiểm tra Wi-Fi/4G rồi mở lại game. Lần đầu mở một hệ máy, bản GitHub cần tải phần chạy game. |
| Ghép Việt hóa báo **Chưa ghép được** | ROM chưa đúng bản. Xem mục 6. |

## 9. Gửi báo lỗi và góp ý

### Gửi nhật ký lỗi
1. Mở **Cài đặt** → **Nhật ký lỗi** → **Mở nhật ký lỗi**.
2. Chọn lỗi muốn gửi, bấm **Gửi báo lỗi**. Không có mạng thì bấm **Sao chép** rồi dán gửi cho nhóm sau.

Nhật ký chỉ có thông tin về máy và lỗi, không có tài khoản hay đường dẫn tệp riêng của bạn. Bản Google Play **không tự gửi**, chỉ gửi khi bạn bấm. Bản GitHub có thể tự gửi khi game sập; tắt trong **Cài đặt**.

### Báo lỗi một game
Khi app hiện màn chuẩn bị game và có mục **Báo lỗi game này**:
1. Chọn loại lỗi: **Không lên hình**, **Không có tiếng**, **Phím không hoạt động**, **Game bị treo** hoặc **Lỗi khác**.
2. Ghi thêm ở **Mô tả thêm (tùy chọn)** nếu muốn, chọn **Kèm ảnh game** nếu có.
3. Bấm **Gửi báo lỗi**. Thấy **Đã gửi báo lỗi. Cảm ơn bạn!** là xong.

### Góp ý
- Mở góp ý trên trang [Issues của dự án](https://github.com/aowvn-10diem/aowvn-monika/issues) (cần tài khoản GitHub).
- Bản GitHub: **Menu** có lối vào nhóm Facebook, Discord và web aow.vn.
