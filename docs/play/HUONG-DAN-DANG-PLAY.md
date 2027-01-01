# Hướng dẫn sếp đăng Aow Monika lên Google Play

Tài liệu cho sếp, bấm theo từng bước. **Google giữ khóa ký app.** AAB được GitHub Actions ký sẵn bằng khóa tải lên, sếp chỉ tải tệp về và kéo vào Play Console. Việc **chỉ sếp làm**: mọi thao tác trong Play Console. Tài liệu này **không chứa** khóa, mật khẩu hay token nào.

- Tên gói: `com.aow.monika.play` (cài song song bản GitHub `com.aow.monika`).
- targetSdk 36, minSdk 26 (Android 8.0).
- Tài liệu đi kèm trong `docs/play/`: `mo-ta-cua-hang.md`, `data-safety.md`, `chinh-sach-rieng-tu.md`, `privacy-policy.md`.
- Tên nút Play Console ghi theo giao diện tiếng Anh, kèm nghĩa tiếng Việt. Google hay đổi chữ trên nút; khác thì tìm mục gần nghĩa nhất.

## Thứ tự làm

| Bước | Việc | Ai | Ước lượng |
|---|---|---|---|
| 0 | Chuẩn bị: trang chính sách công khai, email liên hệ, ảnh | Sếp + đội | 1 buổi |
| 1 | Lấy AAB đã ký từ GitHub Actions | Sếp | 30 phút, phần lớn là chờ |
| 2 | Tạo app trong Play Console | Sếp | 10 phút |
| 3 | Để Google tạo khóa ký app, gửi SHA-256 cho PM | Sếp | 5 phút |
| 4 | Khai báo trong "Set up your app" (chính sách, Data safety, phân loại…) | Sếp | 1–2 giờ |
| 5 | Hồ sơ cửa hàng (mô tả, ảnh) | Sếp | 1 giờ |
| 6 | Thử kín (closed testing) đủ người, đủ ngày | Sếp + người thử | ≥ 14 ngày |
| 7 | Xin lên bản chính thức (production) | Sếp | 30 phút + chờ duyệt |

## Bước 0. Chuẩn bị trước

1. **Trang chính sách quyền riêng tư công khai:** https://monika.aow.vn/chinh-sach-rieng-tu.html (nội dung khớp `chinh-sach-rieng-tu.md` và `privacy-policy.md`). Mở thử link trước khi nộp.
2. **Cho trang đó mở được từ mọi nước: đã làm 23/12/2026.** Luật chặn theo nước trên Cloudflare đã có ngoại lệ cho trang chính sách và ba tệp giao diện của nó. Sau này đổi luật đó thì giữ ngoại lệ:
   `and not (http.host eq "monika.aow.vn" and http.request.uri.path in {"/chinh-sach-rieng-tu.html" "/chinh-thuc/official.css" "/assets/icon-192.png" "/assets/favicon.png"})`
3. **Email liên hệ** hiện công khai trên trang cửa hàng: Aowvn@proton.me.
4. **Ảnh** (xem Bước 5): biểu tượng, ảnh bìa, ít nhất 2 ảnh chụp màn hình.

## Bước 1. Lấy tệp AAB đã ký

