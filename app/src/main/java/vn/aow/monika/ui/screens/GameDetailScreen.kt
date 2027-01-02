package vn.aow.monika.ui.screens

import vn.aow.monika.ui.theme.LocalGamepadMode
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.LocalWindowKind
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.config.ExternalApp
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameInfoResolver
import vn.aow.monika.library.GameSaveBackup
import vn.aow.monika.runner.LaunchResult
import vn.aow.monika.ui.MainActivity
import vn.aow.monika.ui.theme.CircleButton
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.dockContentClearance
import vn.aow.monika.ui.theme.EmptyState
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Illustration
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaHeader
import vn.aow.monika.ui.theme.MonikaIcon
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.Spinner
import vn.aow.monika.ui.theme.Tag
import vn.aow.monika.ui.theme.artworkScrim
import vn.aow.monika.ui.theme.pressable
import vn.aow.monika.ui.theme.primaryGradient
import java.io.File
import java.util.Locale

/**
 * Mở trang chi tiết của game (V139): chuyển sang MainActivity kèm khóa game.
 * Dùng lại đường điều hướng sẵn có nên không phải đụng tới màn Thư viện đang sửa ở #428.
 */
internal fun openGamePage(context: Context, game: Game) {
    context.startActivity(
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_GAME_KEY, game.key)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )
}

