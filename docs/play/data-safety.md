# Data safety — nháp trả lời cho Play Console

> Chỗ nào biểu mẫu Play có thể hiểu hai cách thì khai theo nghĩa rộng hơn. Biểu mẫu có thể đổi: đối chiếu lại lúc điền ([hướng dẫn của Google](https://support.google.com/googleplay/android-developer/answer/10787469)).

## A. Dữ liệu thu thập hoặc chia sẻ (tiếng Việt)

| Loại dữ liệu | Có thu thập? | Chia sẻ với bên thứ ba? | Bắt buộc hay tùy chọn | Ghi chú cho Play |
|---|---|---|---|---|
| Thông tin thiết bị (hãng, model, phiên bản Android, CPU, phần cứng) | Có | Không | Tùy chọn: bản Play chỉ gửi kèm báo lỗi khi người dùng bấm gửi | Gửi kèm báo lỗi tới máy chủ AowVN. Bản Play đóng gói `crash.autoSend=false` và không tải lại cấu hình từ xa, nên không có đường tự gửi |
| Nhật ký và chẩn đoán lỗi (nhật ký kỹ thuật, vệt thao tác, trạng thái máy) | Có | Không | Tùy chọn: bản Play tắt mặc định, người dùng bấm gửi | Đã lọc đường dẫn riêng tư, token, khóa, email |
| Tên game đang chạy khi lỗi | Có | Không | Tùy chọn, cùng báo lỗi người dùng bấm gửi | Chỉ khi lỗi xảy ra trong lúc chơi |
| Mô tả và ảnh do người dùng gửi khi báo lỗi | Có | Không | Tùy chọn (người dùng chủ động gửi) | Chỉ gửi khi người dùng bấm gửi |
| Ảnh khung màn hình khi dịch (mục Ảnh; chỉ khi bật đọc ảnh trực tiếp và chọn nhà cung cấp/endpoint AI do người dùng cấu hình) | Có | Không: người dùng chủ động gửi tới nhà cung cấp họ chọn (ngoại lệ "do người dùng khởi tạo" của Play), không qua máy chủ AowVN | Tùy chọn (người dùng bật) | Mục đích: App functionality |
| Chữ nhận diện được khi dịch (mục Nội dung khác do người dùng tạo) | Có | Không: người dùng chủ động gửi tới nhà cung cấp họ chọn | Tùy chọn (người dùng bật) | Mục đích: App functionality |
| Mã định danh lần cài đặt, thông tin máy và hiệu năng do ML Kit thu (mục Device or other IDs; App info and performance) | Có, khi dùng dịch màn hình | Không (Google công bố không chuyển cho bên thứ ba) | Tùy chọn (chỉ khi dùng dịch) | SDK của Google, mục đích chẩn đoán và thống kê ([công bố của Google](https://developers.google.com/ml-kit/android-data-disclosure)) |
| Email, tên, ảnh đại diện, mã người dùng (đăng nhập Google qua aow.vn) | Không (bản Play) | Không | — | Bản Play tắt đăng nhập AowVN: catalog `account.enabled=false`, không khai `AuthCallbackActivity`. Chỉ bản GitHub có |
| Tên người dùng và khóa Web API RetroAchievements; mật khẩu RetroAchievements khi bật thành tựu trong game | Có, nếu người dùng đăng nhập RetroAchievements | Có: gửi thẳng tới retroachievements.org (dịch vụ người dùng tự chọn), không qua máy chủ AowVN | Tùy chọn | Khóa và mã đăng nhập lưu mã hóa trong máy; mật khẩu chỉ gửi một lần để đổi lấy mã đăng nhập, không lưu. Khi chơi, lõi gửi tên người dùng, mã đăng nhập, mã băm game và thành tựu mở khóa tới retroachievements.org. Khai rộng: có chia sẻ |
| Tên game (tên chuẩn của kho libretro) khi lấy ảnh bìa | Có, tự động khi thư viện nhận diện game hoặc khi mở màn cài bản Việt hóa | Có: raw.githubusercontent.com và thumbnails.libretro.com (kho libretro-thumbnails) | Tự động | Thư viện tải danh sách tên của cả hệ máy rồi so khớp trong máy, chỉ tải ảnh của game khớp; màn cài bản Việt hóa tải ảnh theo tên game ghi trong gói. Không kèm mã người dùng hay mã thiết bị Khai rộng ở mục App activity (Other actions) |
| Tên game (tên tệp mã cheat khớp) khi mở bảng cheat | Có, khi người dùng mở bảng cheat | Có: raw.githubusercontent.com, dự phòng cdn.jsdelivr.net (kho libretro-database) | Tùy chọn (người dùng mở) | So khớp với chỉ mục cheat đóng sẵn trong app; chỉ tải tệp mã `.cht` (dữ liệu chữ, không phải mã chạy) của game khớp. Không kèm mã người dùng Khai rộng ở mục App activity (Other actions) |
| Vị trí, danh bạ, video, âm thanh | Không | Không | — | Ứng dụng không xin các quyền này |
| Thông tin thanh toán | Không | Không | — | Bản Play không còn VietQR hoặc link ủng hộ (A68, 29/10) |
| Quảng cáo, định danh quảng cáo | Không | Không | — | Không có SDK quảng cáo |

Ghi chú về mã hóa và xóa: dữ liệu gửi đi qua HTTPS (đã kiểm 23/12/2026: mã app và catalog bản Play không có địa chỉ `http://`, RetroAchievements mặc định `https://`, app không bật lưu lượng không mã hóa nên Android chặn `http://`). Người dùng yêu cầu xóa qua email Aowvn@proton.me, xử lý trong 24 giờ; báo lỗi tự xóa sau 30 ngày (báo cáo cũ hoặc ở kho dự phòng: tối đa 60 ngày). Link xin xóa để điền vào Play: https://monika.aow.vn/chinh-sach-rieng-tu.html#xoa. Bản Play không cho tạo tài khoản.

Ghi chú SDK bên thứ ba (bản Play): nhận chữ trong ảnh dùng **Google ML Kit Text Recognition** (`play-services-mlkit-text-recognition`) chạy trên máy; mô hình do Google Play Services tải về, ảnh và chữ không gửi tới Google để nhận diện. ML Kit có gửi Google dữ liệu chẩn đoán và mã định danh lần cài đặt (xem bảng). Dịch chữ do nhà cung cấp người dùng chọn thực hiện (xem bảng trên).

Phần dịch màn hình: dữ liệu chữ được gửi tới nhà cung cấp người dùng tự chọn, không qua máy chủ AowVN. Khi bật đọc ảnh trực tiếp và chọn nhà cung cấp/endpoint AI do người dùng cấu hình (có thể gồm Gemini), ảnh khung màn hình (JPEG) cũng được gửi tới nhà cung cấp đó; xem dòng riêng ở bảng trên.

## B. Data collected and shared (English)

| Data type | Collected? | Shared with third parties? | Required or optional | Notes for Play |
|---|---|---|---|---|
| Device information (manufacturer, model, Android version, CPU, hardware) | Yes | No | Optional: the Play build sends it only with a report the user chooses to send | Sent with error reports to AowVN's server. The Play build ships `crash.autoSend=false` and never downloads a remote configuration, so there is no automatic sending |
| Diagnostics and logs (technical logs, action trail, device state) | Yes | No | Optional: off by default in the Play build; the user presses send | Private paths, tokens, keys, and emails are removed first |
| Name of the game running when the error occurred | Yes | No | Optional, with a report the user sends | Only if the error happened during play |
| Description and screenshot a user sends with a report | Yes | No | Optional (user sends it) | Sent only when the user presses send |
| Screen frame image sent for translation (Photos; only with direct image reading on and an AI provider/endpoint the user configures) | Yes | No: the user sends it to the provider they chose (Play's user-initiated exception), not through AowVN's server | Optional (user turns it on) | Purpose: App functionality |
| Recognised text sent for translation (Other user-generated content) | Yes | No: the user sends it to the provider they chose | Optional (user turns it on) | Purpose: App functionality |
| Per-installation identifiers, device information and performance metrics collected by ML Kit (Device or other IDs; App info and performance) | Yes, when screen translation is used | No (Google states they are not transferred to third parties) | Optional (only when translating) | Google SDK, for diagnostics and usage analytics ([Google's disclosure](https://developers.google.com/ml-kit/android-data-disclosure)) |
| Email, name, profile photo, user ID (Google sign-in through aow.vn) | No (Play build) | No | — | The Play build turns AowVN sign-in off: catalog `account.enabled=false`, no `AuthCallbackActivity`. GitHub build only |
| RetroAchievements user name and Web API key; RetroAchievements password when in-game achievements are turned on | Yes, if the user signs in to RetroAchievements | Yes: sent directly to retroachievements.org (a service the user chooses), not through AowVN's server | Optional | The key and login token are stored encrypted on the device; the password is sent once to obtain a login token and is not stored. During play the core sends the user name, login token, game hash and unlocked achievements to retroachievements.org. Declared broadly: shared |
| Game name (libretro database name) when fetching box art | Yes, automatically when the library recognises a game or when the translation patch screen opens | Yes: raw.githubusercontent.com and thumbnails.libretro.com (libretro-thumbnails) | Automatic | The Library downloads the list of names for the whole system and matches on the device, then requests only the matched image; the patch screen requests the image by the game name stated in the patch package. No user or device ID Declared broadly under App activity (Other actions) |
| Game name (matched cheat file name) when opening the cheat panel | Yes, when the user opens the cheat panel | Yes: raw.githubusercontent.com, fallback cdn.jsdelivr.net (libretro-database) | Optional (user opens it) | Matched against the cheat index bundled in the app; only that game's `.cht` file (text data, not code) is downloaded. No user ID Declared broadly under App activity (Other actions) |
| Location, contacts, videos, audio | No | No | — | The app does not request these |
| Financial information | No | No | — | The Play build has no VietQR or donation link (decision A68, 29/10) |
| Advertising or ad ID | No | No | — | No ad SDK |

Encryption and deletion: data is sent over HTTPS (checked 23/12/2026: no `http://` address in the app code or the Play catalog, RetroAchievements defaults to `https://`, and cleartext traffic is not enabled, so Android blocks `http://`). Users request deletion by email to Aowvn@proton.me, handled within 24 hours; error reports are deleted after 30 days (older or backup-store reports: up to 60 days). Deletion URL for the Play form: https://monika.aow.vn/chinh-sach-rieng-tu.html#delete. The Play build does not let users create accounts.

Third-party SDK note (Play build): in-image text recognition uses **Google ML Kit Text Recognition** (`play-services-mlkit-text-recognition`) on device; the model is downloaded by Google Play Services and images and text are not sent to Google for recognition. ML Kit does send Google diagnostic data and a per-installation identifier (see the table). Translation is done by the provider the user chooses (see the table above).

On-screen translation: recognised text goes to the provider the user chose, not through AowVN's server. With direct image reading on and an AI provider/endpoint the user configures (may include Gemini), the screen frame (JPEG) also goes to that provider; see the table above.

## C. Đối chiếu mã bản Play (V212, 22/12/2026)

Kiểm bằng grep mã `app/src/main` + `app/src/play` và catalog do `scripts/play-config.py` sinh. Bản Play **không** có: đăng nhập AowVN, đọc bài/diễn đàn, tải cấu hình từ xa (`ConfigRepository` bản Play chỉ đọc catalog đóng gói), tự gửi báo lỗi, tải game, mật khẩu giải nén của trang chia sẻ, bộ chặn quảng cáo, dịch vụ nền `dataSync`. Kết nối mạng còn lại: báo lỗi khi người dùng bấm gửi (máy chủ AowVN), RetroAchievements (nếu người dùng đăng nhập), ảnh bìa (raw.githubusercontent.com / thumbnails.libretro.com), mã cheat (raw.githubusercontent.com / cdn.jsdelivr.net), dịch chữ trên màn hình (nhà cung cấp người dùng chọn) và mô hình ML Kit do Google Play Services tải.
