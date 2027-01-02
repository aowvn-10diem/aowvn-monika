# Monika PC

Bản Windows của AowVN Monika. Đặc tả: `docs/dac-ta/V213-monika-pc.md`. Đây là bản dựng Gradle riêng, không ảnh hưởng app Android.

- Test và chụp màn hình: `./gradlew -p pc test` (ảnh ở `pc/build/anh-chup`).
- Đóng gói (chỉ trên Windows, cần Python, Pillow, 7z và objdump của MinGW): `python pc/dong-goi/chuan-bi-retroarch.py` rồi `gradlew.bat -p pc createReleaseDistributable`, rồi `tao-lop.py` và `dich-thang/dich.py dich` (cần Visual Studio C++) như trong `monika-pc.yml`. Bản giao cho người dùng là bản release: ProGuard bỏ phần thư viện không dùng (luật ở `pc/giu-lai.pro`, không đổi tên lớp để nhật ký lỗi vẫn đọc được).
- Lõi tải thêm: `goi-loi.py` tách từng lõi từ gói RetroArch đã ghim, kèm giấy phép và nguồn; workflow `publish-cores-windows.yml` đăng lên kho packs khi PM bấm chạy.
- Workflow `monika-pc.yml` làm đủ các bước trên và tự mở game thử.
- `pc/dong-goi/kiem-cua-so.ps1`: mở tệp `.exe` ở tỉ lệ 100 đến 200%, kiểm màn chào, góc bo, kéo, xếp sát mép, phóng to, F11 và chỗ đã nhớ. Ảnh ở artifact `monika-pc-anh-kiem`.
- Bộ cài: `cai-dat.iss` (Inno Setup, có sẵn trên máy dựng của GitHub), cài cho riêng người dùng. `kiem-bo-cai.ps1` cài, nâng cấp và gỡ thử. Không bao giờ đổi `AppId`.

Khung app: `Shell.kt` (thanh trái, phím tắt, tay cầm), `WindowPlace.kt` (chỗ và cỡ cửa sổ), `Windows.kt` (hàm của Windows). Màn mới: thêm vào `enum Page`. Ô bấm được dùng `Modifier.tap` để có sẵn chuột, phím và tay cầm.

Cửa sổ bo góc và màn chào ([V217](../docs/dac-ta/V217-monika-pc-khung-choi.md)): `WindowFrame.kt` (nói chuyện với Windows: kéo, giãn, xếp mép, toàn màn hình), `FrameUi.kt` (vẽ góc, bóng, ba nút), `Splash.kt` và `SplashArt.kt` (tranh vẽ bằng mã). Cài đặt có nút quay về khung của Windows. CI in ảnh chụp vào nhật ký bằng `dong-goi/in-anh.py`.

Chơi trong khung (V217): `pc/khung/khung.c` là tiến trình chạy lõi libretro, dựng bằng `dong-goi/dung-khung.py` (MinGW); giao thức ghi ở đầu tệp. `CoreSession.kt` nói chuyện với nó, `PlayControl.kt` lo phím, tay cầm và menu, `PlayScreen.kt` cùng `PlayMenu.kt` vẽ. Save ở `StateFile.kt`, phím ở `GameKeys.kt`, game Java ở `JavaStage.kt`. `RetroArch.kt` chọn mở trong khung hay bằng RetroArch. Kiểm thật: `dong-goi/kiem-khung-choi.py`.

Tốc độ khung chơi: hình đi qua vùng nhớ chung ba ô (`SharedFrames.kt`, phần "Vùng nhớ chung" của `khung.c`); game chạy theo nhịp màn khi hai nhịp gần bằng nhau và tiếng đổi nhịp lấy mẫu theo; tay cầm đọc ở luồng riêng. Mỗi lần chơi ghi số đo vào cuối `nhat-ky/lan-choi-cuoi.txt` (`PlayStats.kt`): máy nào bị giật thì đọc ba dòng đó trước. So hai bản trên cùng một máy Windows: `dong-goi/do-toc-do.py` (lõi đo `khung/loi-do.c`, loa giả `khung/loa-gia.c`, không cần game). Kiểm riêng `khung.c`, chạy được cả trên Linux: `dong-goi/test-khung.py`.

Chạy thẳng, không cần máy Java ([V217, mục 11](../docs/dac-ta/V217-monika-pc-khung-choi.md)): CI dịch app bằng GraalVM (`dich-thang/dich.py`) rồi chạy mọi bài kiểm trên tệp `.exe` đó. Lúc lập trình vẫn chạy trên máy Java bằng Gradle như thường. Dùng thêm thứ gì được gọi bằng tên (reflection, tệp đi kèm, serialization) thì thêm vào `dich-thang/khai/` và thêm bước vào `di_vong` trong `dich.py`.

Game Java ([V217, mục 12](../docs/dac-ta/V217-monika-pc-khung-choi.md)): mặc định chạy bằng nano_j2me, một lõi trong `monika-khung`, dựng bằng `dong-goi/dung-nano.py`. `JavaEngine.kt` chọn trình chạy, `JavaSaves.kt` chuyển save giữa hai trình. Máy Java (`MonikaGame.exe`) là dự phòng, cũng là phần duy nhất còn cần máy Java. Nó đọc lớp từ kho dựng sẵn (`ClassArchive.kt`). Kho ghi đường dẫn tuyệt đối và giờ sửa của tệp `.jar`, nên không đóng gói theo được: gói chỉ mang danh sách lớp (`dong-goi/tao-lop.py`), bộ cài gọi `MonikaGame.exe --ghi-kho`, bản `.zip` thì app tự dựng sau khi mở 20 giây. Không có kho game vẫn chạy, chỉ mở chậm hơn.

Mở trang một game là bắt đầu chuẩn bị (`RetroArch.prepare`): đọc trước lõi và ROM, giải nén `.zip` (`Unpacked.kt`), game Java thì mở sẵn tiến trình rồi chờ bấm Chơi (`JavaPlayer.prepare`).

Trang chủ: `Feed.kt` (đọc feed aow.vn, bản lưu), `HomePage.kt` (nối dữ liệu), `HomeScreen.kt` (giao diện), `RemoteImage.kt` (ảnh). Các mục và thứ tự lấy từ `home` trong `config/monika-config.json`. Bấm bài thì mở trình duyệt.

Thư viện: `LibraryScreen.kt` (tìm, lọc, xếp), `GamePage.kt` (trang một game), `GameScanner.kt` (quét nhiều thư mục), `PlayLog.kt` (lượt chơi), `SaveSlots.kt` (chỗ save).

Ảnh bìa: `Covers.kt`. Bài aow.vn khớp tên thì lấy ảnh bài (khi bài viết đang bật), không thì ảnh trong kho libretro-thumbnails theo `boxArt` của config. Phần so tên dùng thẳng `GameName.kt` và `BoxArts.kt` của Android.

Báo bản mới: `Update.kt` đọc mục `pcApp` trong config có chữ ký ở monika.aow.vn, tối đa một lần mỗi ngày, chỉ ở bản dựng từ kho chính. Phát hành bản mới thì tăng `tenPhienBan` và `maPhienBan` trong `pc/build.gradle.kts`. Phát hành: gộp vào `main`, PM chạy workflow `release-pc.yml`, xem lại bản nháp rồi đăng, sau đó thêm `pcApp` vào config.