/** Trang chi tiết 1 game: ảnh bìa, tên, hệ máy, dung lượng, đường dẫn + thanh Tác vụ (Chơi · Save · Bản vá · Xóa). */
@Composable
internal fun GameDetailScreen(game: Game, onPlay: (Game) -> Unit, onBack: () -> Unit, onDelete: (Game) -> Unit = {}) {
    val c = Monika.colors
    val context = LocalContext.current
    var confirmDelete by rememberSaveable(game.key) { mutableStateOf(false) }
    // Dung lượng tính 1 lần cho mỗi game, trên IO (cây thư mục game có thể rất lớn); không tính lại khi vẽ lại.
    val sizeText by produceState("Đang tính…", game.key) {
        value = withContext(Dispatchers.IO) { sizeLabel(GameSizeMeter(context).size(game)) }
    }
    // Mục Save: danh sách save hiện có + nhập/chia sẻ. Nhập xong thì đọc lại danh sách.
    var saveReload by remember(game.key) { mutableIntStateOf(0) }
    val saveList by rememberSaveList(game, saveReload)
    val saveActions = rememberGameSaveActions(game) { saveReload++ }
    // Vá xong: Thư viện quét lại để hiện bản "(Việt hóa)" vừa tạo.
    val patch = rememberPatchAction(onPatched = { vn.aow.monika.ghep.GhepRequests.completed.value++ })
    // Giữ cả hai vị trí cuộn ngoài nhánh bố cục để xoay máy không mất chỗ.
    val scroll = rememberScrollState()
    val leftScroll = rememberScrollState()
    val kind = LocalWindowKind.current
    val scope = rememberCoroutineScope()
    // Tay cầm: mở trang là khung chọn nằm ở "Chơi", bấm A lần nữa là vào game (nút B đã là quay lại).
    val playFocus = remember { FocusRequester() }
    val gamepad = LocalGamepadMode.current
    if (gamepad) LaunchedEffect(game.key) { runCatching { playFocus.requestFocus() } }
    var saveTop by remember(game.key) { mutableIntStateOf(0) }
    // Đỉnh khung cuộn chứa Save: trừ đi để không tính cả thanh tiêu đề vào quãng cuộn.
    var viewportTop by remember(game.key) { mutableIntStateOf(0) }
    val viewport = Modifier.onGloballyPositioned { viewportTop = it.positionInRoot().y.toInt() }
    Screen {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            MonikaHeader(
                "Trang game",
                left = { CircleButton(R.drawable.ic_fluent_arrow_left_24_regular, "Quay lại", onBack) },
            )
            val bottom = dockContentClearance()
            val title: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(game.name, style = Monika.type.pageTitle, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag(game.system?.name ?: if (game.needsExtract) "Chưa giải nén" else "Chưa nhận diện")
                        if (game.external) Tag("Có sẵn trong máy")
                        ExperimentalTag(gameIsExperimental(game))
                    }
                }
            }
            val actions: @Composable () -> Unit = {
                GameTaskBar(
                    onPlay = { onPlay(game) },
                    onDelete = { confirmDelete = true },
                    onSave = { scope.launch { scroll.animateScrollTo(saveTop - viewportTop) } },
                    onPatch = if (canPatch(game)) ({ patch.start(game) }) else null,
                    patching = patch.busy,
                    external = game.external,
                    playModifier = Modifier.focusRequester(playFocus),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val details: @Composable () -> Unit = {
                MonikaCard(Modifier.fillMaxWidth(), shape = Radius.large, padding = PaddingValues(16.dp)) {
                    DetailRow("Hệ máy", game.system?.name ?: if (game.needsExtract) "Chưa giải nén" else "Chưa nhận diện")
                    DetailRow("Dung lượng", sizeText)
                    DetailRow("Đường dẫn", (game.entry ?: game.dir).path)
                }
            }
            val saves: @Composable () -> Unit = {
                // Mốc cuộn tới mục Save: vị trí trong nội dung = vị trí trên màn hình + đã cuộn.
                Box(Modifier.onGloballyPositioned { saveTop = (it.positionInRoot().y + scroll.value).toInt() }) {
                    GameSaveSection(
                        state = saveList,
                        busy = saveActions.busy,
                        onImport = saveActions.onImport,
                        onExport = saveActions.onExport,
                    )
                }
            }
            // Xoay ngang (V211): hai cột. Trái là bìa và nút Chơi, phải là thông tin và save.
            if (kind == WindowKind.PORTRAIT) Column(
                Modifier.fillMaxSize().then(viewport).verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GameArtwork(game, Modifier.fillMaxWidth().aspectRatio(ArtworkRatio))
                title()
                // Nút Chơi ngay dưới tên: người chơi mở trang này để chơi, thông tin tệp để cuối trang.
                actions()
                saves()
                details()
            } else Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier.weight(0.45f).fillMaxHeight().verticalScroll(leftScroll).padding(bottom = bottom),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (kind == WindowKind.SHORT_LANDSCAPE) {
                        // Màn thấp: bìa thu nhỏ cạnh tên để nút Chơi không bị đẩy khỏi màn.
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            GameArtwork(game, Modifier.size(80.dp), compact = true)
                            Box(Modifier.weight(1f)) { title() }
                        }
                    } else {
                        GameArtwork(game, Modifier.fillMaxWidth().aspectRatio(ArtworkRatio))
                        title()
                    }
                    actions()
                }
                Column(
                    Modifier.weight(0.55f).fillMaxHeight().then(viewport).verticalScroll(scroll).padding(bottom = bottom),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    saves()
                    details()
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(if (game.external) "Ẩn khỏi Thư viện?" else "Xóa game?", style = Monika.type.cardTitle, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (game.external) {
                    Text(
                        "Chỉ ẩn \"${game.name}\" khỏi Thư viện. Tệp game trong máy và save không bị xóa:\n${game.entry?.path.orEmpty()}",
                        style = Monika.type.body, color = c.textSecondary,
                    )
                } else {
                    Text(
                        "Sẽ xóa: thư mục game \"${game.name}\" ($sizeText) trong kho Monika.",
                        style = Monika.type.body, color = c.text,
                    )
                    Text(
                        "Được giữ lại: save của giả lập và mọi thư mục khác trong kho. " +
                            "Toàn bộ thư mục game (mọi tệp, kể cả save đuôi lạ) được sao lưu vào " +
                            "${vn.aow.monika.library.GameSaveBackup.DIR} trước khi xóa.",
                        style = Monika.type.caption, color = c.textSecondary,
                    )
                }
            }
        },
        confirmButton = {
            GradientButton(if (game.external) "Ẩn" else "Xóa game", { confirmDelete = false; onDelete(game) }, height = 52.dp)
        },
        dismissButton = { DarkButton("Hủy", { confirmDelete = false }) },
        containerColor = c.surface, shape = Radius.large,
    )
}

/** Ảnh bìa từ bài viết, icon đọc trong file game, hoặc minh họa 3D khi chưa có ảnh. */
@Composable
private fun GameArtwork(game: Game, modifier: Modifier, compact: Boolean = false) {
    val c = Monika.colors
    val cover = game.meta?.cover
    val icon = cover != null && GameInfoResolver.isIcon(cover)
    Box(
        modifier.clip(Radius.hero)
            .background(if (icon) Brush.linearGradient(listOf(c.surfaceSoft, c.track)) else systemGradient(game.system, c)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon -> AsyncImage(
                cover, null, contentScale = ContentScale.Fit,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                modifier = Modifier.sizeIn(maxWidth = 112.dp, maxHeight = 112.dp).fillMaxSize().clip(Radius.small),
            )
            cover != null -> {
                AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(artworkScrim(0.4f)))
            }
            else -> CoverPlaceholder(game, waiting = false, compact = compact)
        }
    }
}

