package vn.aow.monika.ui.ghep

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import vn.aow.monika.library.DeviceScanner
import vn.aow.monika.ui.screens.allFilesAccessIntent

/** Chữ riêng theo bản app: bản Play không được nhắc thư mục tải xuống và không mở được rar/7z. */
internal object DownloadsText {
    const val ARCHIVE_HINT = "Không cần giải nén: để nguyên tệp .zip, .rar, .7z cũng được."
    const val ALLOW = "Cho Monika tìm trong Tải về"
    const val HINT = "ROM đang ở thư mục Tải về (Download)? Bật quyền để Monika tự tìm, hoặc bấm \"Chọn tệp ROM\"."
}

/**
 * Nút xin quyền đọc thư mục Tải về cho màn Ghép. Null khi đã có quyền. [onReturn] chạy khi người chơi quay lại
 * (Android không báo kết quả cho màn "Truy cập mọi tệp", nên cứ quét lại).
 */
@Composable
internal fun rememberDownloadsAccessRequest(onReturn: () -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onReturn() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onReturn() }
    if (DeviceScanner(context).canScanAll()) return null
    return {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                settings.launch(allFilesAccessIntent(context))
            } catch (_: ActivityNotFoundException) { // diag: bỏ qua — máy không có màn riêng cho app, mở danh sách chung.
                runCatching { settings.launch(allFilesAccessIntent(context, appSpecific = false)) }
            }
        } else {
            permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
