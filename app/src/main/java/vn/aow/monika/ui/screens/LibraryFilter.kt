package vn.aow.monika.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameSearch
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaMenuSheet
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.SheetChip
import vn.aow.monika.ui.theme.SheetColors
import vn.aow.monika.ui.theme.SheetRow
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.focusRing
import java.text.Collator
import java.util.Locale

/**
 * V211 PR 7: "Lọc và sắp xếp" cho mục Chơi (mockup C khung 2 và 3). Phần "Có save" chưa làm vì phải
 * đọc save của từng game.
 */
internal enum class LibraryStatus(val label: String) {
    TRANSLATED("Việt hóa"), NEEDS_EXTRACT("Cần giải nén"), UNPLAYED("Chưa chơi"),
}

internal enum class LibrarySort(val key: String, val label: String) {
    ADDED("added", "Mới thêm"), RECENT("recent", "Gần đây"), NAME("name", "Tên A–Z"), SIZE("size", "Dung lượng");

    companion object {
        fun of(key: String?): LibrarySort = values().firstOrNull { it.key == key } ?: ADDED
    }
}

/** Chữ đầu dùng cho thanh A–Z: bỏ dấu (Đ về D), không phải chữ cái thì gom vào "#". */
internal fun letterOf(name: String): String =
    GameSearch.fold(name.trim()).firstOrNull()?.takeIf { it in 'a'..'z' }?.uppercaseChar()?.toString() ?: "#"

/**
 * Lọc theo mọi trạng thái đang bật rồi sắp xếp. [LibrarySort.ADDED] giữ nguyên thứ tự đầu vào
 * (mới thêm trước, hoặc thứ tự riêng của chip "Chơi gần đây" / "Chơi thường xuyên").
 */
internal fun arrangeGames(
    games: List<Game>,
    status: Set<LibraryStatus>,
    sort: LibrarySort,
    lastPlayed: (Game) -> Long,
    sizes: Map<String, Long> = emptyMap(),
): List<Game> {
    val kept = if (status.isEmpty()) games else games.filter { g ->
        status.all {
            when (it) {
                LibraryStatus.TRANSLATED -> isTranslated(g)
                LibraryStatus.NEEDS_EXTRACT -> g.needsExtract
                LibraryStatus.UNPLAYED -> lastPlayed(g) <= 0
            }
        }
    }
    return when (sort) {
        LibrarySort.ADDED -> kept
        LibrarySort.RECENT -> kept.sortedByDescending(lastPlayed)
        LibrarySort.NAME -> {
            val collator = Collator.getInstance(Locale.forLanguageTag("vi-VN"))
            // Xếp theo chữ đầu trước để mỗi chữ trên thanh A–Z là một đoạn liền nhau.
            kept.sortedWith(compareBy<Game> { letterOf(it.name) }.thenComparator { a, b -> collator.compare(a.name, b.name) })
        }
        LibrarySort.SIZE -> kept.sortedByDescending { sizes[it.key] ?: -1L }
    }
}

/** Trạng thái lọc/sắp xếp của mục Chơi. Lọc và sheet giữ qua xoay máy; cách xếp nhớ cho lần mở sau. */
@Stable
internal class LibraryArrange(
    private val statusBits: MutableIntState,
    private val sortState: MutableState<LibrarySort>,
    private val sheetState: MutableState<Boolean>,
    private val sizeState: State<Map<String, Long>?>,
) {
    val status: Set<LibraryStatus>
        get() = LibraryStatus.values().filter { statusBits.intValue and (1 shl it.ordinal) != 0 }.toSet()
    var sort: LibrarySort
        get() = sortState.value
        set(value) {
            sortState.value = value
            AppGraph.prefs.librarySort = value.key
        }
    var sheetOpen: Boolean
        get() = sheetState.value
        set(value) { sheetState.value = value }

    /** Đang lọc hoặc đang xếp khác mặc định: ẩn kệ ngang và hiện chip đang bật. */
    val active: Boolean get() = statusBits.intValue != 0 || sort != LibrarySort.ADDED

    val measuring: Boolean get() = sort == LibrarySort.SIZE && sizeState.value == null

    fun toggle(status: LibraryStatus) { statusBits.intValue = statusBits.intValue xor (1 shl status.ordinal) }

    fun clear() {
        statusBits.intValue = 0
        sort = LibrarySort.ADDED
    }

    fun apply(games: List<Game>): List<Game> =
        arrangeGames(games, status, sort, { AppGraph.prefs.lastPlayed(it.key) }, sizeState.value.orEmpty())
}

