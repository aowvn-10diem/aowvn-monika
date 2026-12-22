// Maven Central hay trả 429 cho CI. Bản sao do Google lưu phải đứng TRƯỚC mavenCentral():
// Gradle gặp 429 thì dừng luôn, chỉ thử kho kế tiếp khi 404 (mavenCentral() lo bản chưa kịp chép).
// Địa chỉ: https://storage-download.googleapis.com/maven-central/index.html
pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Các nhóm này chỉ có trên JitPack: lấy thẳng ở đó, không hỏi Maven Central (tránh 429).
        // Thêm thư viện JitPack thuộc nhóm mới thì khai thêm nhóm vào đây.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter {
                includeGroup("com.github.MuntashirAkon")
                includeGroup("com.github.MuntashirAkon.spake2-java")
                includeGroup("com.github.nikita36078")
                includeGroup("com.github.omicronapps")
                includeGroup("com.github.woesss")
            }
        }
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "AowVN-Monika"
include(":app")
// LibretroDroid 0.14.0 nhúng sẵn (GPLv3) để thêm RetroAchievements: docs/LIBRETRODROID.md
include(":libretrodroid")
// Kirikiri (Kirikiroid2Yuri) chạy ngay trong app: mã Java ở đây, lib native + tài nguyên là gói tải thêm.
include(":kirikiri")
// Lớp Java SDL 2.26.3 đã đổi gói cho mkxp-z (RPG Maker XP/VX/Ace); native là gói tải thêm.
include(":rgss")
// Ren'Py 8 (RAPT 8.5.3, Java) nhúng: native + Python là gói tải thêm `renpy8`. Xem renpy/UPSTREAM.md
include(":renpy")
// J2ME Loader nhúng sẵn (Apache-2.0) để chạy game Java ngay trong app.
include(":j2me", ":dexlib")
// Bộ nạp data chạy trong game đã chỉnh (Java thuần → .dex nhúng vào assets của app).
include(":loader")
// Đọc PDF trong app: PdfRenderer có sẵn của Android (không thêm thư viện ngoài).
include(":reader")
