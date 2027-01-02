# Tạo gói bản Việt hóa

Cần có: tệp bản vá (nên dùng **BPS**, vì tự kiểm được đúng game) và tệp game gốc chưa vá. Gói không chứa game.

**Cách nhanh nhất (dành cho chủ dự án):** mở `https://monika.aow.vn/ghep/tao-trang.html`, chọn game gốc và bản vá (hoặc game đã Việt hóa), bấm **Tạo trang**. Lượt chạy **Tạo trang ghép** tự dựng APK và bản Windows, đẩy lên Pixeldrain rồi đăng trang `ghep/tai.html?goi=<tên>`. Lần đầu trang hỏi khóa GitHub (kho `aowvn-monika`, quyền Contents và Actions: Read and write). Tệp game không rời máy; chỉ có game đã Việt hóa mà thiếu game gốc thì không tách được bản vá. Trang nhận game tới 20 GB và bản vá tới 256 MB (trần của app). Game hơn 256 MB được tách thành bản vá **xdelta**, app Monika và Monika PC bản hiện có đều ghép được; bản vá BPS, IPS, UPS cho game cỡ này thì không, hãy chọn game đã Việt hóa thay cho bản vá. Gói hơn 40 MB nằm trên Pixeldrain thay vì trên trang, nên người chơi ghép bằng app chứ không ghép trên trình duyệt. Các mục dưới là cách làm tay.

Có hai loại gói:

| Loại | Người chơi làm gì | Cần gì thêm |
|---|---|---|
| Tệp `.monikapatch` | Mở bằng app Monika, hoặc ở monika.aow.vn/ghep/ | Không |
| Monika Pack (APK) | Cài APK, mở app là vào thẳng màn cài Việt hóa | Một đường dẫn https tải được tệp bản vá |

## A. Gói `.monikapatch`
1. Mở `https://monika.aow.vn/ghep/tao-goi.html`.
2. Chọn tệp bản vá, rồi chọn tệp game gốc.
3. Nhập tên game, kiểm lại hệ máy, nhập phiên bản Việt hóa (ví dụ `1.0`).
4. Bấm **Tạo gói**, rồi **Tải gói .monikapatch**.
5. Thử mở gói ở monika.aow.vn/ghep/ hoặc trong app trước khi chia sẻ.

## B. Monika Pack
1. Để tệp bản vá ở chỗ tải thẳng được bằng https. Lượt chạy tải tệp về, kiểm mã rồi **nhét luôn vào APK**, nên người chơi không cần mạng và không thấy link.
   - Bản app chính thức có tính năng này: dùng link bất kỳ, kể cả Pixeldrain.
   - Bản app cũ hơn: chỉ Release công khai của `aowvn-10diem` trên GitHub hoặc `aow.vn`. Lượt chạy sẽ báo nếu cần.
   - Google Drive không dùng được (link không tải thẳng).
2. Ở trang tạo gói, làm như mục A, dán đường dẫn đó vào ô **Đường dẫn tải tệp bản vá** và chọn **Bản nước của game gốc**.
3. Bấm **Tạo gói**, rồi **Sao chép nội dung Pack**.
   Trang tạo gói còn báo đường dẫn không hợp lệ (ví dụ Pixeldrain) thì dán đường dẫn `https://aow.vn/tam` vào ô đó, rồi thay `patchUrl` trong nội dung đã sao chép bằng đường dẫn thật.
4. Trên GitHub, vào kho `aowvn-monika` → **Actions** → **Tạo Monika Pack** → **Run workflow** (nhánh `main`), dán vào ô rồi chạy.
5. Lượt chạy xanh thì tải ở cuối trang:
   - `monika-pack`: APK cho Android và mã SHA-256.
   - `monika-pack-pc`: tệp `.zip` cho Windows, trong đó có thư mục `MonikaPC`.
6. Cài thử APK lên máy, giải nén bản Windows rồi chạy `MonikaPC.exe`; ghép thử và chơi thử cả hai, rồi mới gửi cho người chơi.

Lượt chạy đỏ thì dòng lỗi đầu tiên nói rõ lý do, thường là đường dẫn sai hoặc tệp đã đăng khác tệp đã chọn. Tệp vá tối đa 256 MB mỗi tệp, 512 MB cả gói.

## Một gói cho nhiều bản game (USA, Europe, Rev 1…)
Làm cho mỗi bản game gốc một tệp vá, **tất cả phải ra cùng một ROM Việt hóa**. Người chơi có bản nào trong số đó cũng ghép được. Trang tạo gói bản mới có nút **Thêm bản ROM khác**, tự ghép thử từng tệp vá và chỉ tạo gói khi mọi kết quả giống hệt nhau (IPS, BPS, UPS, xdelta). Một mục nhận tối đa 16 bản.
- Cần app bản mới hơn 0.8.30; app cũ mở gói `.monikapatch` loại này sẽ báo cần cập nhật.
- Tệp vá hơn 8 MB **và** hơn nửa cỡ game bị từ chối, vì có thể chứa gần cả game: hãy làm lại bản vá từ đúng bản gốc đó.

## Người chơi thấy gì
Cài APK (kể cả chưa từng có Monika), mở app là vào màn **Ghép bản Việt hóa** của game và bấm **Ghép ngay**. Cần có sẵn game gốc trong máy: bấm **Tự động tìm game** để app tự tìm, game để nguyên tệp `.zip`, `.rar`, `.7z` cũng được, hoặc chọn thẳng tệp. Chưa ghép xong thì lần mở sau app lại vào màn này.

## Người chơi trên Windows
Giải nén tệp `.zip`, chạy `MonikaPC.exe` là vào màn ghép: **Tự động tìm game** (tìm trong Downloads, Desktop, Documents) hoặc **Chọn tệp ROM**. Bản ghép là tệp mới, game gốc giữ nguyên. Hệ máy mà Monika PC chơi được thì có nút **Chơi ngay**; hệ khác vẫn ghép được, mở bằng trình chơi của họ. Game gốc trong tệp `.zip` được, `.rar` và `.7z` thì phải giải nén trước. Windows có thể hỏi trước khi chạy vì tệp chưa ký số.

## Lưu ý
- APK trong Pack là **bản chính thức mới nhất**, ký cùng khóa, nên cài đè được lên app đang có.
- Bản Windows là **Monika PC đã phát hành mới nhất** (`pc-v…`), không phải bản nháp. Lượt chạy đỏ nếu bản đó thiếu trình chơi game Java, khung chơi hay lõi.
- Khi app tự cập nhật, người chơi nhận bản thường (không còn Pack). Game đã ghép vẫn còn trong Thư viện.
- Kho là công khai: ai đăng nhập GitHub cũng tải được tệp của lượt chạy trong 14 ngày, gồm APK có sẵn tệp bản vá.
- Đừng đăng game hay link game ở bất cứ bước nào.
