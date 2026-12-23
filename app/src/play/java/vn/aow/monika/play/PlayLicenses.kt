package vn.aow.monika.play

import android.content.Context

/**
 * Giấy phép của app, lõi giả lập và thành phần bên thứ ba đóng trong bản Google Play (Cài đặt → Giấy phép).
 * Gradle sinh [vn.aow.monika.BuildConfig.PLAY_LICENSES] từ engines/play-cores.lock.json và sources.lock.json,
 * nên danh sách luôn khớp AAB. GPL và MPL đòi chỉ chỗ lấy mã nguồn ([Row.source] + [Row.version]) và kèm toàn văn
 * giấy phép ([Row.texts], tệp trong assets, đọc được khi không có mạng).
 */
object PlayLicenses {
    /** Mã nguồn của chính app (GPLv3). */
    const val APP_SOURCE = "https://github.com/aowvn-10diem/aowvn-monika"

    data class Row(val name: String, val license: String, val source: String, val version: String, val texts: List<String>)

    /** Đọc chuỗi `tên|giấy phép|nguồn|phiên bản|toàn văn;…`; dòng sai dạng bị bỏ. */
    fun parse(spec: String): List<Row> = spec.split(';').mapNotNull { part ->
        val f = part.split('|').map { it.trim() }
        if (f.size != 5 || f.any { it.isEmpty() }) return@mapNotNull null
        val texts = if (f[4] == "-") spdxTexts(f[1]) else f[4].split('+').map { it.trim() }.filter { it.isNotEmpty() }
        Row(f[0], f[1], f[2], f[3], texts)
    }

    /** `MIT OR Apache-2.0` → hai tệp; `GPL-2.0-or-later` → `GPL-2.0`. Tệp nằm ở assets/licenses/spdx/. */
    fun spdxTexts(expression: String): List<String> = expression.split(" OR ", " AND ")
        .map { it.trim().removePrefix("(").removeSuffix(")").removeSuffix("-only").removeSuffix("-or-later") }
        .filter { it.isNotEmpty() }
        .distinct()
        .map { "licenses/spdx/$it.txt" }

    /** Toàn văn giấy phép của [row], đọc từ assets (không cần mạng). */
    fun fullText(context: Context, row: Row): String = row.texts.joinToString("\n\n────────\n\n") { path ->
        context.assets.open(path).bufferedReader().use { it.readText() }
    }

    /** Commit 40 ký tự hiện 7 ký tự đầu; phiên bản khác giữ nguyên. */
    fun shortVersion(version: String): String =
        if (Regex("[0-9a-f]{40}").matches(version)) version.take(7) else version
}
