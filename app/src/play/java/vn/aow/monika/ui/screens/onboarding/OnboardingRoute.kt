package vn.aow.monika.ui.screens.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import vn.aow.monika.R

/** Câu nói trước khi mở trình chọn tệp của Android. */
internal const val PLAY_ADD_NOTE =
    "Android sẽ mở trình chọn tệp. Chọn một hoặc nhiều tệp game của bạn, ví dụ trong thư mục Tải xuống. Monika chép game vào app, tệp gốc vẫn giữ nguyên."

/**
 * Bản Play: không xin quyền đọc toàn bộ bộ nhớ. "Thêm game" mở trình chọn tệp của Android,
 * thêm xong hiện ngay game với nút Chơi.
 */
@Composable
fun OnboardingRoute(onDone: (openLibrary: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<OnboardingPhase>(OnboardingPhase.Start) }
    var notice by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            phase = OnboardingPhase.Working("Đang thêm game…")
            phase = importForOnboarding(context, uris)
        }
    }
    val play = rememberOnboardingLaunch(onStarted = { onDone(true) }, onProblem = { notice = it })
    OnboardingNotice(notice, onDismiss = { notice = null }, onOpenLibrary = { notice = null; onDone(true) })
    OnboardingScreen(
        phase = phase,
        actions = OnboardingActions(
            primaryLabel = "Thêm game",
            primaryIcon = R.drawable.ic_fluent_folder_add_24_regular,
            primaryNote = PLAY_ADD_NOTE,
            onPrimary = { picker.launch(arrayOf("*/*")) },
            startTip = "Bấm Thêm game rồi chọn tệp game của bạn, xong là chơi được.",
            // Đã thêm được game: nút phụ cho phép thêm tiếp.
            secondaryLabel = if (phase is OnboardingPhase.Found) "Thêm game khác" else null,
            onSecondary = { picker.launch(arrayOf("*/*")) },
        ),
        onPlay = play,
        onFinish = { onDone(phase is OnboardingPhase.Found) },
    )
}