/** Một dòng thông tin: nhãn cố định bên trái, giá trị co giãn bên phải. */
@Composable
private fun DetailRow(label: String, value: String) {
    val c = Monika.colors
    // Cột nhãn nở theo cỡ chữ hệ thống để nhãn không dính vào giá trị khi người chơi phóng chữ.
    val labelWidth = with(LocalDensity.current) { 12.sp.toDp() } * 6.5f + 12.dp
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, style = Monika.type.caption, color = c.textSecondary, modifier = Modifier.width(labelWidth))
        Text(value, style = Monika.type.body, color = c.text, modifier = Modifier.weight(1f), maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/** Khung bìa theo tỉ lệ vàng: trên điện thoại dọc, phần bìa và phần tên kèm nút Chơi cùng nằm trong nửa trên màn. */
private const val ArtworkRatio = 1.618f

/**
 * Thanh Tác vụ của trang game: nút "Chơi" rộng cả hàng, dưới là Save · Vá Việt hóa · Xóa.
 * Save cuộn tới mục Save bên dưới. Game không vá được trong app ([canPatch]) thì không hiện nút Vá.
 */
@Composable
internal fun GameTaskBar(
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onPatch: (() -> Unit)? = null,
    patching: Boolean = false,
    external: Boolean = false,
    playModifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GradientButton("Chơi", onPlay, playModifier.fillMaxWidth(), icon = R.drawable.ic_fluent_play_24_filled)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TaskAction("Save", R.drawable.ic_fluent_save_24_regular, onSave)
            if (onPatch != null) TaskAction(if (patching) "Đang vá…" else "Vá Việt hóa", R.drawable.ic_fluent_archive_24_regular, onPatch, enabled = !patching)
            TaskAction(if (external) "Ẩn" else "Xóa", R.drawable.ic_fluent_delete_24_regular, onDelete)
        }
    }
}

