# Hướng dẫn sếp đăng Aow Monika lên Google Play

Tài liệu cho sếp, bấm theo từng bước. Việc **chỉ sếp làm**: ký, PEPK, mọi thao tác trong Play Console. Không ai khác cầm khóa ký hay mật khẩu. Tài liệu này **không chứa** khóa, mật khẩu hay token nào.

- Tên gói: `com.aow.monika.play` (cài song song bản GitHub `com.aow.monika`).
- targetSdk 36, minSdk 26 (Android 8.0).
- Tài liệu đi kèm trong `docs/play/`: `mo-ta-cua-hang.md`, `data-safety.md`, `chinh-sach-rieng-tu.md`, `privacy-policy.md`.
- Tên nút Play Console ghi theo giao diện tiếng Anh, kèm nghĩa tiếng Việt. Google hay đổi chữ trên nút; khác thì tìm mục gần nghĩa nhất.

## Thứ tự làm

| Bước | Việc | Ai | Ước lượng |
|---|---|---|---|
| 0 | Chuẩn bị: trang chính sách công khai, email liên hệ, ảnh | Sếp + đội | 1 buổi |
| 1 | Lấy AAB từ GitHub Actions | Sếp | 15 phút |
| 2 | Tạo app trong Play Console | Sếp | 10 phút |
| 3 | Chọn khóa ký: 3A còn tệp khóa bản GitHub (PEPK) hoặc 3B để Google tạo khóa | Sếp | 30 phút |
| 4 | Khai báo trong "Set up your app" (chính sách, Data safety, phân loại…) | Sếp | 1–2 giờ |
| 5 | Hồ sơ cửa hàng (mô tả, ảnh) | Sếp | 1 giờ |
| 6 | Thử kín (closed testing) đủ người, đủ ngày | Sếp + người thử | ≥ 14 ngày |
| 7 | Xin lên bản chính thức (production) | Sếp | 30 phút + chờ duyệt |

## Bước 0. Chuẩn bị trước

1. **Trang chính sách quyền riêng tư công khai.** Play bắt buộc một link mở được không cần đăng nhập. Nội dung lấy từ `docs/play/chinh-sach-rieng-tu.md` và `docs/play/privacy-policy.md`, đăng lên trang web monika.aow.vn (nhánh `trang-web`), ví dụ `https://monika.aow.vn/chinh-sach-rieng-tu/`. [CHƯA KIỂM: kiểm lại 23/12/2026, nhánh `trang-web` vẫn chưa có trang này; cần PM/đội web đăng trước khi nộp]
2. **Email liên hệ** hiện công khai trên trang cửa hàng. [chờ sếp]
3. **Điền các ô [chờ sếp] trong `chinh-sach-rieng-tu.md`**: ngày hiệu lực, thời hạn lưu báo lỗi, kênh xin xóa dữ liệu.
4. **Ảnh** (xem Bước 5): biểu tượng, ảnh bìa, ít nhất 2 ảnh chụp màn hình.

## Bước 1. Lấy tệp AAB

AAB dựng bằng workflow `bundle-play.yml` (chạy tay, đã có trên `main`). AAB workflow tạo ra **chưa ký** và không được đăng lên Play: sếp tự ký trên máy mình (mục ngay dưới) rồi mới tải lên.

Lượt đã chạy xanh gần nhất (23/12/2026): lượt `51219633291`, commit `7e0a232` (bản 0.8.24, 10 hệ: thêm Game Boy/GBC và NES), artifact `aab-play-7e0a2320798e715dc4dff42530bf553bd9815153`, GitHub giữ tới 06/01/2027. Chưa nộp lượt này: PM chặn gửi Google Play tới khi bản Play kèm toàn văn giấy phép (phần chính đã vào main, phần bổ sung đang duyệt). Luôn dùng lượt mới nhất có dấu xanh sau khi PM báo hết chặn.

1. Mở repo trên GitHub → tab **Actions**.
2. Cột trái chọn workflow **Dựng AAB bản Google Play (V212, chạy tay, không đăng)**.
3. Bấm **Run workflow** → nhánh `main`. Ô **ref** để trống (dựng commit mới nhất của main); ô **module_loi** để bật (mỗi lõi một module tải khi cần). → **Run workflow**.
4. Chờ chạy xong (dấu xanh, lượt 23/12 mất khoảng 20 phút). Bấm vào lượt chạy.
5. Kéo xuống mục **Artifacts**, tải tệp `aab-play-<commit>`. Giải nén ra:
   - `aowvn-monika-play-<7 ký tự commit>-chua-ky.aab`: tệp để ký và nộp,
   - `mapping-play-<commit>.txt`: tệp giải mã báo lỗi, tải lên Play Console ở mục **App bundle explorer** → **Downloads** (không bắt buộc),
   - `aowvn-monika-play-<commit>-thu-may-debug.apk`: bản thử cài trên máy, không nộp,
   - `SHA256SUMS`. Đối chiếu: trong thư mục giải nén chạy `sha256sum -c SHA256SUMS`, mọi dòng phải `OK`.
