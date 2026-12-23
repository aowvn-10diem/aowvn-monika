package vn.aow.monika.security

/**
 * [A85/A78-1] Chứng thư phát hành của bản Play, là hằng biên dịch (trong DEX đã ký), không đọc từ catalog JSON.
 *
 * Bản Play dùng Play App Signing: chứng thư do Google giữ, chỉ thấy ở Play Console → App signing, và khác bản
 * GitHub. Giá trị nằm ở một dòng riêng trong `scripts/play-config.py` (`PLAY_OFFICIAL_CERT_SHA256`), Gradle đưa vào
 * [vn.aow.monika.BuildConfig.PLAY_OFFICIAL_CERT_SHA256]. Rỗng (trước lần tải AAB đầu tiên) → [OfficialCert.trustOf]
 * trả `UNKNOWN`: không cảnh báo "không chính thức", cũng không nhận là chính thức.
 */
object OfficialCertPin {
    val OFFICIAL_APK_CERT_SHA256: String = vn.aow.monika.BuildConfig.PLAY_OFFICIAL_CERT_SHA256
}
