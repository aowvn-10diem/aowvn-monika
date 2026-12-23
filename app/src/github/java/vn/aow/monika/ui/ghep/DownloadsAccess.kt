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
    const val ALLOW = "Cho Monika quét cả máy"
    const val HINT = "Bật quyền để Monika tự tìm ROM trong cả máy, hoặc bấm \"Chọn tệp ROM\"."
    const val DIALOG_TITLE = "Cho Monika quét cả máy?"
    const val DIALOG_BODY = "Monika sẽ tự tìm ROM của game này trong mọi thư mục, bạn không phải chọn tay. " +
        "Tệp chỉ được đọc trên máy để so mã hash, không gửi đi đâu. " +
        "Bấm \"Cho phép\" rồi bật quyền cho Monika ở trang Android mở ra."
    const val ALLOW_SHORT = "Cho phép"
    const val LATER = "Để sau"
}

/**
 * Xin quyền đọc cả bộ nhớ cho màn Ghép. Null khi đã có quyền. [onReturn] chạy khi người chơi quay lại
 * (Android không báo kết quả cho màn "Truy cập mọi tệp", nên cứ quét lại).
 */
@Composable
internal fun rememberStorageAccessRequest(onReturn: () -> Unit): (() -> Unit)? {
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
