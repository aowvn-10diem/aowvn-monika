package vn.aow.monika.ui.screens

import vn.aow.monika.ui.theme.StatusBarCover
import vn.aow.monika.ui.theme.MonikaIcon
import kotlinx.coroutines.launch
import vn.aow.monika.ui.theme.Spinner
import vn.aow.monika.AppGraph
import android.app.DownloadManager
import android.content.Context
import android.os.StatFs
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import vn.aow.monika.R
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.theme.CircleButton
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.EmptyState
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.GradientProgress
import vn.aow.monika.ui.theme.Illustration
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaDialog
import vn.aow.monika.ui.theme.MonikaHeader
import vn.aow.monika.ui.theme.MonikaTextField
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.SoftPillButton
import java.io.File

private data class DownloadRow(
    val id: Long,
    val title: String,
    val status: Int,
    val done: Long,
    val total: Long,
    val speed: Long,
    /** File trên máy (null nếu chưa xong). Đã giải nén vào thư viện thì file gốc không còn. */
    val file: File? = null,
)

private data class StorageInfo(val total: Long, val free: Long, val games: Long)

/** Màn "Tải xuống": dung lượng máy + các lượt tải của app (đọc từ DownloadManager, cập nhật mỗi giây). */
@Composable
fun DownloadsScreen(
    onOpenLibrary: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    /** V193 seam test: production gọi BrowserDownloads; test tiêm bản giả để đếm request. */
    startDownload: (url: String, pixeldrainConfirmed: Boolean) -> Unit = { url, pixeldrainConfirmed ->
        AppGraph.browserDownloads.start(url, null, null, null, null, confirmed = true, pixeldrainConfirmed = pixeldrainConfirmed)
    },
) {
    val context = LocalContext.current
    val c = Monika.colors
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Bản lần trước → mở tab là có ngay; null = chưa đọc lần nào.
    // Lần mở đầu chưa có bản cũ: đọc đồng bộ ngay (truy vấn DownloadManager chỉ vài ms) → không bao giờ có khung trống/vòng xoay.
    var loaded by remember { mutableStateOf(lastRows ?: runCatching { queryDownloads(context, emptyMap()) }.getOrNull()) }
    val rows = loaded.orEmpty()
    // Dung lượng máy đọc tức thì (StatFs); phần "Game" quét thư mục chậm hơn → cập nhật sau, thẻ vẫn hiện sẵn.
    var storage by remember { mutableStateOf(lastStorage ?: runCatching { quickStorage(context) }.getOrNull()) }
    var tick by remember { mutableStateOf(0) }
    // V193 G2: chỉ tải Pixeldrain khi người dùng dán link + xác nhận cảnh báo.
    var linkOpen by remember { mutableStateOf(false) }

    LaunchedEffect(tick) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Quét dung lượng thư mục game (có thể mất vài giây) chạy riêng, không chặn danh sách tải.
            launch { storage = withContext(Dispatchers.IO) { readStorage(context) }.also { lastStorage = it } }
            val last = mutableMapOf<Long, Long>()
            while (true) {
                val now = withContext(Dispatchers.IO) { queryDownloads(context, last) }
                loaded = now; lastRows = now
                now.forEach { last[it.id] = it.done }
                delay(1000)
            }
        }
    }

    val active = rows.filter { it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING || it.status == DownloadManager.STATUS_PAUSED }
    val done = rows.filter { it.status == DownloadManager.STATUS_SUCCESSFUL }
    val failed = rows.filter { it.status == DownloadManager.STATUS_FAILED }
    val dm = context.getSystemService(DownloadManager::class.java)

    Screen {
        // V152 (targetSdk 36, edge-to-edge bắt buộc): cộng phần thanh hệ thống dưới vào khoảng chừa của menu nổi.
        val bottomClearance = vn.aow.monika.ui.theme.dockContentClearance()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomClearance), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { if (header != null) header() else MonikaHeader("Tải xuống") }
            storage?.let { s -> item { StorageCard(s) } }
            item { SoftPillButton("Tải từ link", { linkOpen = true }, R.drawable.ic_fluent_link_24_regular) }
            item { SectionRow("Đang tải xuống", active.size) }
            if (loaded == null) item { Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Spinner() } }
            else if (active.isEmpty()) item {
                Text("Không có lượt tải nào. Bấm \"Tải game\" trong bài viết để bắt đầu.", style = Monika.type.body, color = c.textSecondary)
            }
            items(active, key = { it.id }) { r -> ActiveRow(r) { dm.remove(r.id); tick++ } }
            if (failed.isNotEmpty()) {
                item { SectionRow("Lỗi", failed.size) }
                items(failed, key = { it.id }) { r -> DoneRow(r, ok = false) { dm.remove(r.id); tick++ } }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionRow("Đã hoàn thành", done.size) }
                    if (done.isNotEmpty()) SoftPillButton("Xóa tất cả", { done.forEach { dm.remove(it.id) }; tick++ }, R.drawable.ic_fluent_delete_24_regular)
                }
            }
            if (loaded != null && done.isEmpty() && active.isEmpty()) item {
                EmptyState(R.drawable.fluent3d_package, "Chưa tải gì", "Game tải xong sẽ tự giải nén vào Thư viện.")
            }
            items(done, key = { it.id }) { r ->
                DoneRow(r, ok = true, onOpen = { openDone(context, r, onOpenLibrary) }) { dm.remove(r.id); tick++ }
            }
        }

        if (linkOpen) LinkDownloadDialog(startDownload = startDownload, onDismiss = { linkOpen = false })
        StatusBarCover()
    }
}

