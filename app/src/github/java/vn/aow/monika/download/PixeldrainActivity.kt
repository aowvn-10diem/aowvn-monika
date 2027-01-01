package vn.aow.monika.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.browser.DownloadSheet
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.GameMeta
import vn.aow.monika.ui.screens.openUrl
import vn.aow.monika.ui.theme.*

/** Trạng thái bảng Pixeldrain trước khi vào bảng tải chung. */
internal sealed interface PixeldrainState {
    data object Loading : PixeldrainState
    data class Picking(val title: String, val files: List<PixeldrainApi.FileInfo>) : PixeldrainState
    data class Failed(val message: String) : PixeldrainState
}

/**
 * [A109] Bản chính chủ gặp link Pixeldrain: nổi trên màn đang mở, hỏi API công khai rồi hiện bảng tải như
 * link thường. Danh sách `/l/` thì chọn từng tệp. Pixeldrain từ chối thì nói rõ và mở được trình duyệt ngoài.
 */
class PixeldrainActivity : ComponentActivity() {
    private var state by mutableStateOf<PixeldrainState>(PixeldrainState.Loading)
    /** Lượt tải đang hiện bảng "tên + nơi lưu". */
    private var current by mutableStateOf<DlJob?>(null)
    private val mine = mutableStateMapOf<String, DlJob>()
    private var url = ""
    private var meta: GameMeta? = null

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // diag: bỏ qua máy không cho giữ quyền thư mục — lượt lưu này vẫn dùng được quyền vừa cấp.
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val label = DocumentFile.fromTreeUri(this, uri)?.name ?: "Thư mục đã chọn"
            AppGraph.browserDownloads.pickedFolder = SaveDest.Folder(uri.toString(), label)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        url = intent.getStringExtra(EXTRA_URL).orEmpty()
        // Dựng lại sau khi bị hệ thống dọn: không tự tải lần nữa.
        if (url.isEmpty() || savedInstanceState != null) return finish()
        meta = GameMeta.fromJson(intent.getStringExtra(EXTRA_META))
        setContent {
            MonikaTheme {
                Box(Modifier.fillMaxSize()) {
                    val job = current
                    PixeldrainPanel(
                        state, visible = job == null, status = ::fileStatus,
                        onPick = { startFile(PixeldrainHost.fileUrl(it.id), it.name) },
                        onRetry = ::load,
                        onBrowser = { openUrl(this@PixeldrainActivity, PixeldrainHost.pageUrl(url)); finish() },
                        onClose = ::finish,
                    )
                    if (job != null) {
                        DownloadSheet(AppGraph.browserDownloads) { pickFolder.launch(null) }
                        LaunchedEffect(job) {
                            // Bảng tải đóng (Lưu / Hủy / chạm ra ngoài): còn danh sách thì quay lại, không thì xong việc.
                            snapshotFlow { AppGraph.browserDownloads.sheetFor === job }.dropWhile { !it }.first { !it }
                            current = null
                            if (state !is PixeldrainState.Picking) finish()
                        }
                    }
                }
            }
        }
        load()
    }

    private fun load() {
        state = PixeldrainState.Loading
        val api = PixeldrainApi(AppGraph.browserHttp)
        lifecycleScope.launch {
            try {
                when (val t = PixeldrainHost.target(url, AppGraph.config.current.downloadHosts)) {
                    is PixeldrainHost.Target.Single -> {
                        val info = t.infoId?.let { api.info(it) }
                        if (info != null && info.availability.isNotEmpty()) {
                            state = PixeldrainState.Failed(PixeldrainHost.errorText(info.availability, 403))
                        } else startFile(t.directUrl, info?.name.orEmpty())
                    }
                    is PixeldrainHost.Target.Listing -> {
                        val list = api.list(t.id)
                        state = if (list.files.isEmpty()) PixeldrainState.Failed("Danh sách này không còn tệp nào.")
                        else PixeldrainState.Picking(list.title, list.files)
                    }
                    PixeldrainHost.Target.Unsupported -> state = PixeldrainState.Failed("Link này không có tệp để tải thẳng.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: PixeldrainApi.Refused) {
                Diagnostics.opFail(this@PixeldrainActivity, Diagnostics.Op.DOWNLOAD, "pixeldrain-api", e, url, expected = { true })
                state = PixeldrainState.Failed(e.message.orEmpty())
            } catch (e: Exception) {
                Diagnostics.opFail(this@PixeldrainActivity, Diagnostics.Op.DOWNLOAD, "pixeldrain-api", e, url)
                state = PixeldrainState.Failed("Chưa kết nối được Pixeldrain. Kiểm tra mạng rồi thử lại.")
            }
        }
    }

    /** Chữ trạng thái của một tệp trong danh sách; null = chưa tải, hủy hoặc lỗi → chạm để tải (lại). */
    internal fun fileStatus(id: String): String? = when (mine[PixeldrainHost.fileUrl(id)]?.state) {
        DlState.RUNNING, DlState.READY, DlState.SAVING -> "Đang tải"
        DlState.SAVED -> "Đã lưu"
        DlState.FAILED, DlState.CANCELED, null -> null
    }

    /** Lượt tải do bảng này lo: đóng bảng thì lưu hộ, trình duyệt đóng không đụng tới. */
    internal fun track(directUrl: String, job: DlJob) {
        job.ownSheet = true
        mine[directUrl] = job
    }

    private fun startFile(directUrl: String, name: String) {
        val mgr = AppGraph.browserDownloads
        // Lượt lỗi cũ của cùng tệp (chạm thử lại) thì bỏ khỏi danh sách.
        mine[directUrl]?.let(mgr::dismiss)
        val job = mgr.start(directUrl, null, null, null, null, meta = meta, pixeldrainConfirmed = true)
        track(directUrl, job)
        BrowserDownloads.sanitize(name).takeIf { it.isNotBlank() }?.let { job.name = it }
        current = job
    }

    override fun onDestroy() {
        // Màn mất khi chưa chọn nơi lưu (đóng, bị dựng lại, bị hệ thống dọn) → lưu theo lựa chọn lần trước,
        // không để tệp nằm lại ở thư mục tạm.
        if (mine.isNotEmpty()) {
            val mgr = AppGraph.browserDownloads
            mine.values.forEach {
                if (it.state == DlState.FAILED) mgr.dismiss(it)
                else if (!it.confirmed && (it.state == DlState.RUNNING || it.state == DlState.READY)) mgr.confirm(it, it.name, mgr.defaultDest())
            }
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_META = "meta"

        fun start(context: Context, url: String, meta: GameMeta? = null) {
            context.startActivity(
                Intent(context, PixeldrainActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_META, meta?.toJson())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
internal fun BoxScope.PixeldrainPanel(
    state: PixeldrainState,
    visible: Boolean,
    status: (id: String) -> String?,
    onPick: (PixeldrainApi.FileInfo) -> Unit,
    onRetry: () -> Unit,
    onBrowser: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    MonikaMenuSheet(
        visible, onClose, actions = emptyList(),
        title = when (state) {
            PixeldrainState.Loading -> "Đang hỏi Pixeldrain…"
            is PixeldrainState.Picking -> state.title.ifBlank { "Chọn tệp để tải" }
            is PixeldrainState.Failed -> "Chưa tải được"
        },
        subtitle = PixeldrainHost.WARNING,
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    PixeldrainState.Loading -> Spinner()
                    is PixeldrainState.Picking -> state.files.forEach { f ->
                        val label = status(f.id)
                        SheetRow(
                            f.name.ifBlank { f.id }, icon = R.drawable.ic_fluent_arrow_download_24_regular,
                            subtitle = listOfNotNull(
                                f.size.takeIf { it >= 0 }?.let { Formatter.formatShortFileSize(context, it) },
                                label,
                            ).joinToString(" · ").ifBlank { null },
                            onClick = if (label != null) null else ({ onPick(f) }),
                        )
                    }
                    is PixeldrainState.Failed -> {
                        Text(state.message, style = Monika.type.body, color = SheetColors.textSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SheetChip("Mở trình duyệt ngoài", true, onClick = onBrowser)
                            SheetChip("Thử lại", false, onClick = onRetry)
                        }
                    }
                }
            }
        },
    )
}
