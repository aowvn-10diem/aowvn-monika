import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // Bản cuối cùng chạy với Kotlin 2.0.21 của dự án; nâng cùng lúc với Kotlin.
    id("org.jetbrains.compose") version "1.7.3"
}

val android = "../app/src/main"

/** Mã dùng chung lấy THẲNG từ app Android, không chép vào kho. Tới bước 1 sẽ thành module chung. */
val maChung = tasks.register<Sync>("maChung") {
    from("$android/java") {
        include(
            "vn/aow/monika/library/GameMeta.kt",
            "vn/aow/monika/library/NdsContent.kt",
            "vn/aow/monika/feed/Thumbs.kt",
        )
    }
    into(layout.buildDirectory.dir("ma-chung"))
}
/** Cấu hình, font và logo cũng dùng chung với Android. */
val taiNguyenChung = tasks.register<Sync>("taiNguyenChung") {
    from("../config") { include("monika-config.json") }
    from("$android/res/font") { include("manrope.ttf") }
    from("$android/res/drawable-nodpi") { include("monika_wordmark_on_light.webp", "monika_wordmark_on_dark.webp", "monika_logo.webp") }
    into(layout.buildDirectory.dir("tai-nguyen-chung"))
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(maChung) }
}
sourceSets.main { resources.srcDir(taiNguyenChung) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test { systemProperty("anhChup", layout.buildDirectory.file("anh-chup").get().asFile.path) }

compose.desktop.application {
    mainClass = "vn.aow.monika.pc.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Msi)
        packageName = "MonikaPC"
        packageVersion = "0.1.0"
        description = "AowVN Monika cho máy tính"
        vendor = "AowVN"
        // Thư mục này do dong-goi/chuan-bi-retroarch.py tạo (RetroArch, lõi, giấy phép).
        appResourcesRootDir.set(layout.buildDirectory.dir("kem-theo"))
        windows { iconFile.set(layout.buildDirectory.file("monika.ico")) }
    }
}