@Composable
private fun RowScope.TaskAction(label: String, @DrawableRes icon: Int, onClick: () -> Unit, enabled: Boolean = true) {
    val c = Monika.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier.weight(1f).clip(Radius.small).background(c.surface)
            .then(if (enabled) Modifier.pressable(interaction, onClick, shape = Radius.small) else Modifier)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonikaIcon(icon, null, Modifier.size(24.dp), tint = c.text)
        Text(
            label, style = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight),
            color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Kết quả đo dung lượng một cây thư mục: tổng + đã đọc được **toàn bộ** cây chưa. */
internal data class FolderSize(val bytes: Long, val complete: Boolean)

/**
 * Kích thước tệp **có báo lỗi**: `File.length()` trả **0** khi không đọc được metadata (tệp mất,
 * mất quyền, lỗi I/O) nên không dùng — 0 sẽ bị cộng như tệp rỗng và tổng bị thiếu mà không biết.
 * Dùng `Files.size` (ném `IOException`) → null + `Diagnostics.recordHandled("thu-vien", …)`.
 * Tệp rỗng thật vẫn trả 0 (không lỗi).
 */
internal fun fileSizeBytes(context: Context, file: File): Long? = try {
    java.nio.file.Files.size(file.toPath())
} catch (t: Throwable) {
    Diagnostics.recordHandled(context, "thu-vien", "đo dung lượng: đọc kích thước ${file.name}", t)
    null
}

/**
 * Đo dung lượng game: file lẻ của game quét được, hoặc **toàn bộ** cây thư mục game của Monika
 * (không giới hạn độ sâu).
 *
 * Trả về **null** (= hiện "Chưa rõ") khi không đọc được thư mục, **hoặc khi chỉ đọc được một phần
 * cây** (thư mục con bị chặn quyền, tệp lỗi, **không xác định được symlink**, gặp symlink) —
 * không trả tổng thiếu như số chắc chắn. 0 khi thư mục rỗng đọc được trọn.
 *
 * Mọi lỗi đọc đều ghi `Diagnostics.recordHandled("thu-vien", …)` (không nuốt im lặng).
 * Ba tham số lambda có mặt để test giả lập lỗi I/O/quyền; chạy thật để mặc định.
 */
internal class GameSizeMeter(
    private val context: Context,
    private val list: ((File) -> Array<File>?)? = null,
    private val length: ((File) -> Long?)? = null,
    /** null = **không xác định được** (lỗi I/O/quyền) → coi như chưa đọc đủ cây. */
    private val isSymlink: ((File) -> Boolean?)? = null,
) {

    /** Tổng dung lượng; null khi chưa đọc được trọn cây (UI hiện "Chưa rõ"). */
    fun size(game: Game): Long? = folder(game)?.takeIf { it.complete }?.bytes

    /** Như [size] nhưng giữ cả cờ "đọc được trọn cây" để test/ghi chú. */
    fun folder(game: Game): FolderSize? {
        val entry = game.entry
        if (game.external && entry != null && entry.isFile) {
            val bytes = lengthOf(entry) ?: return FolderSize(0L, complete = false)
            return FolderSize(bytes, complete = true)
        }
        val root = game.dir
        if (!root.isDirectory) return null
        return folderSize(root)
    }

    private fun children(dir: File): Array<File>? {
        if (list != null) {
            return list.invoke(dir).also {
                if (it == null) {
                    Diagnostics.recordHandled(context, "thu-vien", "đo dung lượng: không liệt kê được ${dir.name}", null)
                }
            }
        }
        return try {
            dir.listFiles()
        } catch (t: Throwable) {
            Diagnostics.recordHandled(context, "thu-vien", "đo dung lượng: liệt kê thư mục", t)
            null
        }
    }

    private fun lengthOf(file: File): Long? {
        if (length != null) {
            return length.invoke(file).also {
                if (it == null) {
                    Diagnostics.recordHandled(context, "thu-vien", "đo dung lượng: không đọc được kích thước ${file.name}", null)
                }
            }
        }
        return fileSizeBytes(context, file)
    }

    /** true/false, hoặc null khi không kiểm được (lỗi I/O/quyền) — null làm cây "chưa đọc đủ". */
    private fun symlinkOf(file: File): Boolean? {
        if (isSymlink != null) {
            return isSymlink.invoke(file).also {
                if (it == null) {
                    Diagnostics.recordHandled(
                        context, "thu-vien", "đo dung lượng: không xác định được liên kết tượng trưng ${file.name}", null,
                    )
                }
            }
        }
        return try {
            java.nio.file.Files.isSymbolicLink(file.toPath())
        } catch (t: Throwable) {
            Diagnostics.recordHandled(context, "thu-vien", "đo dung lượng: kiểm tra liên kết tượng trưng", t)
            null
        }
    }

    /**
     * Tổng dung lượng cả cây, tính bằng vòng lặp (không đệ quy sâu, không giới hạn tầng).
     * [FolderSize.complete] = false khi có mục không đọc được (thư mục không liệt kê được, tệp lỗi,
     * **không kiểm được symlink**) hoặc gặp symlink (không đi theo để tránh lặp) — tổng chỉ là mức tối thiểu.
     */
    fun folderSize(root: File): FolderSize {
        var total = 0L
        var complete = true
        val pending = ArrayDeque<File>().apply { add(root) }
        while (pending.isNotEmpty()) {
            val dir = pending.removeFirst()
            val children = children(dir)
            if (children == null) {
                complete = false
                continue
            }
            for (child in children) {
                when (symlinkOf(child)) {
                    true -> {
                        // Bỏ qua liên kết để không lặp vô hạn, nhưng không coi là đã đọc đủ cây.
                        complete = false
                        continue
                    }
                    null -> {
                        // Không xác định được có phải symlink hay không → chưa chứng minh đọc đủ.
                        complete = false
                        continue
                    }
                    false -> Unit
                }
                if (child.isDirectory) {
                    pending.add(child)
                } else {
                    val bytes = lengthOf(child)
                    if (bytes == null) complete = false else total += bytes
                }
            }
        }
        return FolderSize(total, complete)
    }
}

/** Nhãn hiển thị của dung lượng: null = không đọc được, 0 = thư mục rỗng. */
internal fun sizeLabel(bytes: Long?): String = when {
    bytes == null -> "Chưa rõ"
    bytes == 0L -> "0 B"
    else -> formatGameSize(bytes)
}

/** "1,2 GB" / "640 MB" / "512 B"; chưa đọc được thì "Chưa rõ". */
internal fun formatGameSize(bytes: Long): String {
    if (bytes <= 0L) return "Chưa rõ"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) { value /= 1024; unit++ }
    val pattern = if (unit == 0 || value >= 100) "%.0f" else "%.1f"
    return pattern.format(Locale.US, value).replace('.', ',') + " " + units[unit]
}

