# Monika PC

Bản Windows của AowVN Monika. Đặc tả: `docs/dac-ta/V213-monika-pc.md`. Đây là bản dựng Gradle riêng, không ảnh hưởng app Android.

- Test và chụp màn hình: `./gradlew -p pc test` (ảnh ở `pc/build/anh-chup`).
- Đóng gói (chỉ trên Windows, cần Python, Pillow và 7z): `python pc/dong-goi/chuan-bi-retroarch.py` rồi `gradlew.bat -p pc createDistributable`.
- Workflow `monika-pc.yml` làm đủ các bước trên và tự mở game thử.
