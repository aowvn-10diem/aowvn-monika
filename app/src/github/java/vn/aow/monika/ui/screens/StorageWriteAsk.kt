package vn.aow.monika.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaDialog

/**
 * Android 10 trở xuống (API ≤ 29): Monika cần quyền ghi bộ nhớ mới lưu được game vào Tải xuống/AowVN Monika
 * và lưu tệp tải về vào Tải xuống. Máy mới hơn không cần quyền này.
 */
internal fun needsStorageWriteAsk(context: Context, sdk: Int = Build.VERSION.SDK_INT): Boolean =
    sdk <= 29 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

/** Câu giải thích trước hộp hỏi của Android, lời thường. */
internal const val STORAGE_WRITE_NOTE =
    "Monika sẽ lưu game vào thư mục Tải xuống của máy, để game còn nguyên khi gỡ app. " +
        "Android sẽ hỏi quyền bộ nhớ, bạn chọn Cho phép. Monika không xóa hay gửi tệp của bạn đi đâu. " +
        "Chọn Để sau thì game vẫn thêm được, chỉ lưu trong thư mục riêng của app."

/**
 * V212: xin quyền ghi bộ nhớ đúng lúc, ngay trước lần đầu thêm game hoặc lưu tệp tải về (không xin lúc mở app).
 * Trả về `ask(then)`: không cần quyền thì chạy [then] ngay; cần thì hiện một câu giải thích, hỏi Android, rồi chạy [then]
 * dù người chơi cho phép hay không (chưa có quyền thì game vào thư mục riêng, Thư viện vẫn liệt kê).
 * Bấm Để sau thì không hỏi lại trong lần mở màn này.
 */
@Composable
fun rememberStorageWriteAsk(): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNote by remember { mutableStateOf(false) }
    var later by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = pending
        pending = null
        next?.invoke()
    }
    fun go() {
        val next = pending
        pending = null
        next?.invoke()
    }
    if (showNote) MonikaDialog(
        onDismissRequest = { showNote = false; later = true; go() },
        title = "Cho phép lưu game",
        confirm = {
            GradientButton("Tiếp tục", {
                showNote = false
                // Đọc và ghi chung một nhóm quyền trên Android 10 trở xuống: hỏi một lần.
                try {
                    launcher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                } catch (e: Exception) {
                    // Máy lạ không mở được hộp hỏi: vẫn thêm game vào thư mục riêng, ghi lại để biết.
                    vn.aow.monika.diag.Diagnostics.recordHandled(context, "quyen-bo-nho", "Không mở được hộp hỏi quyền ghi", e)
                    go()
                }
            }, height = 44.dp)
        },
        dismiss = { DarkButton("Để sau", { showNote = false; later = true; go() }) },
    ) { Text(STORAGE_WRITE_NOTE, style = Monika.type.body, color = Monika.colors.textSecondary) }
    return remember(context) {
        { then: () -> Unit ->
            if (later || !needsStorageWriteAsk(context)) then()
            else { pending = then; showNote = true }
        }
    }
}
