## Bộ nút giả lập kiểu B "Máy cầm tay Monika"

- Người làm: luồng "Thiết kế lại bộ nút giả lập"
- Thiết kế gốc: mockup https://claude.ai/artifact/GYzBUjvXTrMAqq7msEk9cZ (hàng B)
- Trạng thái: Đã duyệt (sếp chọn B ngày 22/12/2026 và yêu cầu nút có ảnh hiệu ứng nhấn)

### 1. Mục tiêu
Phím ảo nhìn như một máy cầm tay: mặt máy màu kem, nút nổi khối, nhấn vào thấy nút lún và sáng.
Xoay ngang thì nút nằm ở hai tay cầm hai bên, không đè lên hình game.

### 2. Ngoài phạm vi
Đổi mã phím, ánh xạ tay cầm thật, save, menu trong game, màn Thư viện, `ui/theme`, Kirikiri/Ren'Py/game web
(không dùng phím ảo của app), âm thanh khi nhấn.

### 3. Tiêu chí đạt
- [ ] Mỗi loại nút (tròn, viên, nút vai, D-pad, cần) có ảnh riêng cho trạng thái thường và đang nhấn
      (vector drawable `res/drawable/pad_*`, tự vẽ, không dùng ảnh ngoài). D-pad có ảnh nhấn theo từng hướng, đi chéo sáng 2 hướng.
- [ ] Nhấn: đổi ảnh ngay, lún, vòng sáng tỏa rồi tắt. Nhả: về ảnh thường. Thời lượng lấy từ `Monika.motion`;
      tắt "Hiệu ứng lún khi bấm" hoặc máy yếu (OFF) thì chỉ đổi ảnh. Rung giữ như cũ.
- [ ] Dọc: mặt máy bắt đầu dưới khung game, không che hình. Nút vai một hàng; D-pad và cụm nút cùng độ cao.
      Ngoại lệ: hệ đang đặt phím đè lên game (`overlayPad`, NDS dọc) hoặc màn không đủ chỗ dưới khung game thì
      giữ kiểu đè như hiện nay, dùng nút mới nhưng không vẽ mặt máy.
- [ ] Ngang: hai tay cầm hai bên, khung game thu vào giữa đúng tỉ lệ. Máy hẹp không đủ chỗ (hoặc NDS hai màn
      cạnh nhau) thì nút đè lên game như hiện nay, không vẽ mặt máy.
      Đủ chỗ = game còn ít nhất 80% chiều cao so với khi phủ màn: PSP (16:9) và RPG Maker XP/VX/Ace giữ kiểu đè.
      3DS có tay cầm (kèm ZL/ZR) khi hai màn xếp chồng, bố cục khác thì giữ kiểu đè. Ẩn phím thì hình phủ kín màn,
      nút hiện phím tự mờ sau 3 giây và hiện lại khi chạm màn.
- [ ] Đủ hệ: GB, GBA, NDS, SNES, Mega Drive, N64, Dreamcast, PS1, PSP, 3DS, RPG, game Java.
- [ ] Vùng chạm mỗi nút từ 48 dp trở lên, không chồng nhau. Chỉnh vị trí/cỡ, ẩn phím, tay cầm thật vẫn chạy.
      Độ mờ áp dụng khi phím đè lên game; trên mặt máy (không che gì) nút luôn đậm.
- [ ] Mã phím gửi đi không đổi (test hiện có giữ nguyên, không tắt test).
- [ ] Ảnh chụp Robolectric dọc/ngang từng hệ, gồm trạng thái đang nhấn.

### 4. Bản Play
có (mã chung trong `src/main`, module `j2me/`).

### 5. Config
Không đổi.

### 6. Chia PR
| # | Phạm vi | Phụ thuộc | PR |
|---|---|---|---|
| 1 | Ảnh nút, hiệu ứng nhấn, mặt máy dọc, bố cục mới (`MonikaControls`, `GamePadOverlay`) | đặc tả | |
| 2 | Ngang: tay cầm hai bên, thu khung game (`RetroActivity`, `GripPad`) | 1 | |
| 3 | Bàn phím game Java (`j2me/AowMonikaKeypad`) | 1 | |

### 7. Rủi ro
- Vị trí/cỡ phím người chơi đã chỉnh được lưu theo độ lệch so với bố cục cũ: khi đổi bố cục, đặt lại về mặc định một lần
  (chỉ đụng tùy chỉnh phím ảo, không đụng save). Vị trí lưu chung cho dọc và ngang, nên việc đặt lại làm
  một lần ở PR 1; PR 2 không đặt lại nữa.
- PR 2 đổi kích thước khung game khi xoay ngang: phải thử NDS, PSP, 3DS và kiểu hiển thị "bội số nguyên".
- Không thêm lượt gọi Worker.
