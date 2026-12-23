# Ảnh hồ sơ cửa hàng Google Play

| Tệp | Dùng ở Play Console | Cỡ |
|---|---|---|
| `icon-512.png` | **Main store listing** → App icon | 512×512, PNG không trong suốt |
| `anh-bia-1024x500.png` | **Main store listing** → Feature graphic | 1024×500, PNG không trong suốt |
| `cua-hang-*.png` (**chưa đăng được**, xem dưới) | **Main store listing** → Phone screenshots | 1080×1920 |

Dựng lại icon và ảnh bìa: `python3 scripts/tao-anh-cua-hang.py` (cần Pillow). Nguồn: các tệp `nguon-*.webp` (cáo kính lỏng, chữ Monika, ảnh nền của logo "Cáo sau tay cầm"), phông Manrope của app. Ảnh không có tên, ảnh hay nhân vật của game nào, và không ghi tên hệ máy có nhãn hiệu (Nintendo, Sony…).

## Ảnh chụp màn hình
Test `PlayStoreShotsTest` (bản Play, Robolectric) chụp 4 màn ở cỡ 1080×1920: Thư viện trống, Thư viện có game, trang game, Cài đặt. Tên game trong ảnh là tên tự đặt, không có ảnh bìa.

**Chưa đăng lên Play:** ảnh hiện tên hệ máy có nhãn hiệu (Nintendo DS, Game Boy Advance, PlayStation 1, PSP), và trang game còn "Sắp có", "Chưa rõ" cùng đường dẫn tệp thử. Chỉ dùng để xem trước cho tới khi dữ liệu mẫu được sửa.

Lấy ảnh: GitHub → **Actions** → lượt **Build** mới nhất của `main` có dấu xanh → **Artifacts** → `anh-chup-giao-dien` (giữ 2 ngày) → giải nén, lấy các tệp `cua-hang-*.png`. Xem từng ảnh trước khi tải lên Play: ảnh chụp bằng máy ảo Robolectric, có thể khác máy thật ở phông chữ và bóng đổ.

Chưa có ảnh menu trong game: màn chơi game cần lõi giả lập chạy thật, Robolectric không chụp được. Nếu cần, chụp trên máy thật bằng một game tự làm (homebrew có giấy phép tự do), không dùng game thương mại.
