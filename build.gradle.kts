import org.gradle.api.artifacts.VersionCatalogsExtension

// V192: ghim các thư viện chỉ nằm trên classpath plugin Gradle (AGP kéo bouncycastle cũ,
// grpc-netty kéo netty cũ, Kover kéo freemarker cũ). Phiên bản lấy từ
// `gradle/libs.versions.toml` — không ghi số ở đây; nâng cấp = sửa catalog.
// V0811: ghim thêm các gói AGP kéo bản cũ (chỉ công cụ build, không vào APK) — gồm cả guava.
buildscript {
    val catalog = project.the<VersionCatalogsExtension>().named("libs")
    fun pinned(name: String) = catalog.findVersion(name).get().requiredVersion
    val bc = pinned("bouncycastle")
    val guava = pinned("guava")
    val netty = pinned("netty")
    val freemarker = pinned("freemarker")
    val commonsIo = pinned("commonsIo")
    val jdom2 = pinned("jdom2")
    val jose4j = pinned("jose4j")
    val protobufJava = pinned("protobufJava")
    configurations.configureEach {
        if (name == "classpath") {
            resolutionStrategy {
                force(
                    "org.bouncycastle:bcpkix-jdk18on:$bc",
                    "org.bouncycastle:bcprov-jdk18on:$bc",
                    "org.bouncycastle:bcprov-jdk15to18:$bc",
                    "org.bouncycastle:bcutil-jdk18on:$bc",
                    "com.google.guava:guava:$guava",
                    "org.freemarker:freemarker:$freemarker",
                    "commons-io:commons-io:$commonsIo",
                    "org.jdom:jdom2:$jdom2",
                    "org.bitbucket.b_c:jose4j:$jose4j",
                    "com.google.protobuf:protobuf-java:$protobufJava",
                    "com.google.protobuf:protobuf-java-util:$protobufJava",
                )
                // Cả họ netty phải cùng phiên bản (handler, codec, codec-http, codec-http2, ...).
                eachDependency { if (requested.group == "io.netty") useVersion(netty) }
            }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.dynamic.feature) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kover) apply false
}

// Robolectric tự tải android-all từ Maven Central (ngoài cache Gradle) nên cũng dùng bản sao,
// nếu không test dễ đỏ vì lỗi 429. Xem settings.gradle.kts.
subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
    }
}

// Dependabot 75: module thư viện còn phân giải guava cũ (acra-http của `:j2me`, Robolectric của `:reader`, nền chạy test
// của AGP). APK đã được `:app` ghim; khối này ghim nốt mọi module để cây phụ thuộc gửi lên GitHub không còn bản lỗi.
subprojects {
    val guava = rootProject.the<VersionCatalogsExtension>().named("libs").findVersion("guava").get().requiredVersion
    configurations.configureEach {
        resolutionStrategy.force("com.google.guava:guava:$guava")
    }
}

// V212 PR 2b: mỗi lõi bản Google Play là một module Play Feature Delivery `:playcore_<lõi>` (thư mục
// `playcores/<lõi>/`, chỉ có manifest; tải khi người chơi mở hệ đó). settings.gradle.kts chỉ include các module này
// khi dựng bản Play với `-Pmonika.playModules=true`, nên build GitHub/debug/CI thường không đổi, không chậm thêm.
// Một lõi bị Play bắt lỗi chính sách thì gỡ riêng module của lõi đó, các lõi khác giữ nguyên.
// Cách chia module theo lõi tham khảo Lemuroid (GPLv3, lemuroid-cores/lemuroid_core_*); mã ở đây viết lại.
subprojects {
    if (!name.startsWith("playcore_")) return@subprojects
    val core = name.removePrefix("playcore_")
    apply(plugin = "com.android.dynamic-feature")
    // Cùng ghim phiên bản như `:app` (app/build.gradle.kts). Thiếu thì module phân giải guava cũ, kéo thêm jsr305 và
    // checker-qual mà gói chính không có → `checkPlayReleaseLibraries` đỏ. Module lõi chỉ được mang `.so` và tài nguyên.
    val catalog = rootProject.the<VersionCatalogsExtension>().named("libs")
    fun pinned(alias: String) = catalog.findVersion(alias).get().requiredVersion
    configurations.configureEach {
        resolutionStrategy.force(
            "org.bouncycastle:bcprov-jdk15to18:${pinned("bouncycastle")}",
            "org.bouncycastle:bcprov-jdk18on:${pinned("bouncycastle")}",
            "org.bouncycastle:bcpkix-jdk18on:${pinned("bouncycastle")}",
            "org.bouncycastle:bcutil-jdk18on:${pinned("bouncycastle")}",
            "org.xerial:sqlite-jdbc:${pinned("sqliteJdbc")}",
            "com.google.guava:guava:${pinned("guava")}",
            "org.apache.commons:commons-lang3:${pinned("commonsLang3")}",
        )
    }
    extensions.configure<com.android.build.api.dsl.DynamicFeatureExtension> {
        namespace = "vn.aow.monika.playcore.$core"
        compileSdk = 36
        defaultConfig { minSdk = 26 }
        // Phải trùng chiều/flavor với `:app` (module dynamic-feature đi theo biến thể của gói chính).
        flavorDimensions += "distribution"
        productFlavors {
            create("github") { dimension = "distribution" }
            create("play") { dimension = "distribution" }
        }
        packaging {
            jniLibs {
                // Giống gói chính bản Play: giải `.so` ra nativeLibraryDir để libretrodroid `dlopen` theo đường dẫn.
                useLegacyPackaging = true
                // Lõi đã strip lúc dựng (prepare-core-build.py) và đã đối chiếu SHA-256 với tệp khóa: giữ nguyên byte.
                keepDebugSymbols += "**/*_libretro_android.so"
            }
        }
        // Workflow `bundle-play.yml` đổ lõi vào đây (scripts/play-bundle.py stage --modules); Gradle không tải gì.
        val generated = rootProject.file("app/build/generated/play-cores/modules/$core")
        sourceSets["main"].jniLibs.srcDir(File(generated, "jni"))
        sourceSets["main"].assets.srcDir(File(generated, "assets"))
    }
    dependencies { "implementation"(project(":app")) }
}
