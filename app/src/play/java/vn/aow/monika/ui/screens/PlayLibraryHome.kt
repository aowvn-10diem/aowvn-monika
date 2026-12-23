package vn.aow.monika.ui.screens

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Illustration
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaIcon
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.primaryGradient

/*
 * Bản Play: Thư viện là trang chủ (PM 22/12).
 * Có game: "Tiếp tục chơi" → kệ theo hệ máy → "Có trong máy, chưa chơi" → cả thư viện.
 * Trống: màn mời có hình, nút Thêm game, thẻ hệ máy chơi được, lối vào Ghép bản Việt hóa.
 * Chỉ mời thêm game người chơi đã có trong máy; không có chữ nào về tải game hay trang web ([A65], [A68], [A95]).
 */

/** Thư viện có từ 1 tới chừng này game thì còn một ô nhỏ mời thêm game ở cuối lưới. */
internal const val FEW_GAMES = 3
internal const val UNPLAYED_TITLE = "Có trong máy, chưa chơi"
internal const val EMPTY_TITLE = "Thư viện đang trống"
internal const val EMPTY_MESSAGE = "Thêm tệp game bạn đã có trong máy. Monika chép game vào app, tệp gốc vẫn giữ nguyên."
internal const val ADD_GAME = "Thêm game"
internal const val SYSTEMS_TITLE = "Hệ máy chơi được"
internal const val GHEP_ENTRY = "Ghép bản Việt hóa"
internal const val INVITE_SUBTITLE = "Game có sẵn trong máy"

/** Câu báo khi tệp chọn ở lối Ghép không phải gói Việt hóa (bản vá trần cần game gốc trong Thư viện trước). */
internal const val GHEP_NOT_PACK =
    "Tệp này không phải gói Việt hóa ${vn.aow.monika.ghep.GhepRequests.EXTENSION}.\n\n" +
        "Nếu là bản vá IPS, BPS hoặc UPS: thêm game gốc vào Thư viện, rồi mở menu ⋯ của game và chọn Vá Việt hóa."

/** Thẻ hệ máy ở màn trống: tên hệ và đuôi tệp nhận, lấy từ catalog (config-first, không viết cứng). */
internal class PlaySystemCard(val id: String, val name: String, val extensions: List<String>)

internal fun playSystemCards(systems: List<SystemDef>): List<PlaySystemCard> =
    systems.map { s -> PlaySystemCard(s.id, s.name, s.extensions.map { it.lowercase() }.distinct()) }

/** ".nds" / ".cue  .pbp"; hệ không có đuôi riêng (game dạng thư mục) thì nhận thư mục game nén. */
internal fun extensionLine(extensions: List<String>, archives: Collection<String>): String =
    if (extensions.isNotEmpty()) extensions.joinToString("  ") { ".$it" }
    else "Thư mục game nén " + archives.joinToString(" ") { ".$it" }

/**
 * Kệ của trang chủ Thư viện khi có nhiều game (hơn [FEW_GAMES]).
 * Kệ hệ máy chỉ khi có từ 2 hệ trở lên (một hệ thì kệ lặp y hệt lưới).
 * "Có trong máy, chưa chơi": game chưa mở lần nào; chỉ hiện khi đã chơi ít nhất một game, không thì kệ lặp cả lưới.
 * [lastPlayed]: mốc chơi gần nhất theo khóa game (Prefs.lastPlayed), 0 = chưa chơi.
 */
internal fun playHomeShelves(games: List<Game>, lastPlayed: (String) -> Long): List<LibraryShelf> {
    if (games.size <= FEW_GAMES) return emptyList()
    val bySystem = games.filter { it.system != null }.groupBy { it.system!!.id }.values.sortedByDescending { it.size }
    val systemShelves = if (bySystem.size < 2) emptyList()
        else bySystem.map { list -> LibraryShelf("he-" + list[0].system!!.id, list[0].system!!.name, list) }
    val ready = games.filter { it.system != null && !it.locked && !it.evicted }
    val unplayed = ready.filter { lastPlayed(it.key) <= 0L }
    val anyPlayed = games.any { lastPlayed(it.key) > 0L }
    val unplayedShelf = if (unplayed.isNotEmpty() && anyPlayed) listOf(LibraryShelf("chua-choi", UNPLAYED_TITLE, unplayed)) else emptyList()
    return systemShelves + unplayedShelf
}

