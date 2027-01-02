import java.util.Properties
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kover)
}

// V192: BouncyCastle đi vào APK qua `libadb-android` (kéo bản cũ). Ghim bản trong
// `gradle/libs.versions.toml` cho MỌI cấu hình của app (mọi `*Classpath`, cả 2 flavor).
val bcVersion = libs.versions.bouncycastle.get()
// V0911: `org.xerial:sqlite-jdbc` từng ở classpath trình biên dịch qua `androidx.room:room-compiler` 2.5.2 của
// `:j2me` (3.36.0, GHSA-6phf-6h5g-97j2). `:j2me` nay dùng Room 2.6.1 nên cây đó là 3.41.2.2 (bản vá); `force`
// dưới đây vẫn áp cho mọi cấu hình của `:app` như chốt chặn nếu bản lỗi lọt vào cây.
val sqliteJdbcVersion = libs.versions.sqliteJdbc.get()
// V0811: hai thư viện dưới đây nằm trong APK nhưng không do app gọi trực tiếp (xem docs/bao-mat/PHU-THUOC-0811.md).
val guavaVersion = libs.versions.guava.get()
val commonsLang3Version = libs.versions.commonsLang3.get()
configurations.configureEach {
    resolutionStrategy.force(
        "org.bouncycastle:bcprov-jdk15to18:$bcVersion",
        "org.bouncycastle:bcprov-jdk18on:$bcVersion",
        "org.bouncycastle:bcpkix-jdk18on:$bcVersion",
        "org.bouncycastle:bcutil-jdk18on:$bcVersion",
        "org.xerial:sqlite-jdbc:$sqliteJdbcVersion",
        "com.google.guava:guava:$guavaVersion",
        "org.apache.commons:commons-lang3:$commonsLang3Version",
    )
}

// V212 PR 2b: `-Pmonika.playModules=true` (chỉ workflow bundle-play.yml truyền) → mỗi lõi bản Play một module
// Play Feature Delivery `:playcore_<lõi>` tải khi cần (xem settings.gradle.kts, build.gradle.kts gốc). Cờ tắt →
// lõi nằm sẵn trong gói chính như #809 và mọi build khác (GitHub, debug, CI) giữ nguyên.
val playModules = providers.gradleProperty("monika.playModules").orNull == "true"
// Lõi → ABI có module, đọc từ engines/play-cores.lock.json; app dùng để biết lõi nào xin Play cài được trên chip này.
val playCoreAbis: Map<String, List<String>> = if (!playModules) emptyMap() else {
    @Suppress("UNCHECKED_CAST")
    val lock = groovy.json.JsonSlurper().parse(rootProject.file("engines/play-cores.lock.json")) as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    (lock["cores"] as Map<String, Map<String, Any?>>).mapValues { (core, def) ->
        require(Regex("[a-z0-9_]+").matches(core)) { "Tên lõi lạ trong play-cores.lock.json: $core" }
        (def["abis"] as List<String>).onEach { require(Regex("[a-z0-9-]+").matches(it)) { "ABI lạ: $it" } }
    }.toSortedMap()
}

