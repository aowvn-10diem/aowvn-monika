# Dựng lõi từ nguồn — V198, bước chuẩn bị

Theo [đặc tả đã duyệt](../docs/dac-ta/V198-tu-dung-loi.md) và [PM cho làm PR mã đầu](https://github.com/aowvn-10diem/aowvn-monika/issues/119#issuecomment-6625028499).

Nền lock/provenance + workflow chuẩn bị đã gộp ở #488; hiện có recipe FCEUmm, Gambatte, mGBA và PPSSPP (hai ABI ARM mà APK hiện dựng) và Citra (chỉ arm64-v8a). NDK `22.1.7171670` dùng cùng phiên bản sẵn có của module `libretrodroid`.

| Core | Commit nguồn (từ manifest snapshot V32, đã đối chiếu API/nguồn) | Giấy phép |
|---|---|---|
| FCEUmm | `7a542dab1e87679921962a9f056186eca425c0c2` | GPL-2.0-or-later + giấy phép NTSC kèm theo |
| Gambatte | `d9d6cd06382d1ced30de34d56d3609452323dab1` | GPL-2.0-only (`libgambatte/src/gambatte.cpp` ghi version 2; không dùng nhãn or-later của FCEUmm) |
| mGBA | `7a12d6d4b9acb14c0ae62c9166b6a2f3d08007f6` | MPL-2.0; kèm giấy phép BSD của inih trong gói và toàn bộ nguồn tương ứng |
| PPSSPP | `9366aa7dc2d2fb1f49cde97ffbf5ab434d4d6ff9` | GPL-2.0-or-later + các thông báo bên thứ ba kèm gói/nguồn |

`inventory` liệt kê đủ 22 core, 5 module và Ren'Py/Ruffle/dữ liệu PPSSPP để phát hiện bỏ sót khi config thay đổi. **Chỉ FCEUmm/Gambatte/mGBA/PPSSPP/Citra có recipe/commit được dựng**; 17 core còn lại, toàn bộ module và phần web/phụ trợ chưa có recipe mới. Đây chưa phải hoàn thành chuyển mọi lõi. Muốn thêm core/ABI phải bổ sung lock và recipe trong PR riêng; CLI từ chối trước mạng nếu không có recipe.

Workflow `build-cores.yml` chạy test offline, xuất matrix từ lock (với PR, chỉ lõi có thay đổi so với điểm tách khỏi nhánh đích mới vào ma trận: mục lock hoặc mục `cores` trong config của chính lõi đó; đổi `prepare-core-build.py`, `package-native-symbols.py`, workflow hay toolchain chung thì dựng tất cả; không có gì thì job dựng bỏ qua; không đọc được nhánh đích thì dựng tất cả. Chạy tay `workflow_dispatch` thì dựng tất cả) rồi dựng bằng `ndk-build` (FCEUmm/Gambatte) hoặc CMake/Ninja (mGBA/PPSSPP). Quyền chỉ `contents:read`, không secrets, không job đăng release/config hay job đổi quyền kho. Nguồn checkout đúng SHA, không tự tải submodule/phụ thuộc chưa ghim. Cache NDK/CMake ràng phiên bản/ABI/lock; đầu ra native không lấy từ cache. Tối đa hai job đồng thời, 25 phút/job (Citra 120 phút); lưu artifact 3 ngày.

Chạy offline:

```sh
python3 scripts/test-prepare-core-build.py
python3 scripts/prepare-core-build.py --plan
```

Dựng thật (Linux, cần NDK đúng lock):

```sh
python3 scripts/prepare-core-build.py --core gambatte --abi arm64-v8a \
  --ndk /duong-dan/android-sdk/ndk/22.1.7171670 --out /thu-muc-moi/gambatte-arm64

python3 scripts/prepare-core-build.py --core mgba --abi armeabi-v7a \
  --ndk /duong-dan/android-sdk/ndk/22.1.7171670 \
  --cmake /duong-dan/android-sdk/cmake/3.22.1/bin/cmake --out /thu-muc-moi/mgba-armv7
```

mGBA dùng target `mgba_libretro` trong CMakeLists.txt của đúng commit nguồn; không có Android.mk. Ghim gói SDK CMake `3.22.1`, chuỗi binary `3.22.1-g37088a8` và Ninja `1.10.2` cùng thư mục; sai/thiếu công cụ dừng trước khi checkout. Dùng toolchain NDK, API 26, `c++_static`, `RelWithDebInfo`; tắt giao diện desktop/phụ thuộc tùy chọn (video, Lua, tệp nén) vì app đã giải nén ROM trước khi nạp. Gói cài được strip, ELF gốc còn ký hiệu được giữ riêng; BuildId phải khớp. Không đổi tùy chọn lõi hay dữ liệu game trong app.

PPSSPP theo [PM](https://github.com/aowvn-10diem/aowvn-monika/issues/119#issuecomment-6646860130): core arm64 buildbot kiểm ngày 05/11 có chuỗi phiên bản `9366aa7`, giải được SHA đầy đủ như bảng; kho nguồn đúng là `hrydgard/ppsspp` theo rules của libretro-super. Recipe ghim 17 submodule (kể cả lồng), đối chiếu từng gitlink/URL/SHA trước khi tải; 9 module frontend/test/Apple không dùng được để trống, gặp gitlink ngoài danh sách thì dừng. OpenXR SDK vẫn cần header dù tắt VR. FFmpeg được biên dịch từ nguồn vendored trong commit này, không liên kết gói FFmpeg dựng sẵn.

Dựng PPSSPP bằng lệnh mẫu mGBA ở trên, thay `--core ppsspp` và dùng thư mục kết quả mới. Giữ NDK/API/CMake/Ninja đã ghim, target `ppsspp_libretro`, C++17, thư viện C++ tĩnh, RelWithDebInfo; tắt frontend/test/VR/Discord và cache compiler. ELF nguồn phải có cả `.debug_info`/`.symtab`; thiếu thì dừng, không nhận ký hiệu dynamic-only làm kết quả. Thư viện cài được strip riêng, symbols giữ BuildId tương ứng. Danh sách thư viện hệ thống đồ họa chỉ áp dụng PPSSPP; kiểm phụ thuộc của ba core cũ giữ nguyên.

Nguồn PPSSPP gồm archive cây chính và từng submodule, prefix theo đúng đường trong cây; giải các archive cùng thư mục là có nguồn tương ứng. ZIP cài mang 62 tệp thông báo giấy phép, SOURCE, manifest/hash và NEEDED; nguồn/recipe/lock/symbols ở các artifact riêng của cùng job. Chạy game, tùy chọn, save/rollback và giải lại crash cũ bằng symbols mới [CHƯA KIỂM]; không coi việc ghim nguồn là đã sửa nguyên nhân crash.

Mỗi artifact có ZIP cài với .so ở gốc, manifest hash/kích thước, SOURCE, LICENSES, NEEDED; nguồn tương ứng `git archive`, recipe + lock, ký hiệu ELF cùng BuildId và provenance/hash cho các tệp. Kiểm ELF class/machine/ET_DYN, phụ thuộc NDK cho phép, đủ 25 hàm libretro, BuildId; không sửa tracked source khi dựng. Các recipe không có bản vá/phụ thuộc binary tải ngoài; chỉ PPSSPP và Citra có submodule nguồn đã ghim. Repo, ID recipe và tệp/nhãn giấy phép được ràng với từng core trong mã; đường Android.mk cố định của Gambatte nằm ở `libgambatte/libretro/jni/`, không nhận đường/lệnh build tự do từ lock.

Snapshot PPSSPP [cores-ppsspp-1](https://github.com/aowvn-10diem/aowvn-monika-packs/releases/tag/cores-ppsspp-1) đã được người vận hành đăng bằng [run42056315132](https://github.com/aowvn-10diem/aowvn-monika/actions/runs/42056315132) trên main574235295a71a22da9944a64f36b5e92b6db37b8 (prerelease). Đã tải công khai không credential, HTTP200 cho hai ZIP cài và tệp nguồn/symbols/checksum; hash/kích thước khớp manifest, SHA256SUMS và digest metadata release. Nguồn 18 archive/17 submodule, 62 notice (hai placeholder rỗng của Zstd upstream), ELF/libretro và symbols debug có BuildId khớp gói cài.

| ABI | ZIP cài (byte) | SHA256 ZIP cài | BuildId |
|---|---:|---|---|
| arm64-v8a | 7632961 | `336f6bfe825950dc1eff5d503cc89cb7d0963a671ca362496c4d9550675b4119` | `dd1e9133155a869785d2e1ffd35789a93f6eaaa7` |
| armeabi-v7a | 7271632 | `194c8b3cc8b6b35d8750dff46c8ac6262fa21d5a8837a3d87be53b43014400da` | `5fa7608ea827b868f4dbb55098352e719a6598ef` |

Config PSP dùng `cores.ppsspp.artifacts[abi]`, version `cores-ppsspp-1` và URL bất biến của release này, thay bản `latest`/version `1`. Version mới làm core cũ được cài lại theo giao dịch/hash khi mở game PSP tiếp theo; lỗi giữ tệp đã cài. MinVersionCode giữ nguyên. Bản này kiểm toàn vẹn đường cài; chạy game, tùy chọn, save/rollback trên máy thật và giải crash cũ bằng symbols mới [CHƯA KIỂM]. Không coi ghim nguồn/hash là đã sửa nguyên nhân crash. `systemFiles` PPSSPP.zip cùng các tùy chọn/audio/perf giữ nguyên; dữ liệu phụ trợ chưa được ghim trong thay đổi này.

Theo [PM giao workflow đăng PPSSPP](https://github.com/aowvn-10diem/aowvn-monika/issues/119#issuecomment-6648689942), `publish-ppsspp.yml` chỉ nhận `workflow_dispatch` từ `main` của repo chính; PM chạy sau duyệt/gộp. Đầu vào là số snapshot mới (1–9 chữ số, không số 0 ở đầu), tạo `cores-ppsspp-<số>` trong repo packs. Kiểm cả release lẫn tag trước build và trước đăng; lỗi quyền/mạng thì dừng. Không ghi đè, xóa hay dùng lại số, kể cả khi upload lỗi để lại release nháp. Workflow nguồn vẫn chỉ có `contents:read`; hai bước kiểm/đăng tham chiếu secret `PACKS_TOKEN` đã có, không thay giá trị hay quyền secret.

Workflow dựng lại hai ABI bằng đúng recipe/lock đã duyệt. Sau kiểm checksum/provenance/main SHA, mỗi ABI có ZIP cài, ZIP symbols debug cùng BuildId và ZIP nguồn chứa cây chính + 17 submodule, recipe/lock/provenance/checksum. Release mới được tạo nháp, tải đủ các tệp rồi mới chuyển thành **prerelease**, không đánh dấu latest. Bảng trong run summary và release notes in **SHA256/kích thước ZIP cài theo ABI**, không lấy digest của artifact Actions thay hash core. `manifest.json` và `SHA256SUMS` ghi tệp thực; giữ nguồn/symbols bên cạnh để giải crash. Kiểm offline: `python3 scripts/test-source-snapshot.py` (không mạng/đăng; script dùng chung `source-snapshot.py --core ppsspp|citra`). Cần PM dispatch và kiểm URL/tải thật trước PR config; khả năng chạy game/máy thật vẫn [CHƯA KIỂM].

## Citra (#783)

Mục tiêu: có bản dựng kèm BuildId và ký hiệu để giải crash `libcitra_libretro_android.so` (xem [đặc tả](../docs/loi/citra-con-lai-1911.md)). **Chưa đăng gói và chưa đổi config**: app vẫn tải Citra từ buildbot.

- Nguồn `libretro/citra` commit `ffd1281b76c0bc1ef3f71c711eed8f2a2b8d1ad3`, GPL-2.0-or-later; ghim 33 submodule (kể cả lồng) theo gitlink. Hai nhánh lồng của cubeb (`googletest`, `cmake/sanitizers-cmake`) để trống vì đã tắt test và sanitizer. CMake của upstream bắt buộc có đủ submodule cấp một, kể cả phần không biên dịch.
- Toolchain riêng: NDK `29.0.14206865` (cần C++20), API 21 như CI của upstream (API 26 lỗi biên dịch ở `strerror_r`), CMake/Ninja như các lõi khác. `Release -O3` có ThinLTO cho mã trong `src/` như upstream, thêm `-g`: ELF giữ đủ debug info, gói cài được strip. LTO chỉ bật được với `ANDROID_USE_LEGACY_TOOLCHAIN_FILE=OFF` (toolchain kiểu cũ làm phép thử IPO chạy nhầm armv7); recipe dừng nếu CMake không báo `LTO enabled`.
- So với bản buildbot ngày 21/12 cùng commit (đo trên máy dựng thử): danh sách symbol export giống hệt, gói đã strip lệch 0,2% (31.574.232 so với 31.502.656 byte), chủ yếu do đường dẫn nguồn nhúng trong mã khác nhau. BuildId khác nhau nên ký hiệu này **không** giải được crash của bản buildbot.
- `soundtouch` tải từ bản sao `azahar-emu/soundtouch` vì codeberg hay trả 429; SHA ghim nên nội dung không đổi.

```sh
python3 scripts/prepare-core-build.py --core citra --abi arm64-v8a \
  --ndk /duong-dan/android-sdk/ndk/29.0.14206865 \
  --cmake /duong-dan/android-sdk/cmake/3.22.1/bin/cmake --out /thu-muc-moi/citra-arm64
```

Đăng gói: `publish-citra.yml` cùng khung `publish-ppsspp.yml` (chỉ `workflow_dispatch` từ `main`, số mới, prerelease `cores-citra-<số>` trong repo packs, không ghi đè). Workflow tự dựng lại `arm64-v8a`, kiểm checksum/provenance/toolchain/BuildId rồi đăng ZIP cài, ZIP symbols debug và ZIP nguồn GPL. Dùng secret `PACKS_TOKEN` đã có, không thay giá trị hay quyền.

Trước PR config phải có bằng chứng lõi khởi động được: chạy tay `citra-emulator.yml` trên `main` với mã lượt `build-cores` còn artifact Citra. Máy ảo `x86_64` API 30 (dịch ARM) cài APK debug, nạp lần lượt lõi buildbot (đối chứng) và lõi tự dựng, mở game từ secret `TEST_GAME_3DS`. Đạt khi lõi được nạp, game lên khung đầu, sống thêm ít nhất 60 giây không lỗi. Nếu cả hai bản đều hỏng thì máy ảo không đủ để kết luận; khi đó mới xét 1 lượt Firebase máy arm64 thật (PM duyệt trước).

## Bản vá của Monika cho lõi NDS (`engines/patches/melondsds/`)

melonDS DS giữ hai bản chép đầy đủ của ROM trong RAM, thêm một bảng tra JIT 64 MB và vùng mã JIT 32 MB được ghi kín lúc khởi động dù hầu như không dùng. Hai bản vá:

- `libretro-rom-mmap.patch`: giao đường dẫn ROM cho melonDS thay vì một bản chép.
- `melonds-it-ram.patch`: ánh xạ ROM từ tệp (`MAP_PRIVATE`, trả lại cho hệ thống được khi thiếu RAM; không dùng với thẻ nhớ rời), bảng tra JIT lưu dạng "số 0 là trống" nên phần chưa dùng không tốn RAM, xóa JIT bằng cách trả trang thay vì ghi kín.

Đo trên máy tính (x86-64, cùng hình và tiếng từng khung, ô lưu hai bản đọc được của nhau, save pin giống hệt): RAM khi chơi ROM 256 MB 647 MB còn 32 MB, đỉnh 926 MB còn 102 MB. Máy ảo Android 14 (lượt đo 53284021004, bản 0.8.37 và bản này): ROM 256 MB 765 MB còn 152 MB, đỉnh 1193 MB còn 341 MB; ROM nhỏ 253 MB còn 150 MB. Điện thoại thật: [CHƯA KIỂM]. Đo lại bằng `do-giai-lap.yml` với `loi_luot` = mã lượt chạy `build-cores.yml`.

Sửa bản vá thì ghi lại `sha256` trong `sources.lock.json`. Script áp bản vá thành commit trong cây nguồn tạm nên gói nguồn kèm theo (GPL) đúng là mã đã dựng. Bản dựng dùng `Release` (có LTO như upstream) thay vì `RelWithDebInfo`.
