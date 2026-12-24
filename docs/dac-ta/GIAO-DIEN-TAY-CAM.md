# Giao diện tay cầm tự làm và gói `.monikaskin`

- Yêu cầu: chủ dự án, 24/12/2026
- Trạng thái: đang duyệt (#908)

### 1. Mục tiêu
Người chơi tự dời, đổi cỡ, đổi màu, đổi ảnh từng nút, nền và màn hình game trên mọi hệ máy, nhờ AI vẽ bộ nút từ ảnh mẫu và câu lệnh có sẵn, rồi gói lại để chia sẻ.

### 2. Ngoài phạm vi
Kho gói trên mạng; tách hai màn hình NDS và 3DS; dời màn hình của RPG Maker XP, VX, Ace (cửa sổ SDL phủ kín).

### 3. Định dạng gói
Tệp zip gồm `skin.json` và ảnh, tên tệp phẳng `[a-z0-9_-].(png|jpg|webp)`.

| Trường | Nghĩa |
|---|---|
| `format` | Số định dạng, hiện là 1. App từ chối số lớn hơn, bỏ qua trường lạ. |
| `name`, `author` | Tên gói, người làm |
| `images` | Ô hoặc nút → tệp ảnh. Thêm `:down` là ảnh lúc nhấn. |
| `colors` | Ô hoặc nút → `#RRGGBB`. `*` là mọi nút. |
| `plain` | Nút không vẽ chữ |
| `views` | `<hệ>/doc`, `<hệ>/ngang`; `*` là mọi hệ máy (chỉ lấy nền) |
| `views.*.places` | Nút hoặc `screen` → `x`, `y` (tâm, theo tỉ lệ màn), `w`, `h` (theo cạnh ngắn), `alpha`, `hidden` |

Ảnh của một nút được tìm theo tên nút, rồi theo ô chung (`face-top`, `pill`, `shoulder`...), nên một bộ 9 ảnh dùng được cho mọi hệ máy.

### 4. Bộ nút AI
Một ảnh vuông lưới 3 x 3 trên nền `#FF00FF`, không chữ. App loang màu nền từ viền ảnh (AI hay vẽ lệch màu), gom mảng theo tâm vào từng ô, rồi tự vẽ chữ. Mẫu và câu lệnh: `assets/pad-skins/prompt-*.txt`, `SkinTemplate.kt`.

### 5. An toàn khi nhập gói
Giới hạn 40 MB mỗi gói, 12 MB mỗi ảnh, 200 tệp. Tên có đường dẫn bị bỏ qua. Mọi ảnh phải giải mã được trước khi gói được dùng; hỏng thì xóa sạch thư mục tạm. Gói không chứa mã chạy.

### 6. Tiêu chí đạt
- Mở trình chỉnh, không nút nào nhảy chỗ hay mất, 11 bố cục, dọc và ngang (`captureMatches*`).
- Nút theo gói gửi đúng mã phím như nút mặc định (`skinnedButtonsSendSameKeysAsDefault`).
- Kéo, chụm, hoàn tác, lưu, hủy, xuất rồi nhập lại y hệt (`PadEditorTest`).
- Ảnh mẫu tự nó cắt ra đủ 9 nút; ảnh lệch ô hoặc lệch màu nền vẫn cắt được (`PadSkinTest`).

### 7. Bản Play và config
Bản Play: có, không thêm lượt gọi mạng nào. Config: không đổi.

### 8. Chia PR
Một PR: giả lập libretro, 3DS, RPG Maker, xưởng tay cầm, và hình nút + nền cho bàn phím game Java (`J2mePadSkin.kt` đưa gói sang `AowPadSkin` của `:j2me`; vị trí phím Java vẫn do trình sửa phím sẵn có giữ).

### 9. Rủi ro
Vị trí phím người chơi đã chỉnh ở bản cũ giữ nguyên khi chưa dùng gói, và là điểm xuất phát khi mở trình chỉnh. Save không bị đụng.
