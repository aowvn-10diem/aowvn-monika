import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.desktop)
}

val android = "../app/src/main"

/** Mã dùng chung lấy THẲNG từ app Android, không chép vào kho. Tới bước 1 sẽ thành module chung. */
val maChung = tasks.register<Sync>("maChung") {
    from("$android/java") {
        include(
            "vn/aow/monika/library/GameMeta.kt",
            "vn/aow/monika/library/NdsContent.kt",
            "vn/aow/monika/library/DiscSet.kt",
            "vn/aow/monika/feed/Thumbs.kt",
            // Monika Pack: cùng lõi ghép, cùng lời báo với Android.
            "vn/aow/monika/config/PatchEntry.kt",
            "vn/aow/monika/ghep/PackFile.kt",
            "vn/aow/monika/ghep/GameArt.kt",
            "vn/aow/monika/patch/DiscPatchers.kt",
            "vn/aow/monika/patch/PackManifest.kt",
            "vn/aow/monika/patch/PatchApplier.kt",
            "vn/aow/monika/patch/PatchIo.kt",
            "vn/aow/monika/patch/PatchMatcher.kt",
            "vn/aow/monika/patch/PatchModels.kt",
            "vn/aow/monika/patch/RomHash.kt",
            "vn/aow/monika/patch/RomPatcher.kt",
            "vn/aow/monika/patch/RomResize.kt",
            "vn/aow/monika/patch/XdeltaPatcher.kt",
            "vn/aow/monika/ui/ghep/GhepRom.kt",
            "vn/aow/monika/ui/ghep/GhepText.kt",
            "vn/aow/monika/ui/ghep/RomRegion.kt",
            "vn/aow/monika/config/HomeConfig.kt",
            // Ảnh bìa game.
            "vn/aow/monika/config/BoxArtConfig.kt",
            "vn/aow/monika/library/BoxArts.kt",
            "vn/aow/monika/library/GameName.kt",
            "vn/aow/monika/library/NdsBanner.kt",
            "vn/aow/monika/util/PercentText.kt",
            // Cỡ màn hình của từng game Java.
            "vn/aow/monika/config/J2meScreenConfig.kt",
            "vn/aow/monika/runner/J2meScreen.kt",
            // Chuyển save: cùng gói .zip với Android.
            "vn/aow/monika/config/SaveTransferConfig.kt",
            "vn/aow/monika/library/ConsoleSaveFormats.kt",
            "vn/aow/monika/library/SaveFormats.kt",
            "vn/aow/monika/library/SavePack.kt",
        )
    }
    from("../app/src/github/java") { include("vn/aow/monika/ui/FlavorText.kt") }
    into(layout.buildDirectory.dir("ma-chung"))
}
/** Cấu hình, font, logo và icon cũng dùng chung với Android. */
val taiNguyenChung = tasks.register<Sync>("taiNguyenChung") {
    from("../config") { include("monika-config.json") }
    from("$android/res/font") { include("manrope.ttf") }
    from("$android/res/drawable-nodpi") { include("monika_wordmark_on_light.webp", "monika_wordmark_on_dark.webp", "monika_logo.webp", "monika_splash_icon.webp") }
    from("$android/res/drawable-nodpi") { include("fluent3d_*.webp"); into("emoji") }
    from("$android/res/drawable") {
        include(listOf(
            "home", "library", "keyboard", "settings", "chevron_right", "search", "dismiss", "play", "arrow_left",
            // Khung chơi.
            "save", "folder_open", "top_speed", "document", "door_arrow_left", "arrow_clockwise", "arrow_sync", "speaker_2", "eye", "navigation",
        ).map { "ic_fluent_${it}_24_*.xml" })
        into("icon")
    }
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
    implementation(libs.xz) // bản vá xdelta nén LZMA
    implementation(libs.jna)
    testImplementation(libs.junit)
}