// Màn Cài đặt → Giấy phép của bản Play: tên, giấy phép, nguồn ghim của mọi lõi và thành phần đóng trong AAB.
// Đọc từ hai tệp khóa (luôn, không phụ thuộc cờ module) nên màn này khớp đúng thứ đã đóng gói.
// Dạng "tên|giấy phép SPDX|nguồn|phiên bản|toàn văn;…"; toàn văn "-" = theo mã SPDX (assets/licenses/spdx/<mã>.txt,
// bỏ hậu tố -only/-or-later), còn lại là đường dẫn trong assets, nhiều tệp nối bằng "+".
// GPL/MPL đòi chỉ cho người nhận chỗ lấy mã nguồn và kèm toàn văn giấy phép; scripts/play-bundle.py kiểm đủ tệp.
val playLicenses: String = run {
    val slurper = groovy.json.JsonSlurper()
    @Suppress("UNCHECKED_CAST")
    val lock = slurper.parse(rootProject.file("engines/play-cores.lock.json")) as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    val sources = (slurper.parse(rootProject.file("engines/sources.lock.json")) as Map<String, Any?>)["cores"] as Map<String, Map<String, Any?>>
    @Suppress("UNCHECKED_CAST")
    val cores = (lock["cores"] as Map<String, Map<String, Any?>>).toSortedMap().map { (core, def) ->
        val src = sources[core] ?: error("play-cores.lock.json: lõi $core thiếu nguồn trong sources.lock.json")
        listOf(core, def["license"], src["repository"], src["commit"], "-")
    }
    @Suppress("UNCHECKED_CAST")
    val ruffle = lock["ruffle"] as Map<String, Any?>
    val app = "https://github.com/aowvn-10diem/aowvn-monika"
    val rows = listOf(listOf("Aow Monika", "GPL-3.0-only", app, "mã nguồn app", "-")) + cores + listOf(
        listOf("ruffle", ruffle["license"], "https://www.npmjs.com/package/${ruffle["package"]}", ruffle["version"], "-"),
        listOf("libretrodroid", "GPL-3.0-only", "$app (thư mục libretrodroid)", "bản sửa trong kho app", "-"),
        listOf("rcheevos", "MIT", "https://github.com/RetroAchievements/rcheevos", "bản trong libretrodroid", "licenses/rcheevos.txt"),
        listOf("J2ME Loader", "Apache-2.0", "https://github.com/nikita36078/J2ME-Loader", "bản sửa trong kho app", "licenses/j2me-loader.txt"),
        listOf("oboe", "Apache-2.0", "https://github.com/google/oboe", libs.versions.oboe.get(), "-"),
        listOf("AndroidX", "Apache-2.0", "https://android.googlesource.com/platform/frameworks/support", "theo gradle/libs.versions.toml", "-"),
        listOf("Fluent UI System Icons", "MIT", "https://github.com/microsoft/fluentui-system-icons", "đóng kèm", "licenses/fluent-system-icons.txt+licenses/fluentui-system-icons-LICENSE.txt"),
        // Thư viện native trong gói chính: scripts/check-play-apk.py đối chiếu từng .so với tên dòng ở đây.
        listOf("7-Zip-JBinding-4Android", "LGPL-2.1-only", "https://github.com/omicronapps/7-Zip-JBinding-4Android", libs.versions.sevenZipAndroid.get(), "licenses/7-zip-jbinding-LICENSE.txt"),
        listOf("libc++ (LLVM)", "Apache-2.0 WITH LLVM-exception", "https://github.com/llvm/llvm-project", "đi kèm NDK r27", "licenses/spdx/Apache-2.0.txt+licenses/spdx/LLVM-exception.txt"),
        listOf("Nokia M3G (JSR 184)", "EPL-1.0", "$app (thư mục j2me/src/main/cpp/m3g)", "trong J2ME Loader", "-"),
        listOf("Sonivox EAS", "Apache-2.0", "$app (thư mục j2me/src/main/cpp/sonivox)", "trong J2ME Loader", "-"),
        listOf("TinySoundFont", "MIT", "https://github.com/schellingb/TinySoundFont", "trong J2ME Loader", "-"),
        // Mã Java đóng trong AAB (module renpy, rgss); phần native của hai module này không có ở bản Play.
        listOf("SDL (lớp Java, module rgss)", "Zlib", "https://github.com/libsdl-org/SDL", "2.26.3", "licenses/sdl.txt"),
        listOf("SDL (lớp Java, module renpy)", "Zlib", "https://github.com/libsdl-org/SDL", "2.0.20", "licenses/sdl.txt"),
        listOf("Ren'Py RAPT (lớp Java)", "MIT", "https://github.com/renpy/renpy-build", "8.5.3", "-"),
        listOf("jtar", "Apache-2.0", "https://github.com/kamranzafar/jtar", "trong module renpy", "-"),
    )
    rows.joinToString(";") { row ->
        row.joinToString("|") { v -> v.toString().also { require(Regex("[^|;\"\\\\]+").matches(it)) { "Giá trị giấy phép lạ: $it" } } }
    }
}