6. Đọc tóm tắt lượt chạy: các dòng kiểm Ruffle, lõi, R8 và "Play APK: mã, manifest và catalog đạt kiểm tra" phải **ĐẠT/OK**. Không đạt thì dừng, báo PM.

### Ký AAB bằng khóa tải lên (upload key)
Play chỉ nhận AAB đã ký bằng khóa tải lên. AAB từ workflow luôn chưa ký, nên bước này luôn phải làm. Khóa tải lên là tệp `.jks` bản GitHub (Bước 3A) hoặc tệp `aowvn-play-upload.jks` sếp tự tạo (Bước 3B). Làm trên máy sếp, không làm trên máy người khác hay trên CI:

```
jarsigner -keystore <tệp-khóa-tải-lên>.jks -signedjar aowvn-monika-play-da-ky.aab aowvn-monika-play-<commit>-chua-ky.aab <bí-danh>
jarsigner -verify aowvn-monika-play-da-ky.aab
```

Lệnh đầu hỏi mật khẩu; sếp gõ, không lưu vào tệp hay ghi chú nào. Lệnh sau phải in `jar verified` (kèm cảnh báo chứng thư tự ký là bình thường). Tệp `aowvn-monika-play-da-ky.aab` là bản để nộp.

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

## Bước 3. Chọn khóa ký (Play App Signing)

