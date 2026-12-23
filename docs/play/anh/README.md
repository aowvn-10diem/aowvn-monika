# Ảnh hồ sơ cửa hàng Google Play

| Tệp | Dùng ở Play Console | Cỡ |
|---|---|---|
| `icon-512.png` | **Main store listing** → App icon | 512×512, PNG không trong suốt |
| `anh-bia-1024x500.png` | **Main store listing** → Feature graphic | 1024×500, PNG không trong suốt |
| `cua-hang-1` … `cua-hang-5` `.png` | **Main store listing** → Phone screenshots, đúng thứ tự số | 1080×1920, PNG không trong suốt |

Dựng lại icon và ảnh bìa: `python3 scripts/tao-anh-cua-hang.py` (cần Pillow). Nguồn: các tệp `nguon-*.webp` (cáo kính lỏng, chữ Monika, ảnh nền của logo "Cáo sau tay cầm"), phông Manrope của app. Ảnh không có tên, ảnh hay nhân vật của game nào, và không ghi tên hệ máy có nhãn hiệu (Nintendo, Sony…).

## Ảnh chụp màn hình
| Tệp | Màn |
|---|---|
| `cua-hang-1-thu-vien.png` | Thư viện có game, khung "Tiếp tục chơi" |
| `cua-hang-2-trang-game.png` | Trang game |
| `cua-hang-3-ghep-viet-hoa.png` | Ghép bản Việt hóa |
| `cua-hang-4-tay-cam-ao.png` | Cài đặt, mục Tay cầm ảo |
| `cua-hang-5-thu-vien-toi.png` | Thư viện, giao diện tối |

Tên game tự đặt, bìa do test tự vẽ; hệ máy chỉ có Java, Flash và TyranoScript, không có tên máy chơi game của hãng nào. Trang game còn chữ "Sắp có" dưới nút Bản vá vì giao diện thật đang như vậy.

Chụp lại khi giao diện đổi (bản Play, Robolectric): `./gradlew :app:testPlayDebugUnitTest --tests '*PlayStoreShotsTest'`, ảnh ra `app/build/screenshots/cua-hang-*.png`, xem từng ảnh rồi chép vào thư mục này. Ảnh chụp bằng máy ảo Robolectric, có thể khác máy thật ở phông chữ và bóng đổ.

Chưa có ảnh menu trong game: màn chơi game cần lõi giả lập chạy thật, Robolectric không chụp được. Nếu cần, chụp trên máy thật bằng một game tự làm (homebrew có giấy phép tự do), không dùng game thương mại.
