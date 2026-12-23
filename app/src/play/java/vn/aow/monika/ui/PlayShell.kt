package vn.aow.monika.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import vn.aow.monika.security.OfficialCert
import vn.aow.monika.security.OfficialCertPin
import vn.aow.monika.ui.screens.GameDetailRoute
import vn.aow.monika.ui.screens.LibraryScreen
import vn.aow.monika.ui.screens.OFFICIAL_BUILD_WARNING
import vn.aow.monika.ui.screens.OfficialBuildWarning
import vn.aow.monika.ui.screens.SettingsScreen
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.MonikaHeader
import vn.aow.monika.ui.theme.WindowKind

/** Khung màn của bản Play: tiêu đề app, cảnh báo bản không chính thức và trang đang mở. */
@Composable
internal fun PlayShell(
    page: String,
    gameKey: String?,
    onSettings: () -> Unit,
    onLibrary: () -> Unit,
    onCloseGame: () -> Unit,
    trust: OfficialCert.BuildTrust = officialTrust(),
) {
    // Rời Thư viện (trang game, cài đặt) rồi quay lại: giữ ô tìm, bộ lọc và chỗ đang cuộn.
    val saved = rememberSaveableStateHolder()
    val shown = if (page == "game" && gameKey == null) "library" else page
    // Màn ngang: Thư viện và Cài đặt đã có thanh tiêu đề riêng, thêm thanh app nữa thì hết chỗ cho game.
    // Trang game cũng có thanh riêng (nút Quay lại). [A65] Bản Play không có mục đọc bài viết của web AowVN.
    val appHeader = shown != "game" && LocalWindowKind.current == WindowKind.PORTRAIT
    // Bản Play mở vào Thư viện (trang chủ của flavor này): cảnh báo đỏ, không tắt được.
    val warning = showsOfficialWarning(shown, trust)
    Column(Modifier.fillMaxSize()) {
        if (appHeader) MonikaHeader("Aow Monika")
        if (warning) Box(if (appHeader) Modifier else Modifier.statusBarsPadding()) {
            OfficialBuildWarning(trust, OFFICIAL_BUILD_WARNING)
        }
        // Thanh trên cùng đã chừa thanh trạng thái thì phần dưới không chừa thêm lần nữa.
        Box(Modifier.weight(1f).then(if (appHeader || warning) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
            when (shown) {
                "settings" -> SettingsScreen(onBack = onLibrary)
                "game" -> GameDetailRoute(gameKey!!, onCloseGame)
                else -> saved.SaveableStateProvider("library") { LibraryScreen(onSettings = onSettings) }
            }
        }
    }
}

/** Cảnh báo "không phải bản chính thức" chỉ hiện ở Thư viện và chỉ khi chắc chắn lệch chứng thư (không hiện khi `UNKNOWN`). */
internal fun showsOfficialWarning(page: String, trust: OfficialCert.BuildTrust): Boolean =
    page == "library" && trust == OfficialCert.BuildTrust.FOREIGN

/** [A78] V154: chứng thư Play App Signing khác bản GitHub; để trống = bỏ kiểm. */
@Composable
private fun officialTrust(): OfficialCert.BuildTrust {
    val context = LocalContext.current
    return remember { OfficialCert.verifyOfficialApk(context, OfficialCertPin.OFFICIAL_APK_CERT_SHA256) }
}