AAB dựng bằng workflow `bundle-play.yml` (chạy tay trên `main`). Bật ô **ky** thì một job riêng, trên máy sạch, ký AAB bằng khóa GitHub sẵn có và dùng khóa đó làm **khóa tải lên** (upload key). Sếp không phải cài gì trên máy mình. Bản Play đã kèm đủ toàn văn giấy phép; luôn dùng lượt mới nhất có dấu xanh (hiện là `53160284518`, bản 0.8.37, ngày 01/01/2027; GitHub giữ tệp tới 15/01/2027, quá hạn thì chạy lại). Không nộp lượt cũ hơn: theo mã, bản 0.8.32 không mở được game Java (sửa ở #992).

1. Mở [workflow dựng AAB](https://github.com/aowvn-10diem/aowvn-monika/actions/workflows/bundle-play.yml).
2. Bấm **Run workflow** → nhánh `main`. Ô **ref** để trống; ô **module_loi** để bật; **bật ô ky**. → **Run workflow**.
3. Chờ chạy xong (dấu xanh, khoảng 20 phút). Bấm vào lượt chạy.
4. Mục **Artifacts**, tải `aab-ky-<commit>`. Giải nén ra:
   - `aowvn-monika-play-<7 ký tự commit>-da-ky.aab`: **tệp để nộp**,
   - `SHA256SUMS` (đối chiếu nếu muốn: `sha256sum -c SHA256SUMS` phải in `OK`).
5. Đọc tóm tắt lượt chạy: các dòng kiểm Ruffle, lõi, R8 và "Play APK: mã, manifest và catalog đạt kiểm tra" phải **ĐẠT/OK**. Không đạt thì dừng, báo PM.

Cùng lượt còn artifact `aab-play-<commit>`: AAB chưa ký, APK thử (ký debug, không nộp) và `mapping-play-<commit>.txt` để giải mã báo lỗi (tải lên Play Console ở **App bundle explorer** → **Downloads**, không bắt buộc).

## Bước 2. Tạo app

1. Vào [Play Console](https://play.google.com/console) bằng tài khoản nhà phát triển của sếp.
2. **Home** → **Create app** (Tạo ứng dụng).
3. Điền:
   - **App name**: `Aow Monika`
   - **Default language**: Tiếng Việt – vi-VN
   - **App or game**: **App** (app không kèm game nào)
   - **Free or paid**: **Free**
4. Tích các ô cam kết (chính sách chương trình, luật xuất khẩu Mỹ). Đây là cam kết của sếp, đọc trước khi tích.
5. Bấm **Create app**.

Tên gói `com.aow.monika.play` gắn vào app ở lần tải AAB đầu tiên (Bước 6) và **không đổi được** sau đó.

## Bước 3. Khóa ký (Play App Signing)

Có hai khóa:

| Khóa | Ai giữ | Dùng để |
|---|---|---|
| Khóa ký app (app signing key) | **Google tạo và giữ** | ký bản phát cho người chơi |
| Khóa tải lên (upload key) | GitHub secrets (khóa bản GitHub) | Google nhận ra AAB do sếp nộp |

1. Ở lần tạo bản phát hành đầu tiên (Bước 6), Play hỏi khóa ký: để mặc định **Google tạo và quản lý khóa** (Google-generated key). Khóa tải lên được ghi nhận từ chính AAB đầu tiên, không phải làm gì thêm.
2. Sau khi tải AAB lên, mở **Test and release** → **Setup** → **App signing** (hoặc **Protected with Play → Play Store distribution → Play app signing**). [CHƯA KIỂM: đường menu theo giao diện 12/2026]
3. Chép vân tay **SHA-256 của khóa ký app** (app signing key certificate, không phải bí mật) gửi PM. PM điền vào dòng `PLAY_OFFICIAL_CERT_SHA256` trong `scripts/play-config.py` rồi dựng lại AAB. Chưa điền thì bản Play bỏ qua tự kiểm, không báo nhầm.

Bản Play có chứng thư riêng, khác bản GitHub. Hai bản vẫn cài song song được vì khác tên gói; save không tự chuyển giữa hai bản (chuyển bằng Xuất/Nhập save).

Khóa tải lên bị mất hay lộ thì xin Google đặt lại trong trang App signing; người chơi bản Play không bị ảnh hưởng vì họ nhận bản ký bằng khóa của Google ([trợ giúp Google](https://support.google.com/googleplay/android-developer/answer/9842756)).

**Lưu ý trước khi chọn:** ở đường này khóa tải lên **chính là khóa ký bản GitHub**. Nếu khóa đó lộ, kẻ giữ nó ký được bản cập nhật giả cho người đang dùng bản GitHub, và Google đặt lại khóa tải lên không cứu được bản GitHub. Muốn tách hai khóa: dùng khóa tải lên riêng theo Phụ lục.

## Bước 4. Khai báo trong "Set up your app"

Mở **Dashboard** → khối **Set up your app** (Thiết lập ứng dụng). Làm lần lượt từng mục:

### 4.1 Privacy policy (Chính sách quyền riêng tư)
Dán `https://monika.aow.vn/chinh-sach-rieng-tu.html`. Bấm **Save**.

### 4.2 App access (Quyền truy cập ứng dụng)
Chọn **All functionality is available without special access** (mọi tính năng dùng được không cần đăng nhập). Bản Play không có đăng nhập.

### 4.3 Ads (Quảng cáo)
Chọn **No, my app does not contain ads**. App không có SDK quảng cáo.

### 4.4 Content rating (Phân loại nội dung, IARC)
1. **Start questionnaire**. Email: Aowvn@proton.me.
2. **Category**: chọn nhóm ứng dụng không phải game, gần nhất là **Entertainment** hoặc **All other app types**. [chờ sếp chọn; app là trình chạy tệp người dùng tự có, không chứa nội dung game]
3. Trả lời theo đúng nội dung **có trong app** (không tính game người dùng tự thêm):
   - Bạo lực, tình dục, ngôn ngữ thô tục, chất cấm, cờ bạc: **Không**.
   - Người dùng tương tác/chia sẻ nội dung với nhau, chia sẻ vị trí: **Không** (bản Play không có diễn đàn, bình luận hay đăng nhập).
   - Mua hàng kỹ thuật số: **Không**.
4. **Save** → **Submit**. Kết quả dự kiến mức thấp nhất (3+ / Everyone). [CHƯA KIỂM]

### 4.5 Target audience and content (Đối tượng)
1. Nhóm tuổi: chọn **13 trở lên** (13–15, 16–17, 18+). **Không chọn dưới 13**: chọn trẻ em kéo theo chính sách Gia đình rất chặt.
2. "Có hấp dẫn trẻ em không?": **No**.

### 4.6 News apps, Government apps, Financial features, Health apps
Đều chọn **No / Không**. Bản Play không đọc tin tức, không có tính năng tài chính hay sức khỏe.

### 4.7 Data safety (An toàn dữ liệu)
Lấy câu trả lời từ `docs/play/data-safety.md`. Khi điền, lưu ý bản Play khác bản GitHub:
- **Không có đăng nhập** ở bản Play: dòng "Email, tên, ảnh, mã người dùng" chọn **Không thu thập**. (Đã đối chiếu 23/12/2026: `data-safety.md` ghi đúng "Không (bản Play)", bản Play tắt đăng nhập AowVN.)
- **Báo lỗi** (thông tin thiết bị, nhật ký): bản Play **không tự gửi**, chỉ gửi khi người dùng bấm. Khai: thu thập **Có**, **Tùy chọn**, mục đích **App functionality / Analytics (chẩn đoán lỗi)**, chia sẻ **Không**.
- **Dịch chữ trên màn hình**: ảnh khung màn hình (**Photos**) và chữ (**Other user-generated content**): thu thập **Có**, **Tùy chọn**, chia sẻ **Không** (người dùng chủ động gửi).
- **ML Kit của Google**: **Device or other IDs** và **App info and performance**: thu thập **Có**, **Tùy chọn**, chia sẻ **Không**.
- **Mã hóa khi truyền**: **Có**. Đã kiểm 23/12/2026: mã app và catalog bản Play không có địa chỉ `http://`; RetroAchievements mặc định `https://`; app nhắm Android 16 và không bật lưu lượng không mã hóa, nên Android chặn mọi kết nối `http://`.
- **Người dùng xin xóa dữ liệu**: **Có**; link `https://monika.aow.vn/chinh-sach-rieng-tu.html#xoa`.

### 4.8 Store settings
- **App category**: **Entertainment** (Giải trí). [chờ sếp]
- **Contact details**: Aowvn@proton.me. Website: `https://monika.aow.vn`.

## Bước 5. Hồ sơ cửa hàng (Main store listing)

**Grow users** (hoặc **Store presence**) → **Main store listing**.

1. **App name**: `Aow Monika`.
2. **Short description** và **Full description**: chép nguyên từ `docs/play/mo-ta-cua-hang.md` (có bản Việt và Anh). Mô tả chỉ ghi "nhiều hệ máy chơi game cổ điển", không nêu tên hãng, tên máy hay con số hệ máy ([A136]); không thêm danh sách hệ máy vào.
3. Thêm bản tiếng Anh: **Manage translations** → **Add your own translation** → English (en-US).
4. Ảnh (yêu cầu theo trang trợ giúp của Google):

Ảnh đã làm sẵn theo logo mới nằm ở [`docs/play/anh/`](anh/) (bảng tệp nào dùng ở ô nào trong `docs/play/anh/README.md`): `icon-512.png` cho biểu tượng, `anh-bia-1024x500.png` cho ảnh bìa, `cua-hang-1` … `cua-hang-4` cho ảnh chụp điện thoại theo đúng thứ tự số.

| Ảnh | Yêu cầu |
|---|---|
| Biểu tượng | PNG 32-bit có nền trong, 512 × 512 px, tối đa 1024 KB |
| Ảnh bìa (feature graphic) | JPEG hoặc PNG 24-bit không nền trong, 1024 × 500 px |
| Ảnh chụp điện thoại | 2–8 ảnh, JPEG hoặc PNG 24-bit, mỗi cạnh 320–3840 px, dọc 9:16 hoặc ngang 16:9, tối đa 8 MB/ảnh. Nên ≥ 4 ảnh từ 1080 px |

**Ảnh chụp: không dùng game thương mại** (Nintendo, Sony, Sega… kể cả bản Việt hóa). Chỉ chụp:
- Thư viện trống, màn **Thêm vào Thư viện**, màn **Cài đặt**, màn **Ghép bản Việt hóa**.
- Game tự làm hoặc game có giấy phép tự do (homebrew/mã nguồn mở) được phép chụp. Ghi rõ nguồn trong ghi chú nội bộ.
- Không có tên, logo, ảnh bìa game thương mại, không có chữ "tải game", "xin game", link tải.

5. **Save**.

## Bước 6. Thử kín (closed testing)

Tài khoản nhà phát triển **cá nhân** tạo sau ngày 13/11/2023 phải thử kín trước khi xin lên bản chính thức:
- **Ít nhất 12 người thử** đã tham gia thử kín,
- **liên tục 14 ngày** liền trước khi xin. Ai rời rồi vào lại thì đếm lại từ đầu.

Nguồn: [App testing requirements for new personal developer accounts](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en), tra ngày 22/12/2026 (bản Google lưu 21/12/2026). Google có thể đổi con số, sếp xem lại trang này trước khi bắt đầu.

1. **Test and release** → **Testing** → **Closed testing** → **Create track** (hoặc dùng track **Alpha** có sẵn).
2. **Testers**: tạo danh sách email (Google Groups hoặc danh sách email). Mời **từ 15 người** để dư khi có người rời.
3. **Create new release** → tải AAB đã ký (Bước 1). Lần đầu tải, Play gắn tên gói `com.aow.monika.play`.
4. **Release name**: số phiên bản trong AAB (ví dụ `0.8.23`). **Release notes**: vài câu tiếng Việt cho người thường, lấy ý từ `docs/CHANGELOG.md`.
5. **Next** → đọc cảnh báo (nếu có) → **Save** → **Send for review** (gửi duyệt).
6. Duyệt xong, chép **link tham gia** (opt-in URL) gửi người thử. Mỗi người: mở link → **Become a tester** → cài từ Google Play.
7. Trong 14 ngày: nhắc người thử mở app vài lần, thử thêm game tự có, ghép Việt hóa, xuất/nhập save. Ghi lại góp ý (dùng cho câu hỏi ở Bước 7).
8. Theo dõi số người: **Closed testing** → track → **Testers** hiện số người đã tham gia.

## Bước 7. Xin lên bản chính thức (production)

Đủ 12 người × 14 ngày thì:
1. **Dashboard** → **Apply for production** (Xin quyền phát hành chính thức).
2. Trả lời ba nhóm câu hỏi (Google hỏi bằng tiếng Anh, trả lời thật):
   - **Về thử kín**: tìm người thử dễ hay khó; người thử có dùng hết tính năng không; góp ý chính và cách thu thập.
   - **Về app**: đối tượng (người chơi Việt Nam dùng tệp game tự có), giá trị app mang lại, số lượt cài dự kiến năm đầu.
   - **Về độ sẵn sàng**: đã sửa gì sau thử kín; vì sao thấy app sẵn sàng.
3. Gửi và chờ Google trả lời (thường vài ngày). [CHƯA KIỂM thời gian chờ]
4. Được duyệt: **Production** → **Create new release** → dùng lại AAB đã thử → **Countries/regions**: Việt Nam (thêm nước khác nếu muốn) → **Send for review**.

## Rủi ro bị từ chối và cách trả lời người duyệt

Chính sách liên quan nhất: **Device and Network Abuse** (lạm dụng thiết bị và mạng) cấm app "tải mã thực thi (dex, JAR, .so) từ nguồn khác Google Play" và cấm "tự cập nhật bằng cách khác cơ chế cập nhật của Google Play". Ngoại lệ: mã chạy trong máy ảo hoặc trình thông dịch chỉ chạm gián tiếp vào API Android, ví dụ JavaScript trong WebView. Nguồn: [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/16559646), tra 22/12/2026.

| Rủi ro | Mức | Bản Play đã làm gì | Câu trả lời mẫu cho người duyệt (tiếng Anh) |
|---|---|---|---|
| Bị coi là app phân phối game lậu / vi phạm sở hữu trí tuệ | Cao | Không kèm game, BIOS hay firmware. Không có link tải, không có chữ "xin game". Chỉ mở tệp người dùng chọn bằng trình chọn tệp Android. Ảnh và mô tả không có game thương mại | "Aow Monika is a player for files the user already owns. It ships no games, BIOS or firmware, contains no download links, and only opens files the user picks with the Android file picker. All bundled emulator cores are open source (licenses listed in the app)." |
| Tải mã thực thi từ mạng | Cao | Bản Play không tải lõi giả lập hay gói nào từ mạng; mọi phần chạy game đóng sẵn trong AAB. Có bộ quét tự động chặn khi ai thêm lại lớp tải mã | "The Play build downloads no executable code. All emulator cores are packaged in the app bundle and delivered by Google Play." |
| Game Java (J2ME) chạy tệp `.jar` | Vừa | Tệp `.jar` là game điện thoại cũ người dùng tự chọn từ máy, chạy trong lớp giả lập J2ME có sẵn trong app, không lấy từ mạng | "J2ME support runs legacy phone games (.jar) that the user selects from local storage inside a bundled MIDP emulation layer. Nothing is downloaded; this is equivalent to an emulator loading a ROM." |
| Game HTML5 / Flash chạy mã JavaScript | Thấp | Chạy trong WebView (đúng ngoại lệ của chính sách). Trình Flash đóng sẵn trong app, không lấy từ mạng | "HTML5 and Flash content runs in a WebView sandbox, using a bundled player; this falls under the interpreter/virtual-machine exception." |
| Tự cập nhật ngoài Play | Cao nếu còn sót | Bản Play bỏ hẳn tự cập nhật và quyền cài gói | "The app updates only through Google Play. It does not request REQUEST_INSTALL_PACKAGES." |
| Dẫn người dùng ra ngoài trả tiền / kêu gọi ủng hộ | Vừa | Bản Play bỏ mọi câu và link ủng hộ | "The app contains no payment, donation or external purchase links." |
| Quyền truy cập toàn bộ bộ nhớ | Cao nếu còn sót | Bản Play không xin quyền này, chỉ dùng trình chọn tệp | "The Play build does not request MANAGE_EXTERNAL_STORAGE; it uses the Storage Access Framework only." |
| Data safety không khớp hành vi app | Vừa | Khai theo 4.7; báo lỗi chỉ gửi khi người dùng bấm | "Crash reports are optional and sent only when the user taps Send." |
| Bản Việt hóa (tệp vá) | Thấp–vừa | App chỉ áp tệp vá người dùng tự có vào ROM người dùng tự có, không kèm tệp vá hay ROM | "Patching is a local utility: the user supplies both the original file and the patch. The app distributes neither." |

Các câu trả lời trên chỉ đúng với AAB đã qua quét chính sách **ĐẠT** ở Bước 1 (lõi đóng sẵn, không còn lớp tải mã). Lượt dựng có ký ngày 01/01/2027 (`53160284518`, commit `f1a9377`, bản 0.8.37) đã qua quét **ĐẠT**, có mục Giấy phép trong Cài đặt kèm toàn văn giấy phép (#845, #849, #856); chưa nộp lần nào. Nộp AAB từ lượt này hoặc lượt mới hơn thì dùng được câu "licenses listed in the app".

Nếu bị từ chối:
1. Đọc kỹ email: chính sách nào, ảnh chụp/màn nào bị nêu.
2. Không nộp lại ngay. Gửi email cho PM để sửa đúng chỗ nêu.
3. Không lách bằng cách ẩn tính năng rồi bật lại từ xa. Play coi đó là vi phạm nặng hơn, có thể khóa tài khoản.
4. Sửa xong: nộp bản mới, hoặc trả lời qua **Policy status** → **Appeal** (khiếu nại) kèm câu giải thích ở bảng trên nếu sếp thấy người duyệt hiểu nhầm.

## Kiểm tra cuối trước khi bấm gửi
- [ ] AAB lấy từ lượt chạy workflow quét **ĐẠT**, đúng tệp `-da-ky.aab`, SHA-256 khớp.
- [ ] Tên gói `com.aow.monika.play`, targetSdk 36.
- [ ] Link chính sách quyền riêng tư mở được không cần đăng nhập, kể cả từ nước ngoài.
- [ ] Data safety khớp bản Play (không đăng nhập, báo lỗi tùy chọn).
- [ ] Mô tả không nêu tên hãng, tên máy hay con số hệ máy; không có tên/ảnh game thương mại, không có chữ tải game hay ủng hộ.
- [ ] Ảnh chụp đúng cỡ, không game thương mại.
- [ ] Đủ 12 người thử × 14 ngày liền (tài khoản cá nhân).

## Khi có người xin xóa dữ liệu (hạn 24 giờ)

Thư đến Aowvn@proton.me. Trang chính sách hứa xóa trong 24 giờ kể từ khi nhận. Worker không có lệnh xóa, phải làm tay. Tên menu có thể khác theo giao diện hiện hành.

**Báo lỗi** (Cloudflare → **Storage & Databases** → **D1** → database gắn với Worker `aowvn-monika-crash` → **Console**):

```sql
SELECT id, g, datetime(last_t/1000,'unixepoch','+7 hours') AS luc
FROM reports WHERE detail LIKE '%<model máy>%' ORDER BY last_t DESC;

DELETE FROM reports WHERE id = '<id khớp thời điểm và tên game>';
```

Không thấy thì xem thêm kho dự phòng KV `aowvn-monika-crash-reports` (báo cáo cũ), tìm theo thời điểm hoặc tên game rồi xóa khóa đó.

**Tài khoản AowVN** (Firebase Console): tìm người dùng theo email ở **Authentication** → **Users** để lấy UID, rồi xóa trong **Realtime Database** nhánh `users/<UID>` và các `post_reviews/<bài>/<UID>`. Tài khoản này dùng chung với web aow.vn, nên chỉ xóa đúng phần người gửi yêu cầu, và chỉ khi thư gửi từ chính email đăng nhập. Người xin xóa toàn bộ tài khoản thì xóa cả người dùng trong **Authentication** (ở đó còn tên và email).

Xong thì trả lời thư báo đã xóa. Không tìm thấy báo cáo khớp thì cũng trả lời, nói rõ là không tìm thấy.

## Phụ lục. Tự tạo khóa tải lên riêng bằng Cloud Shell

Chỉ làm khi sếp không muốn dùng khóa GitHub làm khóa tải lên, và **trước** lần tải AAB đầu tiên. [Cloud Shell](https://shell.cloud.google.com) chạy trong trình duyệt, có sẵn JDK 17 ([tài liệu Google](https://docs.cloud.google.com/shell/docs/how-cloud-shell-works)).

1. Chạy workflow ở Bước 1 với ô **ky tắt**, tải `aab-play-<commit>`, giải nén lấy tệp `-chua-ky.aab`.
2. Mở Cloud Shell, bấm **⋮** → **Upload**, chọn tệp `-chua-ky.aab`.
3. Tạo khóa (lệnh hỏi mật khẩu và tên, sếp gõ tay):

   ```
   keytool -genkeypair -v -keystore aowvn-play-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

4. Ký và kiểm (lệnh sau phải in `jar verified`; cảnh báo chứng thư tự ký là bình thường):

   ```
   jarsigner -keystore aowvn-play-upload.jks -signedjar aowvn-monika-play-da-ky.aab aowvn-monika-play-<commit>-chua-ky.aab upload
   jarsigner -verify aowvn-monika-play-da-ky.aab
   ```

5. **⋮** → **Download**: tải `aowvn-monika-play-da-ky.aab` để nộp, và `aowvn-play-upload.jks` để cất ở hai chỗ an toàn. Xóa tệp khóa khỏi Cloud Shell: `rm aowvn-play-upload.jks`.

Không gửi tệp khóa hay mật khẩu cho ai, kể cả vào chat.