/**
 * V193: hộp "Tải từ link" — một chỗ duy nhất chứa điều kiện + cờ cảnh báo Pixeldrain.
 * [useDialog] = false chỉ dùng cho test Robolectric một semantics root; production luôn true.
 */
@Composable
internal fun LinkDownloadDialog(
    startDownload: (url: String, pixeldrainConfirmed: Boolean) -> Unit,
    onDismiss: () -> Unit,
    useDialog: Boolean = true,
) {
    val context = LocalContext.current
    val c = Monika.colors
    var linkText by remember { mutableStateOf("") }
    val onConfirm = onConfirm@{
        val url = linkText.trim()
        // [A109] Bản chính chủ: dán link Pixeldrain (kể cả danh sách /l/) đi cùng đường với link trong bài.
        if (vn.aow.monika.download.PixeldrainRoute.take(context, url)) {
            onDismiss()
            return@onConfirm
        }
        val direct = vn.aow.monika.download.PixeldrainHost.manualDirect(url, AppGraph.config.current.downloadHosts)
            ?: url.takeIf { it.isNotBlank() && !vn.aow.monika.download.PixeldrainHost.matches(it) }
        if (direct == null) {
            Toast.makeText(context, "Link Pixeldrain này chưa hỗ trợ tải trong app. Mở bằng trình duyệt.", Toast.LENGTH_LONG).show()
        } else {
            // Chỉ đồng ý cảnh báo Pixeldrain khi chính link dán là Pixeldrain (đã thấy cảnh báo ở trên).
            startDownload(direct, vn.aow.monika.download.PixeldrainHost.matches(url))
            Toast.makeText(context, "Đang tải…", Toast.LENGTH_SHORT).show()
        }
        onDismiss()
    }
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        SoftPillButton("Dán từ bộ nhớ tạm", {
            val text = vn.aow.monika.download.ClipboardLink.read(context)
            if (text == null) Toast.makeText(context, "Bộ nhớ tạm không có văn bản để dán.", Toast.LENGTH_SHORT).show()
            else linkText = text
        }, R.drawable.ic_fluent_copy_24_regular)
        MonikaTextField(linkText, { linkText = it }, "Dán link tải", Modifier.fillMaxWidth().testTag("link-field"), onEnter = onDismiss)
        if (vn.aow.monika.download.PixeldrainHost.matches(linkText)) {
            Text(vn.aow.monika.download.PixeldrainHost.WARNING, style = Monika.type.caption, color = c.textSecondary)
            Text("Chỉ tải nếu bạn tin nguồn.", style = Monika.type.caption, color = c.textSecondary)
        } else {
            Text("Chỉ tải tệp từ nguồn bạn tin cậy.", style = Monika.type.caption, color = c.textSecondary)
        }
    }
    if (useDialog) {
        MonikaDialog(
            onDismissRequest = onDismiss,
            title = "Tải từ link",
            confirm = { GradientButton("Tiếp tục tải", onConfirm, height = 46.dp) },
            dismiss = { DarkButton("Hủy", onDismiss) },
            content = body,
        )
    } else {
        // Test seam: cùng body/nút production, không dựng cửa sổ dialog (Robolectric 2 semantics root).
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            body()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DarkButton("Hủy", onDismiss)
                GradientButton("Tiếp tục tải", onConfirm, height = 46.dp)
            }
        }
    }
}

