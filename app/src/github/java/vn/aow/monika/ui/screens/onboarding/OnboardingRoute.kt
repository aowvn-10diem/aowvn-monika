package vn.aow.monika.ui.screens.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.ui.screens.allFilesAccessIntent
import vn.aow.monika.ui.screens.rememberStorageWriteAsk
import vn.aow.monika.ui.theme.rememberGamepadMode

/** Câu nói trước khi Android hỏi quyền: vì sao cần, bật gì, Monika làm gì với tệp. */
internal fun githubFindNote(sdk: Int = Build.VERSION.SDK_INT): String =
    if (sdk >= 30) "Để tự tìm game, Monika cần quyền đọc tệp trong máy. Android sẽ mở trang cài đặt: bật công tắc cho Aow Monika rồi quay lại. Monika chỉ đọc để tìm game, không xóa hay gửi tệp của bạn đi đâu."
    else "Để tự tìm game, Monika cần quyền đọc bộ nhớ. Android sẽ hỏi, bạn chọn Cho phép. Monika chỉ đọc để tìm game, không xóa hay gửi tệp của bạn đi đâu."

/** Trang cấp quyền của Android 14 không cho phím hướng của tay cầm đi tới công tắc; app không sửa được nên nói trước. */
internal const val PAD_ACCESS_NOTE = " Nếu tay cầm không tới được công tắc đó, bạn chạm màn hình để bật."

/**
 * Bản GitHub: "Tìm game trong máy" → mở thẳng màn cấp quyền của Android → quay lại thì tự quét
 * ([vn.aow.monika.library.DeviceScanner], đúng bộ quét của Thư viện) → mỗi game một nút Chơi.
 * Nút phụ "Chọn tệp game" mở trình chọn tệp, không cần quyền.
 */
@Composable
fun OnboardingRoute(onDone: (openLibrary: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scanner = AppGraph.library.scanner
    var phase by remember { mutableStateOf<OnboardingPhase>(OnboardingPhase.Start) }
    // Đã gửi người chơi sang màn cấp quyền và đang chờ quay lại (giữ qua xoay màn hình).
    var waitingAccess by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun scan() {
        if (phase is OnboardingPhase.Working) return
        phase = OnboardingPhase.Working("Đang tìm game trong máy…")
        scope.launch {
            val games = withContext(Dispatchers.IO) {
                runCatching { scanner.scan(AppGraph.config.current) { dirs -> phase = OnboardingPhase.Working("Đang tìm game trong máy… ($dirs thư mục)") } }
                runCatching { AppGraph.library.list() }.getOrDefault(emptyList())
            }
            phase = if (games.isNotEmpty()) OnboardingPhase.Found(games)
            else OnboardingPhase.Problem("Chưa thấy game nào trong máy. Hãy tải tệp game về (ví dụ vào thư mục Tải xuống) rồi bấm tìm lại, hoặc bấm Chọn tệp game.")
        }
    }

    fun accessReturned() {
        if (!waitingAccess) return
        waitingAccess = false
        if (scanner.canScanAll()) scan()
        else phase = OnboardingPhase.Problem("Monika chưa được cho phép đọc tệp nên chưa tìm được game. Bấm tìm lại và bật công tắc cho Aow Monika, hoặc bấm Chọn tệp game.")
    }

    val settingsAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { accessReturned() }
    val legacyAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { accessReturned() }
    // Android 10 trở xuống: hỏi quyền ghi trước khi chép game, để game không nằm lại ở thư mục riêng.
    val storageAsk = rememberStorageWriteAsk()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            phase = OnboardingPhase.Working("Đang thêm game…")
            phase = importForOnboarding(context, uris)
        }
    }

    fun findGames() {
        if (scanner.canScanAll()) { scan(); return }
        waitingAccess = true
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching { settingsAccess.launch(allFilesAccessIntent(context)) }.onFailure {
                runCatching { settingsAccess.launch(allFilesAccessIntent(context, appSpecific = false)) }.onFailure {
                    waitingAccess = false
                    phase = OnboardingPhase.Problem("Máy này không mở được trang cấp quyền. Bấm Chọn tệp game để thêm từng tệp.")
                }
            }
        } else {
            // Android 10 trở xuống: đọc và ghi chung một nhóm quyền, hỏi một lần (ghi để chép dữ liệu game OBB sau này).
            legacyAccess.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }

    // Có máy không trả kết quả về khi rời trang cài đặt: đọc lại quyền mỗi lần app hiện lại.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (waitingAccess && scanner.canScanAll()) accessReturned()
        }
    }

    val play = rememberOnboardingLaunch(onStarted = { onDone(true) }, onProblem = { notice = it })
    OnboardingNotice(notice, onDismiss = { notice = null }, onOpenLibrary = { notice = null; onDone(true) })
    OnboardingScreen(
        phase = phase,
        actions = OnboardingActions(
            primaryLabel = "Tìm game trong máy",
            primaryIcon = R.drawable.ic_fluent_search_24_regular,
            primaryNote = githubFindNote() + if (Build.VERSION.SDK_INT >= 30 && rememberGamepadMode()) PAD_ACCESS_NOTE else "",
            onPrimary = ::findGames,
            startTip = "Bấm Tìm game trong máy, Monika tự tìm và xếp game cho bạn.",
            secondaryLabel = "Chọn tệp game",
            onSecondary = { storageAsk { picker.launch(arrayOf("*/*")) } },
        ),
        onPlay = play,
        onFinish = { onDone(phase is OnboardingPhase.Found) },
    )
}
