package vn.aow.monika.ui.ghep

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import vn.aow.monika.AppGraph
import vn.aow.monika.ghep.GhepEngineImpl
import vn.aow.monika.ghep.GhepRequest
import vn.aow.monika.ghep.GhepRequests

/**
 * Phủ màn Ghép bản Việt hóa lên ứng dụng khi có [GhepRequests.pending]. Đặt SAU nội dung chính trong `setContent`;
 * khi không có yêu cầu thì không vẽ gì (state Idle). [downloadHttp]: máy khách tải đã chặn host lạ (github: `AppGraph.downloadHttp`).
 */
@Composable
fun GhepHost(downloadHttp: okhttp3.OkHttpClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember {
        GhepController(GhepEngineImpl(context.applicationContext, AppGraph.config, downloadHttp), scope)
    }
    val request by GhepRequests.pending.collectAsState()
    val state by controller.state.collectAsState()

    LaunchedEffect(request) {
        when (val r = request) {
            is GhepRequest.Source -> controller.open(r.uri, r.label)
            is GhepRequest.Entry -> controller.openEntry(r.entry)
            null -> return@LaunchedEffect
        }
        GhepRequests.pending.value = null
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Quyền đọc thư mục giữ qua lần mở sau; không xin được thì vẫn quét trong phiên này.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            controller.addFolderAndRescan(uri)
        }
    }

    // Tệp đơn: ROM hoặc tệp nén zip/rar/7z chứa ROM.
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.addFileAndRescan(uri)
    }

    GhepScreen(
        state = state,
        onPickFolder = { pickFolder.launch(null) },
        onRescan = controller::rescan,
        onChoose = controller::choose,
        onApply = controller::apply,
        onClose = controller::close,
        onRetry = controller::retry,
        onPickFile = { pickFile.launch(arrayOf("*/*")) },
        onAllowStorage = rememberStorageAccessRequest(controller::rescan),
        onStopScan = controller::stopScan,
    )
}
