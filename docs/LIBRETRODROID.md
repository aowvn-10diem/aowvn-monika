# LibretroDroid nhúng (GPLv3)

Module `:libretrodroid` lấy source làm nền từ Swordfish90/LibretroDroid tag `0.14.0` (GPLv3), thay cho bản AAR từ JitPack. Đây không còn là bản chép nguyên: dự án đã thêm RetroAchievements và các chỉnh sửa V89 được liệt kê dưới đây. Lý do nhúng source ban đầu là thêm RetroAchievements trong game (cần đọc bộ nhớ lõi + chạy `rcheevos` mỗi khung hình) — API gốc không có.

## Nguồn đã chép
| Phần | Nguồn | Commit |
|---|---|---|
| `libretrodroid/` (gốc) | Swordfish90/LibretroDroid | tag 0.14.0 |
| `src/main/cpp/oboe/` | google/oboe (nhánh 1.5-stable), bỏ `samples/ tests/ docs/ apks/ apps/` (`apps/` chứa gradle-wrapper.jar lạ làm hỏng bước kiểm wrapper của CI) | `b15f5e39c01a7ada306d959e5129620b145fb8b4` |
| `src/main/cpp/rcheevos/` (`include/`, `src/`, `LICENSE` MIT) | RetroAchievements/rcheevos, tag **v12.5.0** (commit `1433173220a7eaede6a9ed7a18e94117be1821e0`). Plan cũ ghi `f87c0de` nhưng commit đó không có trên remote → dùng bản phát hành mới nhất; API `rc_client` vẫn như plan. | `1433173` |
| `src/main/cpp/libretro/libretro-common/` | libretro/libretro-common | `b0c348ea5543c4d7fb0bc479258aa6988b20c0c9` |

## Sửa so với bản gốc
- `build.gradle`: bỏ `maven-publish`; `compileSdk 35`, `minSdk 26`, `ndkVersion 22.1.7171670` (cùng NDK với `:j2me`), CMake 3.22.1, chỉ dựng `arm64-v8a` + `armeabi-v7a`; `lifecycle-runtime-ktx` lên 2.8.7.
- `AndroidManifest.xml`: bỏ thuộc tính `package` (đã có `namespace`).
- CI: các workflow cài thêm `cmake;3.22.1` cạnh NDK 22.1.
- `CMakeLists.txt`: biên dịch rcheevos (glob `rcheevos/src/**/*.c`, bỏ `rc_client_raintegration.c`), `-DRC_CLIENT_SUPPORTS_HASH`.
- V89 (#204, merge `be45e327b6448c939f1bc185ffe307dc31c3a776`): thêm tiến độ `loadGameFromPath` qua callback native/JNI (`libretrodroid.cpp`, `libretrodroid.h`, `libretrodroidjni.cpp`, `LibretroDroid.java`); `GLRetroView`/`GLRetroViewData` hỗ trợ callback trạng thái và khởi tạo tùy chọn trên GL thread, rồi xếp việc destroy sau khi nạp. Bằng chứng: [PR #204](https://github.com/aowvn-10diem/aowvn-monika/pull/204).
- Tối ưu 02/01/2027 (PR mượt và ít văng):
  - **Tiếng** (`audio.*`): bộ đệm có khóa riêng và dựng trước khi mở loa; rút tai nghe, loa không mở được, tua 4x không còn làm văng game. Lõi đổi tần số tiếng giữa game (`SET_SYSTEM_AV_INFO`) được theo. Lõi gửi tiếng từng mẫu nghe được.
  - **Nhịp** (`fpssync.*`): màn 60 Hz khựng thì đuổi lại giờ thật nếu máy dư sức; màn lên hình chậm mà lõi nhẹ thì game vẫn đủ tốc độ và đủ tiếng; màn 90, 120 Hz quá tải không còn bỏ nửa số hình; màn đổi tần số quét lúc đang chơi thì nhịp đổi theo (`setRefreshRate`).
  - **Bỏ hình thừa**: tua nhanh chỉ vẽ khung cuối và báo lõi qua `GET_AUDIO_VIDEO_ENABLE`. `SET_AUDIO_BUFFER_STATUS_CALLBACK` và `SET_MINIMUM_AUDIO_LATENCY` cho lõi tự bỏ hình khi sắp hụt tiếng (PS1 ở mức máy yếu).
  - **RAM**: ROM từ 16 MB trở lên ánh xạ thẳng từ tệp (`Utils::GameData`), không còn hai bản trong RAM lúc nạp.
  - **Khóa**: phím, cần và chạm giữ `coreLock` như `step()`, hết đọc vùng nhớ đã trả khi bấm đúng lúc game tạm dừng.
- **Test native**: `libretrodroid/src/test/native/chay.sh` biên dịch phần C++ cho máy tính, thay GL, loa và lõi bằng bản giả, chạy dưới ASan và TSan (CI: `libretrodroid-test.yml`). `chay.sh loi <lõi.so> <rom> <giây> <Hz> <tốc độ> [tùy chọn=giá trị]` chạy lõi thật dựng cho máy tính để so tùy chọn lõi.
- **Đo trước và sau**: `do-giai-lap.yml` chạy khi PR sửa `:libretrodroid` hoặc cấu hình; đọc bảng ở phần tóm tắt của lượt chạy.
- Quy ước: mọi sửa trong mã nguồn đặt chú thích `Aow Monika:` để dễ gộp khi nâng cấp bản gốc.

## Kế hoạch tiếp
Xem `docs/plan-retroachievements.md` giai đoạn 2 (mục 2.2 rcheevos → 2.7). Bước 2.1 ghi trạng thái lúc nhập module ban đầu. Main hiện tại đã có thay đổi native/JNI cho V89 (#204), liệt kê ở mục sửa đổi bên trên; nội dung này không phải bước kế tiếp của kế hoạch rcheevos.

## Bỏ bản sao ROM trong RAM (`romshare.h`)
Lõi có `need_fullpath=false` chép nguyên ROM vào bộ nhớ riêng rồi giữ tới hết ván (melonDS DS giữ hai bản). Ngay sau `retro_load_game` và sau mỗi lần chơi lại, LibretroDroid dò các vùng nhớ lớn, tìm bản sao khớp tệp ROM và thay từng đoạn giống hệt bằng ánh xạ riêng của tệp. Lõi không biết gì: địa chỉ giữ nguyên, ghi vào vẫn được và chỉ sửa bản trong RAM. Log: `rom-share freed_mb=… took_ms=…`.

Không làm khi: ROM dưới 8 MB; game nằm trên thẻ nhớ hay USB (rút ra giữa ván là sập); Android 10 trở xuống với vùng do jemalloc cấp (jemalloc giữ lại vùng đã trả và coi là toàn số 0). Test: `nap_rom_loi_giu_ban_sao_khong_ton_ram`.
