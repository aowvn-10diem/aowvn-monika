## V215 — Vá từng tệp bên trong ROM NDS (nhận cả bản ROM chưa khai)

- Người làm: Luồng A
- Thiết kế gốc: nghiên cứu 24/12 (cách 3), PM giao [A127]; bổ sung cho `V214-goi-nhieu-ban-rom.md`
- Trạng thái: Nháp. **Đề nghị: chưa làm** (mục 0), PM chốt.

### 0. Kết luận
Làm được, nhưng lợi thêm so với V214 hẹp và phải viết nhiều. Đề nghị dừng cách 3, thay bằng hai việc nhỏ:
1. **ROM bị cắt đuôi hoặc đệm thêm:** app tự đệm `0xFF` (hoặc bỏ phần `0xFF` thừa) về đúng cỡ gói khai rồi kiểm SHA-1 như cũ. Đúng hash mới ghép nên không thêm rủi ro. Tỉ lệ cứu được trên ROM thật [CHƯA KIỂM].
2. **Màn "Chưa phải bản này" hiện mã CRC32 của ROM người chơi** để họ gửi người làm gói thêm vào gói dạng 2.

### 1. Mục tiêu (nếu vẫn làm)
Người chơi có bản ROM gói chưa khai vẫn ghép được khi mọi phần cần sửa giống hệt bản gốc người làm gói dùng.

### 2. Ngoài phạm vi
Hệ máy khác NDS; thêm hoặc bớt tệp; vá bên trong tệp nén NARC (cả NARC tính là một tệp).

### 3. Trả lời bốn câu hỏi
**Chữ của game nằm đâu.** Thường ở tệp trong NitroFS (bảng thoại, phông NFTR, ảnh có chữ, hay gói trong NARC); một phần viết cứng trong ARM9 hoặc overlay (overlay có thể nén BLZ). Tỉ lệ theo game [CHƯA KIỂM]. Vá riêng được: từng tệp NitroFS, ARM9, ARM7, từng overlay (kèm dòng trong bảng overlay), banner.

**Dựng lại ROM phải sửa gì.** Giữ nguyên bố cục; phần mới vừa chỗ cũ thì ghi đè, dài hơn thì nối vào cuối (ARM9 phải ở yên, phần bị đè thì dời). Sửa: FAT, con trỏ và cỡ trong header, bảng overlay, cỡ đã dùng (0x80), dung lượng (0x14), **CRC16 header (0x15E)**. Mã chống sửa: overlay có cờ kiểm hash thì hash nằm trong ARM9, phải đi cùng ARM9. CRC secure area và chữ ký DSi không tính lại; giả lập chạy chế độ DS [CHƯA KIỂM với melonDS trên máy].

**ROM lạ ghép xong kiểm bằng gì.** Không có SHA-1 của cả ROM. Chỉ kiểm được từng phần: hash phần gốc trước khi vá và hash phần mới sau khi vá, cùng 3 ký tự đầu mã game. **Không chứng minh được cả game chạy đúng.**

| Chế độ | Điều kiện thêm | Nhận thêm | Rủi ro |
|---|---|---|---|
| Chặt (mặc định) | mọi mã (ARM9, ARM7, overlay) ngoài gói cũng phải giống | cắt đuôi, đổi banner/header, thêm tệp ngôn ngữ | thấp |
| Lỏng (người làm gói bật) | không | thêm: Rev sửa mã, bản đã vá chống sao chép (khi gói không đụng mã) | có thể lỗi giữa game, không test nào bắt được |

**Trang tạo gói tách tệp.** Đọc ROM gốc và ROM đã Việt hóa, ghép cặp theo đường dẫn (FNT) và số overlay, không theo vị trí; phần khác nhau thành một tệp BPS. Bộ tệp khác nhau thì quay về vá cả ROM. Trang hiện chỉ biết áp bản vá, phải viết thêm bộ tạo BPS. Tổng bản vá > 50% cỡ ROM thì từ chối.

### 4. Bản thử (ROM giả)
`/mnt/project-files/nghien-cuu-mot-patch/v215/thu.py` (ngoài repo). Đạt: bản gốc, cắt đuôi, đệm đầy, đổi banner/mã vùng, thêm tệp đều ghép được và đọc lại đúng; ARM9 dài thêm 40 KB vẫn dựng đúng. Từ chối đúng: tệp chữ khác, game khác, Rev sửa mã (chế độ chặt). Chưa thử game thật, chưa chạy trong app.

### 5. 3DS qua `load/mods/<Title ID>`: rẻ hơn
- Lõi đang dùng (citra libretro) đọc `<save>/Citra/load/mods/<TitleID>/`; với Monika là `filesDir/saves/Citra/load/mods/…`. LayeredFS bật mặc định (đọc từ mã nguồn lõi).
- Gói chỉ cần `romfs_ext/*.bps` và `exefs/code.bps`; lõi tự áp và kiểm CRC32 gốc, **không phải dựng lại ROM**.
- Bẫy: tệp romfs sai CRC bị **bỏ qua im lặng** (game còn chữ chưa dịch); `code.bps` sai thì game không mở. Mod áp cho mọi bản cùng Title ID. Cấm gói chứa tệp nguyên trong `romfs/`.
- App làm được ngay về kỹ thuật: đọc Title ID ở header NCSD/NCCH, giải nén gói vào thư mục trên, tắt bằng cách xóa thư mục. Ước 2 PR. Trang tạo gói cho 3DS thì phải đọc RomFS từ ROM đã giải mã, việc lớn hơn. Chưa thử trên máy [CHƯA KIỂM].

### 6. Bản Play, config
`có`, không tải gì thêm. Config không đổi.

### 7. Chia PR (nếu PM chốt làm NDS)
| # | Phạm vi | Phụ thuộc |
|---|---|---|
| 1 | App Android + PC: đọc NDS, áp gói theo phần, dựng lại ROM, test ROM giả | đặc tả |
| 2 | Trang tạo gói: tách phần, tạo BPS | 1 |
| 3 | `build-pack.py`, `sign-pack.py`, trang ghép web, hướng dẫn | 1 |

### 8. Rủi ro
Không đụng save, phím; ROM gốc giữ nguyên; không thêm lượt gọi Worker. Rủi ro chính: ghép "được" nhưng game lỗi giữa chừng ở chế độ lỏng.
