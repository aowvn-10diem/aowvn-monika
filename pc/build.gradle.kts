import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.desktop)
}

version = "0.2.0"

val android = "../app/src/main"
val github = "../app/src/github"

/**
 * Mã dùng chung lấy THẲNG từ app Android lúc build, không chép vào kho và không sửa app/. Tệp nào gọi lớp Android
 * thì lớp đó có bản PC trong src/main/kotlin/cau-noi. Đường dẫn tính từ vn/aow/monika/; "github/" là của bản GitHub.
 * Thêm tệp ở đây thì thêm cả vào `paths` của .github/workflows/monika-pc.yml.
 */
val dungChung = listOf(
    "Prefs.kt",
    "config/AccountConfig.kt", "config/ConfigEndpoints.kt", "config/ConfigSignature.kt", "config/ConfigValidation.kt",
    "config/HomeConfig.kt", "config/MonikaConfig.kt", "config/SaveTransferConfig.kt",
    "feed/FeedRepository.kt", "feed/Thumbs.kt",
    "library/BoxArts.kt", "library/DiscSet.kt", "library/EntryPick.kt", "library/GameInfoResolver.kt", "library/GameMeta.kt",
    "library/GameSearch.kt", "library/NdsBanner.kt", "library/NdsContent.kt", "library/RomSniff.kt",
    "ui/theme/Components.kt", "ui/theme/MonikaIcon.kt", "ui/theme/Theme.kt",
    "github/config/AccountConfig.kt", "github/ui/screens/HomeFeed.kt", "github/download/LinkResolver.kt",
)
val maChung = tasks.register<Sync>("maChung") {
    val (rieng, chung) = dungChung.partition { it.startsWith("github/") }
    from("$android/java") { include(chung.map { "vn/aow/monika/$it" }) }
    from("$github/java") { include(rieng.map { "vn/aow/monika/" + it.removePrefix("github/") }) }
    into(layout.buildDirectory.dir("ma-chung"))
}

/** Cấu hình, font, logo, icon và emoji cũng dùng chung với Android. */
val taiNguyenChung = tasks.register<Sync>("taiNguyenChung") {
    from("../config") { include("monika-config.json") }
    from("$android/res/font") { include("manrope.ttf") }
    from("$android/res/drawable") { include("ic_fluent_*.xml"); into("hinh") }
    from("$android/res/drawable-nodpi") { include("fluent3d_*.webp", "monika_logo.webp", "monika_wordmark_*.webp"); into("hinh") }
    into(layout.buildDirectory.dir("tai-nguyen-chung"))
}

/** Thay cho lớp R và BuildConfig mà Android tự sinh. */
val maSinh = tasks.register("maSinh") {
    val hinh = taiNguyenChung.map { it.destinationDir.resolve("hinh") }
    val ra = layout.buildDirectory.dir("ma-sinh")
    val ban = project.version.toString()
    inputs.files(taiNguyenChung)
    inputs.property("ban", ban)
    outputs.dir(ra)
    doLast {
        val ten = hinh.get().list()!!.sorted()
        ra.get().file("R.kt").asFile.writeText(buildString {
            appendLine("package vn.aow.monika")
            appendLine("object R { object drawable {")
            ten.forEachIndexed { i, t -> appendLine("    const val ${t.substringBeforeLast('.')} = $i") }
            appendLine("} }")
            appendLine("internal object RNames { val drawable = listOf(")
            ten.forEach { appendLine("    \"$it\",") }
            appendLine(") }")
            appendLine("object BuildConfig {")
            appendLine("    const val DEBUG = false")
            appendLine("    const val VERSION_NAME = \"$ban\"")
            appendLine("    const val REMOTE_CONFIG_URL = \"\" // bản PC không gọi Worker")
            appendLine("    const val EXTRA_DOWNLOAD_HOSTS = \"\"")
            appendLine("}")
        })
    }
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDirs(maChung, maSinh) }
}
sourceSets.main { resources.srcDir(taiNguyenChung) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.androidx.lifecycle.viewmodel.desktop)
    implementation(libs.okhttp)
    implementation(libs.bcprov)
    implementation(libs.zip4j)
    testImplementation(libs.junit)
}

tasks.test { systemProperty("anhChup", layout.buildDirectory.file("anh-chup").get().asFile.path) }

compose.desktop.application {
    mainClass = "vn.aow.monika.pc.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Msi)
        packageName = "MonikaPC"
        packageVersion = project.version.toString()
        description = "AowVN Monika cho máy tính"
        vendor = "AowVN"
        // Thư mục này do dong-goi/chuan-bi-retroarch.py tạo (RetroArch, lõi, giấy phép).
        appResourcesRootDir.set(layout.buildDirectory.dir("kem-theo"))
        windows { iconFile.set(layout.buildDirectory.file("monika.ico")) }
    }
}