@Composable
private fun SectionRow(title: String, count: Int) {
    val c = Monika.colors
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Monika.type.sectionTitle, color = c.text)
        Text("  ($count)", style = Monika.type.body, color = c.textSecondary)
    }
}

@Composable
private fun StorageCard(s: StorageInfo) {
    val c = Monika.colors
    val used = s.total - s.free
    val usedRatio = if (s.total > 0) used.toFloat() / s.total else 0f
    val gameRatio = if (s.total > 0) s.games.toFloat() / s.total else 0f
    MonikaCard(Modifier.fillMaxWidth(), shape = Radius.large, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                val track = c.track
                Canvas(Modifier.size(104.dp)) {
                    val stroke = 12.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                    drawArc(
                        Brush.sweepGradient(listOf(Color(0xFFFFB052), Color(0xFFFF7F78), Color(0xFFE95CC8), Color(0xFFFFB052))),
                        -90f, 360f * usedRatio, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(gb(s.total), style = Monika.type.cardTitle, color = c.text)
                    Text("Tổng", style = Monika.type.caption, color = c.textSecondary)
                }
            }
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Dung lượng lưu trữ", style = Monika.type.cardTitle, color = c.text)
                Text("Đã dùng ${gb(used)} / ${gb(s.total)}", style = Monika.type.caption, color = c.textSecondary)
                GradientProgress(usedRatio)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Legend(Color(0xFFFFA44F), "Game", gb(s.games))
                    Legend(c.textTertiary, "Còn trống", gb(s.free))
                }
                if (gameRatio > 0f) Spacer(Modifier.height(0.dp))
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, value: String) {
    val c = Monika.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(Radius.pill).background(color))
        Column(Modifier.padding(start = 6.dp)) {
            Text(label, style = Monika.type.caption, color = c.textSecondary)
            Text(value, style = Monika.type.caption, color = c.text)
        }
    }
}

@Composable
private fun ActiveRow(r: DownloadRow, onCancel: () -> Unit) {
    val c = Monika.colors
    val p = if (r.total > 0) r.done.toFloat() / r.total else 0f
    MonikaCard(Modifier.fillMaxWidth(), shape = Radius.medium, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(Radius.thumb).background(Brush.linearGradient(listOf(Color(0xFFFFB052), Color(0xFFE95CC8)))), contentAlignment = Alignment.Center) {
                Illustration(R.drawable.fluent3d_package, Modifier.size(40.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(r.title, style = Monika.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${mb(r.done)} / ${if (r.total > 0) mb(r.total) else "?"}", style = Monika.type.caption, color = c.textSecondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { GradientProgress(p) }
                    Text("  ${(p * 100).toInt()}%", style = Monika.type.caption, color = c.text)
                }
                val eta = if (r.speed > 0 && r.total > 0) (r.total - r.done) / r.speed else -1
                Text(
                    when (r.status) {
                        DownloadManager.STATUS_PENDING -> "Đang chờ…"
                        DownloadManager.STATUS_PAUSED -> "Tạm dừng (chờ mạng)"
                        else -> "Đang tải… ${mb(r.speed)}/s" + if (eta >= 0) " • Còn ${formatEta(eta)}" else ""
                    },
                    style = Monika.type.caption, color = c.textSecondary,
                )
            }
            CircleButton(R.drawable.ic_fluent_dismiss_24_regular, "Hủy tải", onCancel, size = 44.dp)
        }
    }
}