/** Màn điều hướng của trang chi tiết: tìm game theo khóa, giữ luồng chạy/xóa hiện có. */
@Composable
fun GameDetailRoute(gameKey: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var game by remember(gameKey) { mutableStateOf(AppGraph.library.cached?.firstOrNull { it.key == gameKey }) }
    var loading by remember(gameKey) { mutableStateOf(game == null) }
    var message by remember { mutableStateOf<String?>(null) }
    // Thông báo kèm đường dẫn bản sao lưu: đóng hộp thoại thì rời màn (game đã xoá).
    var leaveAfterMessage by remember { mutableStateOf(false) }
    // Bản sao lưu vừa tạo để người dùng chia sẻ/lưu ra ngoài (filesDir là vùng riêng của app).
    var backupToShare by remember { mutableStateOf<File?>(null) }
    var needApp by remember { mutableStateOf<ExternalApp?>(null) }
    LaunchedEffect(gameKey) {
        if (game == null) {
            game = withContext(Dispatchers.IO) { AppGraph.library.list().firstOrNull { it.key == gameKey } }
            loading = false
        }
    }
    // Cùng cửa chạy game của Thư viện: xác nhận hệ thử nghiệm, cần app ngoài, báo lỗi.
    val play = rememberGameLaunch { launched, result ->
        when (result) {
            is LaunchResult.NeedApp -> needApp = result.app
            is LaunchResult.OpenedApp -> message = "Đã mở ${result.app.name}. Trong app đó, chọn thư mục:\n${result.gamePath}"
            is LaunchResult.Failed -> message = result.message
            LaunchResult.Started -> AppGraph.prefs.markPlayed(launched.key)
            is LaunchResult.NeedExperimentalConfirmation -> Unit // thành phần chung đã hỏi trước khi gọi callback
        }
    }
    val shown = game
    when {
        shown != null -> GameDetailScreen(shown, play, onBack, onDelete = { target ->
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { AppGraph.library.deleteWithBackup(target) }
                if (outcome.deleted) {
                    if (outcome.backup != null) {
                        // Có bản sao lưu thư mục game: báo rõ vị trí + cho chia sẻ ra ngoài rồi mới rời màn.
                        message = outcome.message
                        backupToShare = outcome.backup
                        leaveAfterMessage = true
                    } else {
                        Toast.makeText(context, "Đã xóa game", Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                } else message = outcome.message
            }
        })
        loading -> Screen { Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner() } }
        else -> Screen {
            Column(Modifier.fillMaxSize()) {
                MonikaHeader("Trang game", left = { CircleButton(R.drawable.ic_fluent_arrow_left_24_regular, "Quay lại", onBack) })
                EmptyState(R.drawable.fluent3d_package, "Không tìm thấy game", "Game này đã bị xóa hoặc chuyển khỏi máy.")
            }
        }
    }
    needApp?.let { app ->
        AlertDialog(
            onDismissRequest = { needApp = null },
            confirmButton = { DarkButton("Đóng", { needApp = null }) },
            title = { Text("Cần cài ${app.name}", style = Monika.type.sectionTitle) },
            text = { ExternalAppDetails(app, installed = false) },
            containerColor = Monika.colors.surface, shape = Radius.large,
        )
    }
    message?.let { text ->
        val close = {
            message = null
            backupToShare = null
            if (leaveAfterMessage) { leaveAfterMessage = false; onBack() }
        }
        AlertDialog(
            onDismissRequest = close,
            confirmButton = { GradientButton("OK", close, height = 52.dp) },
            // Bản sao lưu nằm trong filesDir (vùng riêng của app): cho gửi/lưu ra Drive, Zalo, Files…
            dismissButton = backupToShare?.let { file ->
                { DarkButton("Chia sẻ bản sao lưu", { GameSaveBackup.share(context, file)?.let { message = it } }) }
            },
            text = { Text(text, style = Monika.type.body, color = Monika.colors.text) },
            containerColor = Monika.colors.surface, shape = Radius.large,
        )
    }
}

/** Khóa của game trong tham số điều hướng: đường dẫn có dấu "/" nên phải mã hóa. */
internal fun gameRoute(gameKey: String): String = "game/" + android.net.Uri.encode(gameKey)
