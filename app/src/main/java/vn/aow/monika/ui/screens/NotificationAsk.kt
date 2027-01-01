package vn.aow.monika.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Android 13+ cần người dùng cho phép mới hiện được thông báo; máy cũ hơn luôn được. */
internal fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

/**
 * V212: xin quyền thông báo đúng lúc, chỉ khi người chơi vừa bấm bật bài viết / thông báo bài mới.
 * Câu giải thích nằm ngay cạnh nút bật ("… nhận thông báo bài mới"), nên chỉ còn hộp hỏi của Android.
 * Không xin lúc mở app. Từ chối thì app vẫn chạy bình thường, chỉ không hiện thông báo.
 */
@Composable
internal fun rememberNotificationAsk(onDenied: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val denied by rememberUpdatedState(onDenied)
    // Android đã chặn hộp hỏi (từ chối hai lần) thì cũng trả về "không cho" ngay.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) denied() }
    return remember(context, launcher) {
        {
            if (needsNotificationPermission(context)) runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
}
