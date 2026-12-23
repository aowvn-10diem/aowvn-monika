package vn.aow.monika.play

/**
 * Giấy phép của lõi giả lập và thành phần bên thứ ba đóng trong bản Google Play (Cài đặt → Giấy phép).
 * Gradle sinh [vn.aow.monika.BuildConfig.PLAY_LICENSES] từ engines/play-cores.lock.json và sources.lock.json,
 * nên danh sách luôn khớp AAB. GPL và MPL đòi chỉ cho người nhận chỗ lấy mã nguồn: [Row.source] + [Row.version].
 */
object PlayLicenses {
    /** Mã nguồn của chính app (GPLv3). */
    const val APP_SOURCE = "https://github.com/aowvn-10diem/aowvn-monika"

    data class Row(val name: String, val license: String, val source: String, val version: String)

    /** Đọc chuỗi `tên|giấy phép|nguồn|phiên bản;…`; dòng sai dạng bị bỏ. */
    fun parse(spec: String): List<Row> = spec.split(';').mapNotNull { part ->
        val f = part.split('|').map { it.trim() }
        if (f.size == 4 && f.all { it.isNotEmpty() }) Row(f[0], f[1], f[2], f[3]) else null
    }

    /** Commit 40 ký tự hiện 7 ký tự đầu; phiên bản khác giữ nguyên. */
    fun shortVersion(version: String): String =
        if (Regex("[0-9a-f]{40}").matches(version)) version.take(7) else version
}
