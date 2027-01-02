# Luật giữ lại cho ProGuard. Thứ gì được gọi từ mã C, từ tệp cấu hình hay bằng tên thì ProGuard không thấy, phải kể ở đây.

# JNA gọi ngược từ C vào các lớp này bằng tên.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }

# skiko gọi ngược từ C, và Main.kt (waitForScreen) tìm hai ô nhớ của nó bằng tên.
-keep class org.jetbrains.skia.** { *; }
-keep class org.jetbrains.skiko.** { *; }

# Nơi chạy game Java: lớp của Monika được game và trình chạy gọi bằng phản chiếu.
-keep class vn.aow.monika.pc.** { *; }

-dontwarn **