@Composable
internal fun rememberLibraryArrange(games: List<Game>): LibraryArrange {
    val context = LocalContext.current
    val status = rememberSaveable { mutableIntStateOf(0) }
    val sort = remember { mutableStateOf(LibrarySort.of(AppGraph.prefs.librarySort)) }
    val sheet = rememberSaveable { mutableStateOf(false) }
    val current by rememberUpdatedState(games)
    // Đo dung lượng phải duyệt cả thư mục game nên chỉ làm khi người dùng chọn xếp theo dung lượng.
    val bySize = sort.value == LibrarySort.SIZE
    val sizes = produceState<Map<String, Long>?>(null, bySize, games.map { it.key }) {
        if (!bySize) return@produceState
        value = withContext(Dispatchers.IO) {
            val meter = GameSizeMeter(context)
            current.mapNotNull { g -> meter.size(g)?.let { g.key to it } }.toMap()
        }
    }
    return remember(status, sort, sheet, sizes) { LibraryArrange(status, sort, sheet, sizes) }
}

/** Sheet "Lọc và sắp xếp": trạng thái, hệ máy, cách xếp. Chọn là áp dụng ngay. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.LibraryFilterSheet(
    arrange: LibraryArrange,
    systems: List<Pair<String, Int>>,
    /** Hệ đang lọc; null = tất cả. */
    system: String?,
    onSystem: (String?) -> Unit,
    onClear: () -> Unit,
    resultCount: Int,
) {
    MonikaMenuSheet(
        arrange.sheetOpen, { arrange.sheetOpen = false }, emptyList(),
        title = "Lọc và sắp xếp",
        side = LocalWindowKind.current != WindowKind.PORTRAIT,
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetHeading("Trạng thái")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val on = arrange.status
                    LibraryStatus.values().forEach { s -> SheetChip(s.label, s in on) { arrange.toggle(s) } }
                }
                if (systems.isNotEmpty()) {
                    SheetHeading("Hệ máy")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip("Tất cả hệ", system == null) { onSystem(null) }
                        systems.forEach { (name, count) -> SheetChip("$name · $count", system == name) { onSystem(name) } }
                    }
                }
                SheetHeading("Sắp xếp")
                LibrarySort.values().forEach { option ->
                    SheetRow(
                        option.label,
                        trailing = if (arrange.sort == option) ({
                            Icon(painterResource(R.drawable.ic_fluent_checkmark_circle_24_filled), "Đang chọn", Modifier.size(20.dp), tint = SheetColors.text)
                        }) else null,
                        onClick = { arrange.sort = option },
                    )
                }
            }
        },
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SheetChip("Xóa lọc", false) { onClear() }
                GradientButton(
                    if (arrange.measuring) "Đang đo…" else "Xem $resultCount game",
                    { arrange.sheetOpen = false }, Modifier.weight(1f), height = 48.dp,
                )
            }
        },
    )
}

@Composable
private fun SheetHeading(text: String) =
    Text(text, style = Monika.type.caption, color = SheetColors.textSecondary)

/**
 * Thanh A–Z bên phải lưới khi xếp theo tên: chạm một chữ hoặc kéo dọc để nhảy tới. Màn thấp không đủ
 * chỗ thì chỉ hiện cách quãng, kéo vẫn đi qua đủ mọi chữ.
 */
@Composable
internal fun LetterIndex(letters: List<String>, onLetter: (String) -> Unit, modifier: Modifier = Modifier) {
    val jump by rememberUpdatedState(onLetter)
    var height by remember { mutableIntStateOf(0) }
    BoxWithConstraints(modifier.width(LetterIndexWidth)) {
        val slots = (maxHeight / 18.dp).toInt().coerceAtLeast(1)
        val step = (letters.size + slots - 1) / slots
        Column(
            Modifier.fillMaxSize().onSizeChanged { height = it.height }.pointerInput(letters) {
                detectVerticalDragGestures { change, _ ->
                    if (height > 0) jump(letters[(change.position.y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)])
                }
            },
        ) {
            letters.filterIndexed { i, _ -> i % step.coerceAtLeast(1) == 0 }.forEach { letter ->
                Box(
                    Modifier.weight(1f).fillMaxWidth().focusRing(Radius.pill)
                        .clickable(onClickLabel = "Nhảy tới chữ $letter") { jump(letter) },
                    contentAlignment = Alignment.Center,
                ) { Text(letter, style = Monika.type.caption, color = Monika.colors.textSecondary, maxLines = 1) }
            }
        }
    }
}

internal val LetterIndexWidth = 44.dp