tasks.test {
    // Test so token giao diện với Theme.kt của Android nên phải chạy lại khi tệp đó đổi.
    val theme = file("$android/java/vn/aow/monika/ui/theme/Theme.kt")
    inputs.file(theme)
    inputs.file(file("$android/java/vn/aow/monika/ui/screens/GamePlaceholder.kt"))
    systemProperty("themeAndroid", theme.path)
    val saveMau = file("../app/src/test/resources/save")
    inputs.dir(saveMau)
    systemProperty("saveMau", saveMau.path)
    systemProperty("anhChup", layout.buildDirectory.file("anh-chup").get().asFile.path)
}

/** Phiên bản của gói PC, riêng với app Android. Phát hành bản mới thì tăng cả hai và thêm mục trong dong-goi/co-gi-moi.md; mã là số mà `pcApp` trong config so với. */
val tenPhienBan = "0.2.2"
val maPhienBan = 7

/** Ảnh hiện ngay lúc bấm mở, vẽ bằng chính mã của màn chào. Gradle dựng cho cả bốn tỉ lệ màn hình. */
val anhChao = tasks.register<JavaExec>("anhChao") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "vn.aow.monika.pc.MainKt"
    val ra = layout.buildDirectory.dir("kem-theo/windows/chao")
    args("--ve-chao", ra.get().asFile.path)
    outputs.dir(ra)
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(anhChao) }

compose.desktop.application {
    mainClass = "vn.aow.monika.pc.MainKt"
    jvmArgs("-Dmonika.maPhienBan=$maPhienBan")
    jvmArgs("-splash:\$APPDIR/resources/chao/chao.png")
    // Máy Java tự để dành bộ nhớ theo cỡ RAM của máy; app này không cần. Số đo từng mục: docs/dac-ta/V217, phần "RAM và lúc mở".
    // Vùng lớp mới 3 MB: dọn thường xuyên hơn nhưng mỗi lần rất nhanh, và bộ nhớ gốc của các hình, chữ đã vẽ xong được trả sớm.
    jvmArgs("-XX:+UseSerialGC", "-Xms8m", "-Xmn3m", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=20")
    jvmArgs("-XX:TieredStopAtLevel=1") // chỉ dịch mã một bước: bớt RAM, mở và cuộn nhẹ hơn. Chỗ nặng nhất là SHA-1 thì gọi Windows (WindowsSha1.kt)
    // Đặt kho lớp đúng địa chỉ đã ghi: Windows dùng thẳng trang nhớ của tệp, khỏi chép cả kho thành RAM riêng của app rồi sửa từng con trỏ.
    jvmArgs("-XX:+UnlockDiagnosticVMOptions", "-XX:ArchiveRelocationMode=0")
    jvmArgs("-XX:SharedArchiveFile=\$APPDIR/monika.jsa") // kho lớp dựng lúc cài (ClassArchive.kt); không có hay không khớp thì máy Java bỏ qua, app vẫn mở, chỉ chậm hơn
    jvmArgs("-Djava.security.manager=allow") // chỉ là cho phép dựng rào khi chạy game Java (JavaGame.kt), app thường không bật
    // CI của kho chính đặt biến này; bản tự dựng thì không (V193: bài viết tắt mặc định).
    if (System.getenv("MONIKA_CHINH_CHU") == "true") jvmArgs("-Dmonika.chinhChu=true")
    // Bỏ lớp và hàm không ai gọi: bộ thư viện còn một nửa, máy Java nạp ít hơn nên mở nhanh và tốn ít RAM hơn. Không đổi tên, nên nhật ký lỗi vẫn đọc được.
    buildTypes.release.proguard {
        version.set("7.7.0")
        obfuscate.set(false)
        optimize.set(false)
        configurationFiles.from("giu-lai.pro")
    }
    nativeDistributions {
        targetFormats(TargetFormat.Msi)
        packageName = "MonikaPC"
        packageVersion = tenPhienBan
        description = "AowVN Monika cho máy tính"
        vendor = "AowVN"
        // Thư mục này do dong-goi/chuan-bi-retroarch.py tạo (RetroArch, lõi, giấy phép).
        appResourcesRootDir.set(layout.buildDirectory.dir("kem-theo"))
        windows { iconFile.set(layout.buildDirectory.file("monika.ico")) }
    }
}