// [A78] Chứng thư chính thức của bản Play: một dòng trong scripts/play-config.py (nguồn duy nhất, riêng bản Play).
// Đọc vào BuildConfig (nằm trong DEX đã ký) chứ không đọc từ catalog JSON, để đóng gói lại không tráo được.
val playOfficialCert: String = run {
    val text = rootProject.file("scripts/play-config.py").readText()
    val match = Regex("^PLAY_OFFICIAL_CERT_SHA256 = '([0-9a-f]{64})?'\\s*$", RegexOption.MULTILINE).find(text)
        ?: error("scripts/play-config.py: thiếu dòng PLAY_OFFICIAL_CERT_SHA256 = '' (rỗng hoặc 64 ký tự hex thường)")
    match.groupValues[1]
}

// `-Pmonika.banThu=true`: bản thử cài song song với app thật. Chỉ ban-thu.yml truyền cờ này; mọi build khác giữ nguyên.
val banThu = providers.gradleProperty("monika.banThu").orNull == "true"

android {
    namespace = "vn.aow.monika"
    // V152: Android 16 (API 36). targetSdk 36 → bắt buộc edge-to-edge, màn lớn bỏ khoá xoay, predictive back mặc định.
    compileSdk = 36
    // Cùng NDK với :j2me: để AGP có llvm-strip và cắt ký hiệu debug khỏi libc++_shared/oboe/javam3g/mmapi... (≈ −14 MB APK; trước đó log báo "Unable to strip").
    // V212: r27 (căn trang 16 KB mặc định). :libretrodroid vẫn tự dựng bằng NDK 22 kèm cờ căn 16 KB.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.aow.monika"
        minSdk = 26 // Android 8.0+
        targetSdk = 36
        // Tăng versionCode mỗi lần phát hành; app so số này với config để nhắc cập nhật.
        // App thuần Việt: chỉ giữ tài nguyên tiếng Việt (J2ME Loader và thư viện kèm theo cũng hiện tiếng Việt
        // kể cả khi máy đặt ngôn ngữ khác). Bỏ ~40 ngôn ngữ thừa → APK nhẹ hơn.
        resourceConfigurations += listOf("vi")
        versionCode = 82
        versionName = "0.8.37"
        // V56: runner chỉ nằm trong APK instrumentation, không thêm lối vào app phát hành.
        // Workflow khác chọn runner của mình bằng -Pmonika.testRunner=<lớp> (vd. luong-chinh-may-ao.yml).
        testInstrumentationRunner = providers.gradleProperty("monika.testRunner").orNull ?: "vn.aow.monika.testlab.KirikiriArmRunner"
        // Link file cấu hình từ xa (Cloudflare Worker, repo giữ private).
        buildConfigField(
            "String", "REMOTE_CONFIG_URL",
            "\"https://aowvn-monika.aowvn-system.workers.dev/config.json\""
        )
        // [A65] flavor `play` (V150) đặt false: màn "Cần cập nhật" chỉ ghi "Cập nhật trên Google Play", không mở link APK ngoài.
        buildConfigField("boolean", "APK_DOWNLOAD_ALLOWED", "true")
        buildConfigField("String", "GAME_FOLDER", if (banThu) "\"Monika ban thu\"" else "\"AowVN Monika\"")
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") { dimension = "distribution" }
        create("play") {
            dimension = "distribution"
            applicationId = "com.aow.monika.play"
            buildConfigField("String", "REMOTE_CONFIG_URL", "\"\"")
            buildConfigField("boolean", "APK_DOWNLOAD_ALLOWED", "false")
            // V212 PR 2b: "lõi:abi|abi;…" các lõi phát qua module tải khi cần; rỗng = lõi đóng sẵn trong gói chính.
            buildConfigField("String", "PLAY_OFFICIAL_CERT_SHA256", "\"" + playOfficialCert + "\"")
            buildConfigField("String", "PLAY_LICENSES", "\"" + playLicenses + "\"")
            buildConfigField(
                "String", "PLAY_CORE_MODULES",
                "\"" + playCoreAbis.entries.joinToString(";") { (core, abis) -> core + ":" + abis.joinToString("|") } + "\"",
            )
        }
    }
    // V212 PR 2b: module lõi bản Play (chỉ khi có cờ). Tên module = `playcore_<lõi>`, CoreManager bản Play dùng đúng tên này.
    if (playModules) dynamicFeatures += playCoreAbis.keys.map { ":playcore_$it" }

    // Khóa ký bản phát hành lấy từ biến môi trường (GitHub Secrets), không bao giờ lưu trong repo.
    val keystore = System.getenv("MONIKA_KEYSTORE")
    signingConfigs {
        create("release") {
            if (keystore != null) {
                storeFile = file(keystore)
                storePassword = System.getenv("MONIKA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MONIKA_KEY_ALIAS")
                keyPassword = System.getenv("MONIKA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
            // V196/A85: bản phát hành LUÔN rỗng — không đọc biến môi trường nào để nới allowlist tải.
            buildConfigField("String", "EXTRA_DOWNLOAD_HOSTS", "\"\"")
            // R8: thu gọn + bỏ code thừa. Luật giữ lớp: proguard-rules.pro (+ luật của j2me/).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Bản thử (workflow ban-thu.yml): tên gói, tên app và thư mục game riêng nên cài cạnh app thật mà không đụng save, game của app thật
            // (dùng chung thư mục thì phần dọn bộ nhớ của bản thử có thể xóa game mà nó chưa thấy chơi bao giờ).
            if (banThu) {
                applicationIdSuffix = ".thu"
                versionNameSuffix = "-thu"
            }
        }
        debug {
            // V196/A85: host tải bổ sung CHỈ cho bản test/CI. CI đặt biến môi trường
            // `MONIKA_EXTRA_DOWNLOAD_HOSTS` trước khi build; allowlist production trong mã không bị sửa.
            // Lọc về đúng ký tự host: newline/backslash/nháy trong env sẽ làm vỡ mã Kotlin sinh ra.
            // Bản release không bao giờ đọc biến này (xem `release` ở trên).
            buildConfigField(
                "String", "EXTRA_DOWNLOAD_HOSTS",
                "\"${System.getenv("MONIKA_EXTRA_DOWNLOAD_HOSTS").orEmpty().replace(Regex("[^A-Za-z0-9.,;-]"), "")}\""
            )
        }
    }
    // Mỗi loại chip 1 APK (nhẹ ~1/2) + 1 bản chung cho mọi máy.
    splits {
        abi {
            // V212 PR 2b: dựng bản Play có module lõi chỉ ra AAB + APK chung tách từ AAB; tắt tách APK theo chip
            // để AGP không phải ghép split ABI với module dynamic-feature. Build thường giữ nguyên.
            isEnable = !playModules
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Mặc định JVM test chỉ có 512 MB; hơn 1.600 ca Robolectric chạy chung đã tràn bộ nhớ trên CI.
        unitTests.all { it.maxHeapSize = "2g" }
    }
    // V212: Android Lint chỉ chạy bộ kiểm chính sách Play; workflow `bundle-play.yml` gọi `lintPlayRelease`
    // trước khi đóng AAB, có lỗi là dừng. Chỉ dùng mã có sẵn ở AGP 8.7 (mã lạ làm lint báo lỗi cấu hình).
    // V212: bộ lint chính sách Play chỉ bật khi workflow dựng AAB truyền `-Pmonika.lintPlay=true`,
    // để build thường và lintVital của bản phát hành GitHub giữ nguyên hành vi cũ.
    if (providers.gradleProperty("monika.lintPlay").orNull == "true") {
        lint {
            checkOnly += setOf(
                "ExpiredTargetSdkVersion", "ScopedStorage", "QueryAllPackagesPermission",
                "UnsafeDynamicallyLoadedCode", "ExportedService", "ExportedReceiver",
                "MissingPermission", "ForegroundServiceType",
            )
            abortOnError = true
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Thư viện native trùng tên giữa các gói (libc++_shared của :j2me và của ffmpeg bản GitHub) → lấy 1 bản.
    // Bản Play không có ffmpeg nên chỉ còn bản của :j2me (NDK r27, căn 16 KB); scripts/check-play-apk.py chặn bản lệch.
    packaging {
        jniLibs {
            pickFirsts += listOf("**/libc++_shared.so")
            // Chỉ hỗ trợ máy ARM (điện thoại thật); bỏ bản x86 của thư viện cho APK chung nhẹ đi.
            excludes += listOf("lib/x86/**", "lib/x86_64/**")
            // 7-Zip native (~2,6 MB/ABI) không đóng trong APK: tải khi cần giải nén RAR/7z (config.modules.sevenzip).
            excludes += listOf("**/lib7-Zip-JBinding.so")
        }
        // org/bouncycastle/pqc/**: bảng số của thuật toán hậu lượng tử (Picnic) ~1,2 MB mà libadb không dùng (chỉ RSA/EC/SPAKE2).
        resources { excludes += listOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module", "org/bouncycastle/pqc/**") }
    }
    // Bản cấu hình dự phòng đóng gói trong APK = đúng file config/ ở gốc repo (1 nguồn duy nhất).
    sourceSets["test"].java.setSrcDirs(emptyList<String>())
    sourceSets["testGithub"].java.srcDir("src/test/java")
    sourceSets["testGithub"].resources.srcDirs("src/test/resources")
    // Ghi công, cheat và script RGSS dùng chung; chỉ catalog gốc dành cho GitHub.
    sourceSets["main"].assets.srcDir("src/main/assets")
    sourceSets["github"].assets.srcDir("../config")
    if (banThu) sourceSets["release"].res.srcDir("src/banThu/res")
    sourceSets["androidTest"].java.setSrcDirs(emptyList<String>())
    sourceSets["androidTestGithub"].java.srcDir("src/androidTest/java")
    sourceSets["androidTestGithub"].assets.srcDirs("src/androidTest/assets", layout.buildDirectory.dir("generated/v56-assets"))
}

// Giữ lệnh test hiện hành cho CI và trước push; chạy cả hai bản.
tasks.register("testDebugUnitTest") { dependsOn("testGithubDebugUnitTest", "testPlayDebugUnitTest") }
tasks.register("koverXmlReportDebug") { dependsOn("koverXmlReportGithubDebug", "koverXmlReportPlayDebug") }
tasks.register("koverHtmlReportDebug") { dependsOn("koverHtmlReportGithubDebug", "koverHtmlReportPlayDebug") }
val playConfig by tasks.registering(Exec::class) {
    val source = rootProject.file("config/monika-config.json")
    val script = rootProject.file("scripts/play-config.py")
    val output = layout.buildDirectory.file("generated/play-assets/monika-config.json")
    // V212: catalog Play chỉ giữ hệ có lõi đóng sẵn, đọc từ tệp khóa này.
    val playCores = rootProject.file("engines/play-cores.lock.json")
    inputs.files(source, script, playCores)
    outputs.file(output)
    commandLine("python3", script.absolutePath, source.absolutePath, output.get().asFile.absolutePath)
}
android.sourceSets["play"].assets.srcDir(playConfig.map {
    layout.buildDirectory.dir("generated/play-assets").get().asFile
})
// V212: lõi libretro + tệp hệ thống và Ruffle đóng sẵn cho bản Play (khai trong `engines/play-cores.lock.json`).
// Workflow dựng AAB đổ tệp vào các thư mục sinh ra này trước khi build; Gradle không tải gì. Build thường (debug, CI)
// để trống vẫn build được — khi đó bản Play báo "chưa hỗ trợ" cho hệ thiếu lõi.
android.sourceSets["play"].jniLibs.srcDir(layout.buildDirectory.dir("generated/play-cores/jni"))
android.sourceSets["play"].assets.srcDir(layout.buildDirectory.dir("generated/play-cores/assets"))
android.sourceSets["play"].assets.srcDir(layout.buildDirectory.dir("generated/play-ruffle/assets"))
// libretrodroid `dlopen` lõi theo đường dẫn tuyệt đối → bản Play cần `.so` được giải ra nativeLibraryDir,
// cả khi cài từ APK lẫn từ AAB qua Google Play. Chỉ flavor play; bản GitHub giữ nguyên cách đóng gói.
androidComponents {
    onVariants(selector().withFlavor("distribution" to "play")) { variant ->
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
        variant.packaging.jniLibs.useLegacyPackagingFromBundle.set(true)
    }
}
// AGP chuyển srcDir thành File khi tạo một số task nên vẫn cần cạnh dependency tường minh.
tasks.matching {
    it.name.startsWith("mergePlay") && it.name.endsWith("Assets") ||
        it.name.contains("Play") && it.name.contains("lint", ignoreCase = true)
}.configureEach { dependsOn(playConfig) }

// Test trên máy tính: lấy lib7-Zip-JBinding.so bản Linux (cùng bản 16.02) để chạy code 7-Zip của Android.
val sevenZipTestNatives: Configuration by configurations.creating
val unpackSevenZipNatives by tasks.registering(Copy::class) {
    from({ sevenZipTestNatives.map { zipTree(it) } }) { include("Linux-amd64/*.so"); eachFile { path = name } }
    into(layout.buildDirectory.dir("sevenzip-natives"))
    includeEmptyDirs = false
}
tasks.withType<Test>().configureEach {
    dependsOn(unpackSevenZipNatives)
    // V152: sandbox Robolectric API 36 (Android 16) chỉ dựng được khi JVM >= 21 — Robolectric 4.16.1
    // ném UnsupportedOperationException "Android SDK 36 requires Java 21" trên JDK 17. Gradle vẫn
    // chạy được trên JDK 17; chỉ JVM chạy test cần 21 (toolchain, xem gradle.properties).
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
    systemProperty("java.library.path", layout.buildDirectory.dir("sevenzip-natives").get().asFile.absolutePath)
    // Giống Android: tên file luôn UTF-8 (máy CI có thể để locale POSIX → tên tiếng Việt thành "??").
    environment("LC_ALL", "C.UTF-8")
    jvmArgs("-Dsun.jnu.encoding=UTF-8", "-Dfile.encoding=UTF-8")
}

// Bộ nạp data (module :loader) → D8 → assets/monika-loader.dex. Trình cài game chèn file này vào APK game (Cách 1).
val d8Tool: Configuration by configurations.creating
val loaderDex by tasks.registering(JavaExec::class) {
    val out = layout.buildDirectory.dir("generated/loader-dex")
    val jar = project(":loader").tasks.named<Jar>("jar")
    dependsOn(jar)
    classpath = d8Tool
    mainClass.set("com.android.tools.r8.D8")
    val sdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: Properties().also { p -> rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(p::load) }.getProperty("sdk.dir")
    doFirst {
        out.get().asFile.deleteRecursively(); out.get().asFile.mkdirs()
        args("--release", "--min-api", "21", "--lib", "$sdk/platforms/android-36/android.jar", "--output", out.get().asFile.absolutePath, jar.get().archiveFile.get().asFile.absolutePath)
    }
    inputs.files(jar.map { it.archiveFile })
    outputs.dir(out)
}
val loaderAsset by tasks.registering(Sync::class) {
    dependsOn(loaderDex)
    from(layout.buildDirectory.dir("generated/loader-dex")) { include("classes.dex"); rename { "monika-loader.dex" } }
    into(layout.buildDirectory.dir("generated/loader-assets"))
}
// Provider giữ quan hệ tạo → dùng cho mọi tác vụ đọc assets, gồm cả lint model bản release.
android.sourceSets["github"].assets.srcDir(loaderAsset.map { it.destinationDir })
tasks.matching {
    it.name.startsWith("mergeGithub") && it.name.endsWith("Assets") ||
        it.name.contains("Github") && it.name.contains("lint", ignoreCase = true)
}.configureEach { dependsOn(loaderAsset) }
tasks.withType<Test>().matching { it.name.contains("Github") }.configureEach { dependsOn(loaderAsset, arscStripped) }

// ARSCLib đóng kèm bản sao lớp CỦA ANDROID (org.xmlpull.v1.*, android.util.AttributeSet, android.content.res.XmlResourceParser).
// R8 đổi tên các bản sao này → cả app (kể cả vẽ icon vector của Compose) gọi nhầm → IncompatibleClassChangeError ngay khi mở app.
// Lọc bỏ chúng khỏi jar: lớp hệ thống luôn dùng bản của Android.
val arscRaw: Configuration by configurations.creating
val arscStripped by tasks.registering(Jar::class) {
    archiveFileName.set("ARSCLib-stripped.jar")
    destinationDirectory.set(layout.buildDirectory.dir("stripped-libs"))
    from({ arscRaw.map { zipTree(it) } })
    exclude("org/xmlpull/**", "android/**")
    // Bộ khung tài nguyên Android 25–35 mà ARSCLib đóng kèm (~2 MB) chỉ để in tên thuộc tính ra chữ; ta sửa manifest theo mã số nên không cần.
    // Bỏ khỏi cả test lẫn APK cùng lúc → test Cách 1 (ApkRepackerTest…) chạy đúng bản như trong APK.
    exclude("frameworks/**")
    // Đổi danh sách loại bỏ phải làm tác vụ chạy lại (Gradle không luôn nhận ra thay đổi exclude khi nguồn là zipTree).
    inputs.property("stripped", "org/xmlpull,android,frameworks")
}

dependencies {
    arscRaw(libs.arsclib)
    d8Tool(libs.r8)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen) // Màn chờ khi mở app
    implementation(libs.androidx.browser) // Custom Tab: đăng nhập Google trên web
    implementation(libs.androidx.documentfile) // Chọn thư mục lưu file tải (SAF)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.bcprov) // V206: Ed25519 cho config.signed.json (mọi flavor, kể cả Play)
    implementation(libs.coil.compose)
    // Dịch màn hình: OCR của Google ML Kit bản qua Google Play Services (mô hình tải khi dùng lần đầu, APK không chứa). Dịch dùng khóa API của người dùng.
    implementation(libs.mlkit.ocr)
    implementation(libs.mlkit.ocr.ja)
    implementation(libs.androidx.webkit)
    implementation(project(":libretrodroid")) // bản nhúng (docs/LIBRETRODROID.md)
    implementation(project(":kirikiri")) // Kirikiroid2Yuri nhúng: mã Java ở đây, lib native + tài nguyên là gói tải thêm
    implementation(project(":renpy")) // Java của Ren'Py 8 (RAPT 8.5.3); lib native + Python là gói tải thêm
    implementation(project(":rgss")) // lớp SDL 2.26.3 đổi gói cho mkxp-z; lib native là gói tải thêm
    implementation(libs.zip4j) // Giải nén .zip (kể cả mật khẩu)
    implementation(libs.commons.compress) // 7z thuần Java (dự phòng khi 7-Zip native chưa tải được)
    implementation(libs.xz) // LZMA/LZMA2 cho 7z
    implementation(libs.sevenzip.android) // 7-Zip native: RAR/RAR5 có mật khẩu, RAR nhiều phần
    "githubImplementation"(files(arscStripped)) // Chỉ bản GitHub có trình cài/sửa APK game.
    "githubImplementation"(libs.libadb)
    "githubImplementation"(libs.apksig)
    // V212 PR 2b: xin Google Play cài module lõi tải khi cần. Chỉ bản Play; bản GitHub không kéo thư viện Play.
    "playImplementation"(libs.play.feature.delivery)
    sevenZipTestNatives(libs.sevenzip.jvm.natives)
    implementation(project(":j2me")) // Giả lập Java J2ME (J2ME Loader nhúng sẵn)
    // V212: FFmpeg của J2ME (đổi âm thanh ADPCM) chưa có bản căn trang 16 KB → chỉ bản GitHub; :j2me để compileOnly.
    "githubImplementation"(libs.mobile.ffmpeg)
    // V142: màn đọc PDF (PdfRenderer có sẵn của Android, không thêm thư viện ngoài).
    implementation(project(":reader"))
    testImplementation(libs.junit)
    testImplementation(libs.androidx.work.testing) // chạy thử worker: nhập game, có/không vào chế độ nền trước
    testImplementation(libs.kotlinx.coroutines.test)
    // V196: kiểm redirect 302 thật ở mỗi hop mà không cần mạng (máy chủ HTTPS cục bộ trong test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    // Test giao diện trên JVM (Robolectric): mở từng màn hình, bắt crash, chụp ảnh → app/build/screenshots/
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
