# V212 — Đợt Duet: bản Google Play nộp được, cài và dùng dễ hơn

- Người làm: Duet (Opus), nhánh `duet/*`, báo PM ở #337 tiền tố `[Duet → PM]`
- Thiết kế gốc: kế hoạch Play [A65]–[A68], [A95]; đặc tả V203 (#552), V198 (`engines/sources.lock.json`)
- Trạng thái: Sếp chốt chỉ số 22/12/2026 18:26 VN

### 1. Mục tiêu
Người chơi cài app từ Google Play là chơi được game tự có trong vài chạm. Người mới tự làm được ba việc chính (thêm game, chơi, ghép Việt hóa) mà không phải hỏi. Sếp có AAB và hướng dẫn từng bước để đăng.

### 2. Chỉ số (đo 22/12/2026 trên main `93a2b2d`, đếm từ mã, chưa thử máy thật)
| # | Chỉ số | Trước | Mục tiêu | Cách đo lại |
|---|---|---|---|---|
| 1 | Số chạm từ mở app lần đầu tới chơi game GBA đầu tiên | GitHub 7; Play không chơi được | ≤ 4 cả hai bản | Test Robolectric đi hết luồng + bảng bước trong PR |
| 2 | Số hệ máy chơi được ở bản Play; **bắt buộc trước: PSP, NDS, GBA, Java, HTML5, Flash, PS1** (sếp chốt) | 3 (Java, RPG Maker MV, Tyrano) | ≥ 10 | `scripts/do-chi-so.py --play-systems` đếm hệ có lõi trong AAB |
| 3 | Điểm có thể khiến Play từ chối | 3 chặn + 6 nặng/vừa | 0 | `scripts/check-play-apk.py` trên APK tách từ AAB, bảng mục 4 |
| 4a | Chữ ký crash mới trong 30 ngày (bỏ `op-fail`) | 36 | ≤ 18 | `scripts/do-chi-so.py --crash` (đọc issue `crash-moi`) |
| 4b | Crash lúc mở app còn mở | 3 (#739 #753 #756) | ≤ 1 | như trên |
| 4c | Chỗ báo lỗi không có hướng xử lý | 10 | 0 | Test quét chuỗi lỗi qua `UserErrorText` |

### 2b. Lõi cho bộ bắt buộc (bản Play)
| Hệ | Lõi | Giấy phép | Cách phân phối hợp lệ |
|---|---|---|---|
| GBA | mgba (ghim V198) | MPL-2.0 | `.so` đóng sẵn trong AAB |
| PSP | ppsspp (ghim V198) | GPL-2.0+ | `.so` + tài nguyên `assets/` đóng sẵn |
| PS1 | pcsx_rearmed (thêm công thức V198) | GPL-2.0 | `.so` đóng sẵn, BIOS HLE có sẵn trong lõi, không kèm BIOS Sony |
| NDS | melondsds arm64 (thêm công thức), desmume cho armv7 [CHƯA KIỂM cỡ] | GPL-3.0 / GPL-2.0 | `.so` đóng sẵn, firmware dựng sẵn trong lõi, không kèm BIOS Nintendo |
| Flash | Ruffle (bản ghim, có SHA-256) | MIT / Apache-2.0 | JS + wasm đóng trong `assets/` bản Play, không lấy từ CDN. Chính sách Play cho phép mã chạy trong WebView, nhưng đóng sẵn để không phụ thuộc mạng và không bị coi là tải mã |
| Java | J2ME Loader có sẵn | Apache-2.0 | chạy `.jar` người dùng tự có |
| HTML5 | WebView có sẵn | — | chạy tệp người dùng tự có |
| GB/GBC (thêm 23/12, chỉ số 2) | gambatte (ghim V198) | GPL-2.0 | module lõi tải khi cần, không cần BIOS |
| NES (thêm 23/12, chỉ số 2) | fceumm (ghim V198) | GPL-2.0+ | module lõi tải khi cần; đĩa FDS cần BIOS người chơi tự chép, không kèm BIOS Nintendo |

Không đóng kèm BIOS, firmware, game hay link tải nào.

### 2c. Mô hình phân phối lõi (sếp hỏi 22/12: tách module để một lõi bị chặn không kéo cả bộ)
| Phương án | Một lõi bị Play bắt lỗi thì sao | Chính sách | Chi phí | Người chơi |
|---|---|---|---|---|
| A. Một app, lõi đóng sẵn trong gói chính | Phải sửa và nộp lại cả app | Hợp lệ | Thấp nhất | Tải một lần, gói nặng hơn |
| B. Một app, mỗi lõi một module Play Feature Delivery (tải qua Play khi mở hệ đó) | Gỡ riêng module đó ở bản sau, các lõi khác giữ nguyên | Hợp lệ: mã do Play phát. Lemuroid (GPL, đang có trên Play) làm đúng cách này: mỗi lõi một module `lemuroid_core_*`, bản Play bật `useLegacyPackaging` | Vừa: thêm module Gradle cho mỗi lõi | Tải nhỏ, chỉ tải hệ mình chơi |
| C. Nhiều app, mỗi lõi một app riêng | Vẫn chung một tài khoản nhà phát triển: vi phạm cộng dồn vào tài khoản, có thể khóa luôn mọi app | Rủi ro chính sách nội dung lặp lại/spam và app không tự chạy được một mình; app nạp mã của app khác | Cao: tài khoản cá nhân phải thử kín 12 người × 14 ngày **cho từng app**, N trang cửa hàng | Phải cài nhiều app |

**Chọn B**, làm hai bước: (1) PR 2 đóng lõi vào gói chính để có AAB chạy được ngay và thử máy; (2) PR 2b chuyển mỗi lõi sang module tải khi cần, cùng cách tìm tệp (`nativeLibraryDir` + `useLegacyPackaging`), nên `CoreManager` bản Play chỉ thêm bước xin Play cài module. Phương án C không làm: không cô lập được rủi ro vì chung tài khoản, mà tốn thêm thử kín cho từng app. Lõi nào chưa chắc chính sách thì không đưa lên Play. Bổ sung sau bộ bắt buộc: GB/GBC (gambatte), NES (fceumm), 3DS arm64 (citra), PCE (mednafen_pce_fast).

### 3. Ngoài phạm vi
Ký, PEPK, bấm đăng trên Play Console (việc của sếp). Thư viện, `GameDetailScreen`, `ui/theme` (Luồng B), engine/runner sửa lỗi crash đang chơi (Luồng C), ghép/`patch/**` (Luồng A): chỉ báo lỗi tìm thấy cho luồng đó. Không đổi `configVersion`, `versionCode`, `docs/CHANGELOG.md`.

### 4. Tiêu chí đạt
- [ ] Bản Play không còn lớp tải/nạp mã thực thi từ mạng (`CoreManager` bản tải, `SimpleModule`, `PackWorker`, phần tải của `AzaharModule`, `SevenZipNative` bản tải); `check-play-apk.py` có ca đỏ cho từng lớp.
- [ ] Lõi bản Play đóng sẵn theo nguồn ghim V198, mỗi `.so` có SHA-256 khớp tệp khóa, kèm giấy phép và nơi lấy mã nguồn. Không có `snes9x`, `genesis_plus_gx` (nhãn Non-commercial).
- [ ] Catalog Play chỉ còn hệ có lõi; bỏ `archivePasswords`, `adblock`, kênh forum, chữ "xin game".
- [ ] Mọi `.so` trong AAB căn trang 16 KB (kể cả `:j2me`); script kiểm và chặn.
- [ ] Workflow `bundle-play.yml` (chạy tay) dựng AAB, tách APK bằng bundletool, quét, xuất artifact kèm SHA-256. Không đăng, không đọc khóa.
- [ ] Android Lint chạy trên `lintPlayRelease` với bộ kiểm chính sách (mục 8), CI đỏ khi có lỗi mới.
- [ ] Màn chào lần đầu: 3 trang lời thường, nút "Tìm game trong máy" (GitHub) / "Thêm game" (Play), xong là thấy danh sách game có nút Chơi.
- [ ] Không xin quyền nào lúc mở app; quyền thông báo xin khi người dùng bật thông báo bài mới; quyền tệp xin khi bấm tìm game, có câu giải thích trước.
- [ ] `UserErrorText`: mỗi lỗi người chơi gặp có câu nói chuyện gì xảy ra và bấm gì để xử lý; test quét không còn chuỗi `${e.message}` hiện cho người chơi.
- [ ] Ảnh chụp Robolectric màn chào ở dọc, ngang, ngang thấp; chạy được bằng tay cầm (focus đi hết nút).
- [ ] `docs/HUONG-DAN-NGUOI-CHOI.md` và `docs/play/HUONG-DAN-DANG-PLAY.md`; sửa `data-safety.md`, hai bản chính sách quyền riêng tư cho khớp mã.

### 5. Bản Play
`điều chỉnh`: toàn bộ việc này nhằm bản Play. Loại bằng source set/flavor, không bằng config bật từ xa ([A95]).

### 6. Config
Không thêm trường. `scripts/play-config.py` lọc thêm khóa sẵn có. Lõi đóng sẵn khai trong tệp khóa mới `engines/play-cores.lock.json` (core, abi, sha256, nguồn), không nằm trong config.

### 7. Chia PR
| # | Phạm vi | Phụ thuộc | Vùng luồng khác |
|---|---|---|---|
| 0 | Đặc tả này + quy tắc/lint | — | — |
| 1 | `CorePort`/`PackPort` ở main; bản tải sang `src/github`; bản Play nạp từ APK; ca đỏ trong `check-play-apk.py` | 0 | C (runner): hỏi trước |
| 2 | Lõi đóng sẵn bản Play từ build V198 + thêm công thức `pcsx_rearmed`, `melondsds`, `mednafen_pce_fast`; `play-config.py` lọc hệ | 1 | — |
| 2b | Mỗi lõi thành module Play Feature Delivery (tải khi cần), `CoreManager` bản Play xin Play cài module | 2 | — |
| 3 | Căn 16 KB `:j2me`, kiểm căn trang; gỡ đăng nhập chết khỏi Play; xem lại FGS `dataSync` | 0 | C (giải nén): hỏi trước |
| 3b | `.so` dựng sẵn chưa căn 16 KB: `libc++_shared` NDK 22, `liboboe`, mobile-ffmpeg; nâng NDK `:j2me` lên r27+ hoặc gỡ khỏi bản Play | 3 | — |
| 4 | `bundle-play.yml` + bundletool + quét AAB; Android Lint bộ chính sách | 2, 3 | PM đọc từng dòng workflow |
| 5 | Màn chào + xin quyền đúng lúc + danh sách "Chơi ngay" sau quét | 0 | B (Thư viện): chỉ thêm lối vào |
| 6 | `UserErrorText` + sửa 10 chỗ báo lỗi | 5 | B, C: sửa đúng dòng gọi |
| 7 | `scripts/do-chi-so.py` đo lại chỉ số | 0 | — |
| 8 | Hai tài liệu + sửa Data safety/chính sách | 4 | — |

### 8. Quy tắc làm việc và lint
- Theo `CLAUDE.md` và cổng [A105]: CI xanh + Đạt Luồng D + Đạt PM; chỉ PM gộp. PR nháp, tiêu đề có dấu, 1 việc 1 PR.
- Trước push: `./gradlew testDebugUnitTest`. Phiên Duet không tải được Android SDK (mạng chặn `dl.google.com`), nên ghi `[CHƯA KIỂM]` và dựa CI; script Python chạy được tại chỗ thì phải chạy.
- Lint: repo chỉ dùng Android Lint của AGP, không có ktlint/detekt, không thêm công cụ mới. Bật `lint { checkOnly(...) }` cho các mã: `ExpiredTargetSdkVersion`, `ScopedStorage`, `QueryAllPackagesPermission`, `UnsafeDynamicallyLoadedCode`, `ExportedService`, `ExportedReceiver`, `MissingPermission`, `ForegroundServiceType`, `Aligned16KB` (nếu AGP 8.7 có), `abortOnError = true`, chạy ở `lintPlayRelease`.
- Kiểm chính sách tự viết (`check-play-apk.py`) là lớp chặn chính; lint là lớp phụ.
- Mỗi PR mã có test; giao diện có ảnh Robolectric 3 cỡ màn.

### 9. Rủi ro
- Save, phím, bố cục người chơi không đụng. Bản GitHub giữ nguyên hành vi tải lõi.
- Không thêm lượt gọi Worker (bản Play không gọi config từ xa; đo crash đọc issue GitHub).
- Lõi đóng sẵn làm AAB nặng thêm; Play tách theo chip nên máy chỉ tải phần của mình. Engine lớn (Azahar, Kirikiri, RGSS) để đợt sau bằng Play Feature Delivery theo [A67].
- Play có thể vẫn hỏi về J2ME chạy `.jar` qua `DexClassLoader` và giả lập nói chung; ghi chú cho người duyệt trong hướng dẫn đăng.
