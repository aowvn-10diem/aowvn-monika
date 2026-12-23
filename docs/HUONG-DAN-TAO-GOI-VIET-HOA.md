# Tạo gói bản Việt hóa

Cần có: tệp bản vá (nên dùng **BPS**, vì tự kiểm được đúng game) và tệp game gốc chưa vá. Gói không chứa game.

Có hai loại gói:

| Loại | Người chơi làm gì | Cần gì thêm |
|---|---|---|
| Tệp `.monikapatch` | Mở bằng app Monika, hoặc ở monika.aow.vn/ghep/ | Không |
| Monika Pack (APK) | Cài APK, mở app là vào thẳng màn cài Việt hóa | Chỗ đăng tệp bản vá |

## A. Gói `.monikapatch`
1. Mở `https://monika.aow.vn/ghep/tao-goi.html`.
2. Chọn tệp bản vá, rồi chọn tệp game gốc.
3. Nhập tên game, kiểm lại hệ máy, nhập phiên bản Việt hóa (ví dụ `1.0`).
4. Bấm **Tạo gói**, rồi **Tải gói .monikapatch**.
5. Thử mở gói ở monika.aow.vn/ghep/ hoặc trong app trước khi chia sẻ.

## B. Monika Pack
1. Đăng tệp bản vá lên một nơi app tải được: **Release công khai** của `aowvn-10diem` trên GitHub, hoặc `aow.vn`. Lấy đường dẫn tải thẳng tệp. Pixeldrain và Google Drive không dùng được.
2. Ở trang tạo gói, làm như mục A và dán đường dẫn đó vào ô **Đường dẫn tải tệp bản vá**.
3. Bấm **Tạo gói**, rồi **Sao chép nội dung Pack**.
   Muốn màn cài ghi rõ cần game bản nước nào, thêm vào mục đó trường `"romRegion": "USA"` (hoặc `Europe`, `Japan`, `UK`).
4. Trên GitHub, vào kho `aowvn-monika` → **Actions** → **Tạo Monika Pack** → **Run workflow** (nhánh `main`), dán vào ô rồi chạy.
5. Lượt chạy xanh thì tải `monika-pack` ở cuối trang. Trong đó có APK và mã SHA-256.
6. Cài thử APK lên máy, ghép thử và chơi thử, rồi mới gửi cho người chơi.

Lượt chạy đỏ thì dòng lỗi đầu tiên nói rõ lý do, thường là đường dẫn sai hoặc tệp đã đăng khác tệp đã chọn.

## Người chơi thấy gì
Cài APK (kể cả chưa từng có Monika), mở app là vào màn **Ghép bản Việt hóa** của game. Máy cần có mạng để tải bản vá và có sẵn game gốc: app tự tìm rồi người chơi bấm **Ghép ngay**. Game để nguyên tệp `.zip`, `.rar`, `.7z` cũng được. Game nằm trong thư mục **Tải về** thì bấm **Cho Monika tìm trong Tải về** một lần, hoặc bấm **Chọn tệp ROM** để chỉ thẳng tệp. Chưa ghép xong thì lần mở sau app lại vào màn này.

## Lưu ý
- APK trong Pack là **bản chính thức mới nhất**, ký cùng khóa, nên cài đè được lên app đang có. Bản 0.8.19 trở về trước ghép từ Pack ra tệp đuôi `.rom` không mở được, nên đợi bản phát hành sau đó. Màn cài tự mở chỉ có từ bản chính thức đầu tiên chứa thay đổi này.
- Khi app tự cập nhật, người chơi nhận bản thường (không còn Pack). Game đã ghép vẫn còn trong Thư viện.
- Kho là công khai: ai đăng nhập GitHub cũng tải được tệp của lượt chạy trong 14 ngày.
- Đừng đăng game hay link game ở bất cứ bước nào.
