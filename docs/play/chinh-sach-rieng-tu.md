# Chính sách quyền riêng tư — Aow Monika

> Bản công bố: https://monika.aow.vn/chinh-sach-rieng-tu.html (nhánh `trang-web`). Sửa ở đây thì sửa cả trang.

AowVN Monika là ứng dụng Android miễn phí của cộng đồng aow.vn. Trang này nói rõ ứng dụng dùng dữ liệu gì, để làm gì, giữ bao lâu và bạn yêu cầu xóa bằng cách nào.

Ngày hiệu lực: 23/12/2026.

## Hai bản ứng dụng khác nhau thế nào

| Việc | Bản Google Play | Bản tải từ trang này hoặc GitHub |
|---|---|---|
| Đăng nhập tài khoản AowVN bằng Google | Không có | Có, tùy bạn |
| Gửi báo lỗi | Chỉ khi bạn bấm gửi | Tự gửi khi gặp lỗi (tắt được trong Cài đặt) hoặc khi bạn bấm gửi |
| Đọc bài từ aow.vn, trình duyệt trong ứng dụng | Không có | Có |
| Tải game, tệp và gói chạy game từ mạng; cài APK | Không tải game, không cài APK. Phần chạy game do Google Play tải về | Có, khi bạn chọn |

## Dữ liệu nằm lại trên máy bạn

Thư viện game, tệp game bạn chọn, file save và bản sao lưu, cài đặt, lịch sử đọc bài. Chúng tôi không tải tệp game hay file save của bạn lên máy chủ AowVN.

Nếu máy bạn bật sao lưu của Android, một phần cài đặt và dữ liệu nhỏ của ứng dụng có thể được Android sao lưu vào tài khoản Google của bạn hoặc chuyển sang máy mới. Tệp phiên đăng nhập AowVN và RetroAchievements được loại trừ.

## Dữ liệu được gửi đi

### Báo lỗi

Khi ứng dụng hoặc game gặp lỗi (văng, không lên hình, treo, hết bộ nhớ), báo cáo gửi về máy chủ của AowVN gồm:

- phiên bản ứng dụng, thời điểm, loại lỗi và chữ ký của bản cài đặt (để biết có phải bản chính thức);
- hãng máy, model, phiên bản Android, loại chip và phần cứng đồ họa;
- tình trạng máy lúc lỗi: bộ nhớ, dung lượng trống, loại mạng, âm lượng và thiết bị phát âm thanh, gói chạy game đã cài;
- nhật ký kỹ thuật của ứng dụng và các thao tác ngay trước lỗi;
- tên game đang chạy (thường lấy từ tên tệp), nếu lỗi xảy ra khi đang chơi.

Trước khi gửi, ứng dụng cố gắng che đường dẫn riêng tư, mã đăng nhập, khóa bí mật và địa chỉ email. Báo cáo không kèm tên hay tài khoản của bạn.

Khi bạn tự báo lỗi một game, báo cáo có thêm phần mô tả bạn viết và ảnh chụp màn hình game nếu bạn đính kèm. Đừng ghi thông tin cá nhân vào phần mô tả.

Bản tải ngoài Google Play tự gửi báo lỗi theo mặc định. Bạn tắt ở Cài đặt, mục "Tự gửi báo lỗi game". Bản Google Play không tự gửi.

### Tài khoản AowVN (chỉ bản tải ngoài Google Play)

Nếu bạn đăng nhập bằng Google qua trang aow.vn, ứng dụng lưu trên máy mã người dùng, tên, email, ảnh đại diện và mã đăng nhập. Cơ sở dữ liệu Firebase của Google lưu điểm tích lũy, chuỗi điểm danh, tên, email và các đánh giá bản dịch bạn viết. **Đánh giá là công khai**: người khác thấy tên, ảnh đại diện, nội dung và thời điểm. Nếu tài khoản Google không có tên, phần trước dấu @ của email được dùng làm tên hiển thị. Bạn sửa đánh giá ngay trong ứng dụng; muốn xóa đánh giá thì gửi email như ở mục "Yêu cầu xóa dữ liệu". Nút Đăng xuất xóa thông tin đăng nhập khỏi máy.

### Dịch chữ trên màn hình (tùy chọn)