/** Hình minh họa màn trống: tay cầm 3D trên nền tròn, vẽ bằng token (không thêm ảnh mới). */
@Composable
private fun EmptyIllustration(modifier: Modifier = Modifier) {
    val c = Monika.colors
    Box(modifier.size(136.dp)) {
        Box(Modifier.align(Alignment.Center).size(120.dp).clip(Radius.pill).background(c.surfaceSoft))
        Box(Modifier.align(Alignment.Center).size(96.dp).clip(Radius.pill).background(primaryGradient()))
        Illustration(R.drawable.fluent3d_video_game, Modifier.align(Alignment.Center).size(72.dp))
        Illustration(R.drawable.fluent3d_sparkles, Modifier.align(Alignment.TopEnd).size(36.dp))
        Illustration(R.drawable.fluent3d_joystick, Modifier.align(Alignment.BottomStart).size(40.dp))
    }
}

/**
 * Thư viện trống: hình, một nút chính "Thêm game", thẻ hệ máy (bấm cũng mở trình chọn tệp)
 * và lối vào Ghép bản Việt hóa cho người đã có ROM.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayLibraryEmpty(
    systems: List<PlaySystemCard>,
    archives: Collection<String>,
    onAdd: () -> Unit,
    onGhep: () -> Unit,
) {
    val c = Monika.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val text: @Composable (Alignment.Horizontal, TextAlign) -> Unit = { align, textAlign ->
                Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(EMPTY_TITLE, style = Monika.type.sectionTitle, color = c.text, textAlign = textAlign)
                    Text(EMPTY_MESSAGE, style = Monika.type.body, color = c.textSecondary, textAlign = textAlign)
                    // Ghép đứng ngay cạnh Thêm game: tay cầm sang phải một bước là tới, không phải đi qua cả bảng hệ máy.
                    FlowRow(
                        Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, align),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Nối thẳng hai nút cho tay cầm: Phải từ Thêm game là tới Ghép, Trái từ Ghép quay lại, dù dòng có xuống hàng.
                        val add = remember { FocusRequester() }
                        val ghep = remember { FocusRequester() }
                        GradientButton(
                            ADD_GAME, onAdd,
                            Modifier.focusRequester(add).focusProperties { right = ghep },
                            icon = R.drawable.ic_fluent_folder_add_24_regular,
                        )
                        DarkButton(
                            GHEP_ENTRY, onGhep,
                            Modifier.focusRequester(ghep).focusProperties { left = add },
                            icon = R.drawable.ic_fluent_layer_24_regular,
                        )
                    }
                }
            }
            // Màn rộng: hình bên trái, chữ và nút bên phải để nút chính không bị đẩy xuống dưới.
            if (maxWidth >= 560.dp) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                EmptyIllustration()
                Box(Modifier.weight(1f)) { text(Alignment.Start, TextAlign.Start) }
            } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EmptyIllustration()
                text(Alignment.CenterHorizontally, TextAlign.Center)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(SYSTEMS_TITLE, style = Monika.type.sectionTitle, color = c.text)
            Text("Bấm một thẻ để chọn tệp game.", style = Monika.type.caption, color = c.textSecondary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            systems.forEach { s ->
                MonikaCard(Modifier.width(156.dp), padding = PaddingValues(14.dp), onClick = onAdd) {
                    Text(s.name, style = Monika.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(extensionLine(s.extensions, archives), style = Monika.type.caption, color = c.textSecondary, maxLines = 2)
                }
            }
        }
        Text(
            "Tệp nén " + archives.joinToString(" ") { ".$it" } + " cũng nhận được, Monika tự giải nén.",
            style = Monika.type.caption, color = c.textSecondary,
        )
        MonikaCard(Modifier.fillMaxWidth(), onClick = onGhep) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Illustration(R.drawable.fluent3d_puzzle_piece, Modifier.size(48.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Đã có ROM gốc và gói Việt hóa?", style = Monika.type.bodyStrong, color = c.text)
                    Text(
                        "Chọn gói Việt hóa (${vn.aow.monika.ghep.GhepRequests.EXTENSION}). Monika tìm ROM gốc khớp trong máy rồi ghép thành bản tiếng Việt, ROM gốc giữ nguyên.",
                        style = Monika.type.caption, color = c.textSecondary,
                    )
                }
            }
        }
    }
}

/** Ô nhỏ cuối lưới khi Thư viện mới có 1–3 game: mời thêm game có sẵn trong máy. */
@Composable
internal fun PlayInviteTile(onAdd: () -> Unit) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth().aspectRatio(0.8f), padding = PaddingValues(12.dp), onClick = onAdd) {
        Column(
            Modifier.fillMaxWidth().weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Box(Modifier.size(52.dp).clip(Radius.pill).background(primaryGradient()), contentAlignment = Alignment.Center) {
                MonikaIcon(R.drawable.ic_fluent_folder_add_24_regular, null, Modifier.size(24.dp), tint = c.textOnDark)
            }
            Text(ADD_GAME, style = Monika.type.bodyStrong, color = c.text, textAlign = TextAlign.Center)
            Text(INVITE_SUBTITLE, style = Monika.type.caption, color = c.textSecondary, textAlign = TextAlign.Center)
        }
    }
}
