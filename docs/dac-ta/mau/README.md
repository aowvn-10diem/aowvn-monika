# Mẫu manifest cho gói `.monikapatch`

Hai tệp này chỉ để người đọc đặc tả [GHEP-PATCH.md](../GHEP-PATCH.md) hình dung định dạng. Giá trị hash là giả, không phải của game thật. Không có ROM hay patch thật trong thư mục này.

- `manifest-hop-le.json`: đủ trường, đúng định dạng v1. Test G1 phải đọc được.
- `manifest-thieu-truong.json`: thiếu `patchSha256` và `sources` rỗng. Test G1 phải từ chối với thông báo tiếng Việt.

Test zip slip (tên mục `../`) và zip bomb sẽ được viết trong G1 bằng cách tạo zip ngay trong test, không commit tệp nhị phân.