Việc nhận diện chữ dùng thư viện ML Kit của Google, chạy ngay trên máy: ảnh và chữ không gửi tới Google để nhận diện. ML Kit có thể gửi cho Google thông tin kỹ thuật như loại máy, phiên bản ứng dụng, mã định danh của lần cài đặt và số đo hiệu năng để chẩn đoán và thống kê ([Google công bố chi tiết tại đây](https://developers.google.com/ml-kit/android-data-disclosure)).

Để dịch, chữ nhận diện được gửi thẳng tới dịch vụ bạn chọn (Google Cloud Translation hoặc dịch vụ AI do bạn cấu hình) bằng khóa API của bạn. Nếu bạn bật chế độ AI đọc ảnh, ảnh khung màn hình game được gửi tới dịch vụ đó. Khóa API được mã hóa trên máy.

### RetroAchievements (tùy chọn)

Khi bạn đăng nhập, ứng dụng gửi tên người dùng và khóa Web API thẳng tới retroachievements.org. Khi bật thành tựu trong game, mật khẩu được gửi một lần để lấy mã đăng nhập và không được lưu lại. Trong lúc chơi, ứng dụng gửi tên người dùng, mã đăng nhập, mã nhận diện game và thành tựu bạn mở khóa. Dữ liệu này không đi qua máy chủ AowVN.

### Kết nối tới dịch vụ khác

- Ảnh bìa lấy từ kho libretro-thumbnails trên GitHub, dự phòng thumbnails.libretro.com. Danh sách tên game của từng hệ máy lấy từ kho libretro-database trên GitHub, dự phòng jsDelivr và thumbnails.libretro.com. Mã cheat lấy từ kho libretro-database trên GitHub hoặc jsDelivr. Tên game nằm trong địa chỉ tải ảnh bìa và tệp cheat.
- Màn ủng hộ của bản tải ngoài Google Play kết nối tới vietqr.io để tạo mã QR theo số tiền và lấy danh sách ngân hàng; không gửi mã người dùng.
- Bản tải ngoài Google Play còn tải cấu hình, bài viết, bản cập nhật, gói chạy game và tệp bạn chọn từ máy chủ AowVN, aow.vn, GitHub, kho của libretro, Pixeldrain và các trang chứa tệp hoặc danh sách chặn quảng cáo.
- Một số game (ví dụ game Java) có thể tự kết nối mạng.
- Liên kết tới Facebook, Discord và trang web khác mở theo chính sách của các dịch vụ đó.

Như mọi kết nối internet, máy chủ nhận được địa chỉ IP của bạn. Máy chủ báo lỗi chạy trên Cloudflare. Dữ liệu gửi về máy chủ báo lỗi được truyền qua kết nối mã hóa (HTTPS).

## Ứng dụng không làm gì

- Không có quảng cáo, không bán dữ liệu của bạn.
- Chúng tôi không gắn công cụ theo dõi để lập hồ sơ về bạn. Phần kỹ thuật của Google (ML Kit, Google Play) nói ở trên hoạt động theo chính sách của Google.
- Không đọc danh bạ, không dùng máy ảnh.
- Bản Google Play không xin quyền micro, vị trí, Bluetooth hay quyền quản lý mọi tệp.

## Quyền ứng dụng xin

| Quyền | Để làm gì |
|---|---|
| Cả hai bản: Internet, trạng thái mạng, thông báo, rung, giữ máy thức, chạy nền, khởi động lại việc sau khi mở máy | Kết nối mạng, báo tiến độ, phản hồi khi chạm, làm nốt việc đang dở |
| Chỉ bản tải ngoài: đọc và ghi tệp, quản lý mọi tệp | Đọc game bạn chọn, ghi file save |
| Chỉ bản tải ngoài: cài ứng dụng, xem ứng dụng đã cài, tạo lối tắt | Cài APK bạn chọn, mở đúng trình giả lập bên ngoài, đặt lối tắt game |
| Chỉ bản tải ngoài: tải dữ liệu ở nền | Tải và giải nén game khi bạn chuyển sang việc khác |
| Chỉ bản tải ngoài: micro, vị trí, Bluetooth | Cho một số game Java cũ. Android hỏi khi game cần tới và bạn có thể từ chối. Ứng dụng không gửi âm thanh hay vị trí về máy chủ AowVN |

## Giữ dữ liệu bao lâu

- **Trên máy:** mất khi bạn gỡ ứng dụng hoặc xóa dữ liệu ứng dụng. Tệp bạn để trong bộ nhớ chung của máy vẫn còn.
- **Báo lỗi trên máy chủ:** xóa sau 30 ngày kể từ lần gần nhất lỗi đó được báo. Ngoại lệ: một số ít báo cáo cũ, hoặc báo cáo phải lưu ở kho dự phòng khi máy chủ gặp sự cố, được giữ tối đa 60 ngày.
- **Tóm tắt kỹ thuật công khai:** để theo dõi việc sửa lỗi, chúng tôi có thể đăng lên GitHub bản tóm tắt ẩn danh (loại lỗi, phiên bản, thời điểm, phần gây lỗi). Bản tóm tắt không có tên game, model máy hay ảnh; có thể có loại phần cứng đồ họa, dung lượng trống và đoạn mã kỹ thuật nơi xảy ra lỗi. Một số bản tóm tắt được giữ lâu hơn 30 ngày.
- **Dữ liệu tài khoản AowVN:** giữ tới khi bạn yêu cầu xóa.

## Yêu cầu xóa dữ liệu

Gửi email tới [Aowvn@proton.me](mailto:Aowvn@proton.me). Chúng tôi xóa trong vòng 24 giờ kể từ khi nhận được yêu cầu.

- **Báo lỗi:** vì báo cáo ẩn danh, hãy ghi model máy, thời điểm gặp lỗi (ngày, giờ gần đúng) và tên game.
- **Tài khoản AowVN:** gửi từ địa chỉ email bạn dùng để đăng nhập, ghi rõ muốn xóa gì.

Dữ liệu đã gửi tới dịch vụ khác (RetroAchievements, dịch vụ dịch, Google) do dịch vụ đó quản lý. Bạn đăng xuất RetroAchievements trong mục Thành tựu để xóa thông tin đăng nhập khỏi máy.

## Trẻ em

AowVN Monika không hướng tới trẻ em dưới 13 tuổi.

## Thay đổi và liên hệ

Khi tính năng thay đổi, chúng tôi cập nhật trang này và ngày hiệu lực.

Liên hệ: [Aowvn@proton.me](mailto:Aowvn@proton.me). Mã nguồn công khai: [github.com/aowvn-10diem/aowvn-monika](https://github.com/aowvn-10diem/aowvn-monika).
