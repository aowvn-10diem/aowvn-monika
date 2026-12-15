# Hướng dẫn: tìm ROM đúng hash để ghép bản Việt hóa

Bản Việt hóa chỉ ghép được vào đúng một bản ROM. Vì vậy Monika nhận diện ROM bằng **mã hash** (dấu vân tay của tệp), không nhận diện bằng tên tệp.

## Khi nào bạn cần làm việc này
Bạn mở một gói bản Việt hóa bằng Monika, nhưng Monika chưa tìm thấy ROM phù hợp trong máy. Màn hình "Cần ROM" sẽ hiện:
- **Tên gợi ý** của game (ví dụ `Tên game (USA).sfc`),
- **Hash cần khớp** (CRC32 và/hoặc SHA-1, có thể có kích thước tệp).

## Các bước
1. Ghi lại hash trong màn "Cần ROM".
2. Tìm bản ROM của game trên máy hoặc nơi bạn lưu game. Bạn tự tìm ROM hợp pháp từ nguồn bạn có quyền dùng. Monika không cung cấp link tải ROM.
3. Đặt tệp ROM vào một thư mục bạn đã cấp cho Monika (hoặc để sẵn trong Thư viện).
4. Quay lại Monika và chọn **Quét lại**. Monika băm tệp và so với hash cần khớp.
5. Khi khớp, Monika ghép bản Việt hóa và thêm game vào Thư viện. Tệp ROM gốc được giữ nguyên.

## Xem hash của một tệp
Khi tính năng xem hash có sẵn, mở tệp trong Monika và chọn **Xem hash**. Bạn cũng có thể dùng công cụ băm có sẵn trên máy, nhưng phải so đúng thuật toán (CRC32 hoặc SHA-1) với hash trong màn hình.

## Vì sao phải đúng hash
- Sai một byte thì bản vá ghép ra game bị lỗi hoặc không chạy. Monika từ chối ghép khi hash không khớp, để tránh hỏng game.
- Hai bản ROM khác vùng (USA, Europe, Japan) có hash khác nhau. Dùng đúng bản vùng mà bản Việt hóa khai báo.
- Một số ROM có header thêm vào (SNES, NES). Monika tự xử lý header theo đặc tả, bạn không cần cắt header bằng tay.

## Lưu ý an toàn
- Không đưa ROM vào thư mục chia sẻ công khai.
- Monika không gửi ROM hay hash của ROM ra ngoài máy bạn.
- Monika không bao giờ ghi đè tệp ROM gốc.