@Composable
private fun DoneRow(r: DownloadRow, ok: Boolean, onOpen: (() -> Unit)? = null, onRemove: () -> Unit) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth(), shape = Radius.medium, padding = PaddingValues(12.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(Radius.thumb).background(c.surfaceSoft), contentAlignment = Alignment.Center) {
                Illustration(R.drawable.fluent3d_package, Modifier.size(34.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(r.title, style = Monika.type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val hint = when {
                    !ok -> "Tải thất bại"
                    r.file?.extension?.lowercase() in setOf("apk", "apks", "xapk", "apkm") -> "${mb(r.total)} • Bấm để cài đặt"
                    r.file != null -> "${mb(r.total)} • Bấm để giải nén & thêm vào Thư viện"
                    else -> "${mb(r.total)} • Đã vào Thư viện · bấm để mở"
                }
                Text(hint, style = Monika.type.caption, color = if (ok) c.textSecondary else c.danger)
            }
            if (ok) MonikaIcon(R.drawable.ic_fluent_checkmark_circle_24_filled, "Xong", Modifier.size(26.dp), tint = c.success)
            CircleButton(R.drawable.ic_fluent_dismiss_24_regular, "Xóa khỏi danh sách", onRemove, size = 40.dp)
        }
    }
}

// Giữ giữa các lần mở tab (trong phiên chạy app).
private var lastRows: List<DownloadRow>? = null
private var lastStorage: StorageInfo? = null

private fun queryDownloads(context: Context, last: Map<Long, Long>): List<DownloadRow> {
    val dm = context.getSystemService(DownloadManager::class.java)
    return dm.query(DownloadManager.Query())?.use { cur ->
        buildList {
            while (cur.moveToNext()) {
                val id = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val done = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                add(
                    DownloadRow(
                        id = id,
                        title = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty(),
                        status = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        done = done,
                        total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                        speed = (done - (last[id] ?: done)).coerceAtLeast(0),
                        file = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                            ?.let { android.net.Uri.parse(it).path }?.let(::File)?.takeIf { it.exists() },
                    )
                )
            }
        }.sortedByDescending { it.id }
    }.orEmpty()
}

/** Bấm 1 lượt đã tải xong: APK → cài; file còn nằm ở thư mục tải → giải nén vào thư viện; đã vào thư viện → mở tab. */
private fun openDone(context: Context, r: DownloadRow, onOpenLibrary: () -> Unit) {
    val f = r.file
    when {
        f == null -> onOpenLibrary()
        f.extension.lowercase() in setOf("apk", "apks", "xapk", "apkm") -> runCatching { vn.aow.monika.apkinstall.ApkInstallFlow.start(context, f) }
        else -> {
            vn.aow.monika.library.ImportWorker.enqueue(context, f, AppGraph.prefs.downloadMeta(r.id))
            android.widget.Toast.makeText(context, "Đang giải nén vào Thư viện…", android.widget.Toast.LENGTH_SHORT).show()
            onOpenLibrary()
        }
    }
}

private fun quickStorage(context: Context): StorageInfo {
    val stat = StatFs(GameStorage.root(context).path)
    return StorageInfo(stat.totalBytes, stat.availableBytes, 0L)
}

private fun readStorage(context: Context): StorageInfo {
    val root = GameStorage.root(context)
    val stat = StatFs(root.path)
    val games = GameStorage.games(context).walkTopDown().filter(File::isFile).sumOf { it.length() }
    return StorageInfo(stat.totalBytes, stat.availableBytes, games)
}

private fun gb(bytes: Long) = "%.1f GB".format(bytes / 1_073_741_824.0).replace('.', ',')
private fun mb(bytes: Long) = if (bytes >= 1_073_741_824) gb(bytes) else "%.1f MB".format(bytes / 1_048_576.0).replace('.', ',')
private fun formatEta(sec: Long) = if (sec >= 3600) "${sec / 3600} giờ" else if (sec >= 60) "${sec / 60} phút" else "$sec giây"