Google luôn giữ **khóa ký ứng dụng** (app signing key) và ký bản phát cho người chơi. Sếp chỉ ký AAB bằng **khóa tải lên** (upload key) trước khi tải lên. Có hai đường; chọn **trước** lần tải AAB đầu tiên, vì sau khi người chơi đã cài thì khóa ký ứng dụng gần như cố định. Google có cho nâng khóa (key upgrade), mỗi năm tối đa một lần, nhưng khóa mới chỉ áp cho máy cài mới; máy đã cài vẫn nhận bản ký bằng khóa cũ ([trợ giúp Google](https://support.google.com/googleplay/android-developer/answer/9842756)).

Kiểm trước: trên máy sếp, `keytool -list -v -keystore <tệp-khóa>.jks` (cần JDK 17). Ra dòng **SHA256** khớp chứng thư bản GitHub (`C4:69:02:E9:70:29:A9:65:93:F4:3C:38:AB:D9:87:11:70:A7:51:9D:90:99:2A:0B:54:66:C7:52:D4:5A:B2:0C`, cũng là `officialCertSha256` trong `config/monika-config.json`) → đi **3A**. Không còn tệp `.jks`, quên mật khẩu, hoặc SHA256 khác → đi **3B**. Không gửi tệp khóa hay mật khẩu cho ai, kể cả vào chat.

### 3A. Còn tệp khóa bản GitHub: tải khóa đó lên (PEPK)
Bản Play và bản GitHub cùng chứng thư. Làm theo trang **App signing**:

1. Trong app vừa tạo: **Test and release** → **Setup** → **App signing** (hoặc **Protected with Play → Play Store distribution → Play app signing**). [CHƯA KIỂM: đường menu theo giao diện 12/2026]
2. Chọn **Use a different key** / **Export and upload a key from Java keystore**.
3. Tải về `pepk.jar` và `encryption_public_key.pem` mà trang đưa.
4. Trên máy sếp chạy lệnh trang hiện ra (dạng dưới, tự thay `<...>`), mật khẩu gõ tay khi được hỏi:

   ```
   java -jar pepk.jar --keystore=<tệp-khóa> --alias=<bí-danh> --output=khoa-ky-ma-hoa.zip --include-cert --rsa-aes-encryption --encryption-key-path=encryption_public_key.pem
   ```

5. Tải `khoa-ky-ma-hoa.zip` lên, bấm **Save**, rồi xóa tệp zip này khỏi máy.
6. Khóa tải lên: dùng luôn tệp `.jks` đó để ký AAB (mục "Ký AAB" ở Bước 1).

### 3B. Không còn tệp khóa: để Google tạo khóa ký ứng dụng
Bản Play có chứng thư riêng, khác bản GitHub. Hai bản vẫn cài song song được vì khác tên gói; save không tự chuyển giữa hai bản (đã vậy từ trước, chuyển bằng Xuất/Nhập save).

1. Ở lần tạo bản phát hành đầu tiên (Bước 6), Play hỏi khóa ký: để mặc định **Google tạo và quản lý khóa** (Google-generated key).
2. Tạo khóa tải lên riêng trên máy sếp (chỉ sếp giữ; mất khóa tải lên thì xin Google đặt lại được, khác khóa ký ứng dụng):

   ```
   keytool -genkeypair -v -keystore aowvn-play-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

   Lệnh hỏi mật khẩu và vài thông tin tên; sếp gõ tay. Cất tệp `aowvn-play-upload.jks` và mật khẩu ở hai chỗ an toàn khác nhau.
3. Ký AAB bằng tệp này (mục "Ký AAB" ở Bước 1). Lần tải AAB đầu tiên, Play ghi nhận nó là khóa tải lên.

### Sau cả hai đường
Trang **App signing** hiện vân tay **SHA-256 của khóa ký ứng dụng**. Gửi số này (không phải bí mật) cho PM. PM điền nó vào dòng `PLAY_OFFICIAL_CERT_SHA256` trong `scripts/play-config.py` (ô chứng thư riêng của bản Play, tách khỏi bản GitHub) rồi dựng lại AAB. Chưa điền thì bản Play bỏ qua tự kiểm, không báo nhầm; đã điền thì bản cài từ nguồn khác bị cảnh báo ở Thư viện. Đi 3B thì điền. Đi 3A thì số này trùng bản GitHub, `scripts/test-play-distribution.py` đang chặn trùng: báo PM sửa test trước khi điền.

Quy tắc của đội (CLAUDE.md): Claude và các phiên khác không tạo, không giữ khóa ký. Khóa tải lên ở 3B do sếp tự tạo trên máy mình.

## Bước 4. Khai báo trong "Set up your app"

Mở **Dashboard** → khối **Set up your app** (Thiết lập ứng dụng). Làm lần lượt từng mục:

### 4.1 Privacy policy (Chính sách quyền riêng tư)
Dán link trang công khai ở Bước 0. Bấm **Save**.

### 4.2 App access (Quyền truy cập ứng dụng)
Chọn **All functionality is available without special access** (mọi tính năng dùng được không cần đăng nhập). Bản Play không có đăng nhập.

### 4.3 Ads (Quảng cáo)
Chọn **No, my app does not contain ads**. App không có SDK quảng cáo.

### 4.4 Content rating (Phân loại nội dung, IARC)
1. **Start questionnaire**. Email: email liên hệ.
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
- **Ảnh khung màn hình khi dịch**: chỉ khi người dùng tự bật và tự chọn nhà cung cấp. [CHƯA KIỂM: cách khai đúng theo biểu mẫu hiện hành]
- **Mã hóa khi truyền**: **Có**. Đã kiểm 23/12/2026: mã app và catalog bản Play không có địa chỉ `http://`; RetroAchievements mặc định `https://`; app nhắm Android 16 và không bật lưu lượng không mã hóa, nên Android chặn mọi kết nối `http://`.
- **Người dùng xin xóa dữ liệu**: điền kênh sếp chốt ở Bước 0.

### 4.8 Store settings
- **App category**: **Entertainment** (Giải trí). [chờ sếp]
- **Contact details**: email ở Bước 0. Website: `https://monika.aow.vn`.

## Bước 5. Hồ sơ cửa hàng (Main store listing)

**Grow users** (hoặc **Store presence**) → **Main store listing**.

1. **App name**: `Aow Monika`.
2. **Short description** và **Full description**: chép từ `docs/play/mo-ta-cua-hang.md` (có bản Việt và Anh). Thay ô "[chờ sếp: danh sách hệ máy]" bằng các hệ **thực sự chơi được ở AAB đang nộp** (đo bằng `python3 scripts/do-chi-so.py --play-systems ...`). Không ghi hệ chưa có.
3. Thêm bản tiếng Anh: **Manage translations** → **Add your own translation** → English (en-US).
4. Ảnh (yêu cầu theo trang trợ giúp của Google):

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

Các câu trả lời trên chỉ đúng với AAB đã qua quét chính sách **ĐẠT** ở Bước 1 (lõi đóng sẵn, không còn lớp tải mã). Lượt dựng 23/12/2026 (`51219633291`, commit `7e0a232`) đã qua quét **ĐẠT**, có mục Giấy phép trong Cài đặt (#845); chưa nộp lần nào. Câu "licenses listed in the app" chỉ đúng khi AAB nộp đã có cả toàn văn giấy phép (PR đang làm); trước đó dùng câu "Source code and licenses are published at https://github.com/aowvn-10diem/aowvn-monika".

Nếu bị từ chối:
1. Đọc kỹ email: chính sách nào, ảnh chụp/màn nào bị nêu.
2. Không nộp lại ngay. Gửi email cho PM để sửa đúng chỗ nêu.
3. Không lách bằng cách ẩn tính năng rồi bật lại từ xa. Play coi đó là vi phạm nặng hơn, có thể khóa tài khoản.
4. Sửa xong: nộp bản mới, hoặc trả lời qua **Policy status** → **Appeal** (khiếu nại) kèm câu giải thích ở bảng trên nếu sếp thấy người duyệt hiểu nhầm.

## Kiểm tra cuối trước khi bấm gửi
- [ ] AAB lấy từ lượt chạy workflow quét **ĐẠT**, SHA-256 khớp, sếp đã tự ký bằng khóa tải lên.
- [ ] Tên gói `com.aow.monika.play`, targetSdk 36.
- [ ] Link chính sách quyền riêng tư mở được không cần đăng nhập.
- [ ] Data safety khớp bản Play (không đăng nhập, báo lỗi tùy chọn).
- [ ] Mô tả chỉ ghi hệ máy có thật trong AAB; không có tên/ảnh game thương mại, không có chữ tải game hay ủng hộ.
- [ ] Ảnh chụp đúng cỡ, không game thương mại.
- [ ] Đủ 12 người thử × 14 ngày liền (tài khoản cá nhân).
