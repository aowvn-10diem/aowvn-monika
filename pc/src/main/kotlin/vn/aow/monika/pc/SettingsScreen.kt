package vn.aow.monika.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    folders: List<String>, appearance: Appearance, feedOn: Boolean, version: String,
    onPickFolder: () -> Unit, onRemoveFolder: (String) -> Unit, onAppearance: (Appearance) -> Unit, onFeed: (Boolean) -> Unit, onOpenSaves: () -> Unit,
    checksDaily: Boolean = true, update: PcAppInfo? = null, onUpdate: () -> Unit = {}, roundFrame: Boolean = true, onRoundFrame: (Boolean) -> Unit = {},
    playInside: Boolean = true, onPlayInside: (Boolean) -> Unit = {}, quickKeys: Boolean = true, onQuickKeys: (Boolean) -> Unit = {},
) = ScrollPage("Cài đặt") {
    val c = Monika.colors
    if (update != null) MonikaCard {
        Text("Có bản mới ${update.latestVersionName}", style = Monika.type.cardTitle, color = c.text)
        if (update.changelog.isNotBlank()) Text(update.changelog, style = Monika.type.body, color = c.textSecondary)
        Text("Tải bộ cài mới rồi cài đè lên. Nếu dùng bản .zip thì giải nén bản mới rồi mở. Save và cài đặt của bạn vẫn giữ nguyên.", style = Monika.type.body, color = c.textSecondary)
        PrimaryButton("Mở trang tải", onClick = onUpdate)
    }
    MonikaCard {
        Text("Giao diện", style = Monika.type.cardTitle, color = c.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Appearance.entries.forEach { ChoiceChip(it.label, it == appearance) { onAppearance(it) } }
        }
        Text("Khung cửa sổ", style = Monika.type.bodyStrong, color = c.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Bo góc", roundFrame) { onRoundFrame(true) }
            ChoiceChip("Của Windows", !roundFrame) { onRoundFrame(false) }
        }
    }
    MonikaCard {
        Text("Chơi game", style = Monika.type.cardTitle, color = c.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Trong Monika", playInside) { onPlayInside(true) }
            ChoiceChip("Cửa sổ riêng", !playInside) { onPlayInside(false) }
        }
        Text("Game chạy ngay trong cửa sổ này; muốn toàn màn hình thì bấm F11. Chọn \"Cửa sổ riêng\" thì mở bằng RetroArch như các bản trước, dùng khi máy bạn chơi trong khung không mượt. Save dùng chung nên đổi qua lại không mất.", style = Monika.type.caption, color = c.textSecondary)
        if (playInside) {
            Text("Bớt độ trễ phím", style = Monika.type.bodyStrong, color = c.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Tự động", quickKeys) { onQuickKeys(true) }
                ChoiceChip("Tắt", !quickKeys) { onQuickKeys(false) }
            }
            Text("Nhân vật đáp phím sớm hơn vài khung hình ở các máy chơi đời cũ. Monika tự tắt khi máy bạn không đủ nhanh. Game nào hình hay tiếng lạ thì tắt thử; có hiệu lực từ lần mở game sau.", style = Monika.type.caption, color = c.textSecondary)
        }
    }
    MonikaCard {
        Text("Thư mục game", style = Monika.type.cardTitle, color = c.text)
        if (folders.isEmpty()) Text("Chưa chọn thư mục nào.", style = Monika.type.body, color = c.textSecondary)
        folders.forEach { folder ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(folder, style = Monika.type.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                SoftButton("Bỏ") { onRemoveFolder(folder) }
            }
        }
        if (folders.isNotEmpty()) Text("Bỏ thư mục chỉ ẩn game khỏi Thư viện, không xóa tệp nào.", style = Monika.type.caption, color = c.textSecondary)
        SoftButton("Thêm thư mục", onClick = onPickFolder)
    }
    MonikaCard {
        Text("Save của game", style = Monika.type.cardTitle, color = c.text)
        Text("Save nằm riêng ngoài thư mục app, nên thay bản Monika mới không mất.", style = Monika.type.body, color = c.textSecondary)
        SoftButton("Mở thư mục save", onClick = onOpenSaves)
    }
    MonikaCard {
        Text("Bài viết từ aow.vn", style = Monika.type.cardTitle, color = c.text)
        Text("Hiện game Việt hóa mới ở Trang chủ. Tắt thì Monika không tải bài từ aow.vn.", style = Monika.type.body, color = c.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Bật", feedOn) { onFeed(true) }
            ChoiceChip("Tắt", !feedOn) { onFeed(false) }
        }
    }
    Text("Monika PC $version." + if (checksDaily) " Mỗi ngày một lần, Monika xem có bản mới ở monika.aow.vn." else "", style = Monika.type.caption, color = c.textSecondary)
}

private val IN_GAME = listOf(
    "Mũi tên" to "Di chuyển",
    "X, Z, S, A" to "Nút A, B, X, Y",
    "Q, W" to "Nút L, R",
    "Enter" to "Start",
    "Shift phải" to "Select",
    "Chuột" to "Bút cảm ứng của Nintendo DS",
    "Esc, F1" to "Menu trong game: lưu, tải, cheat, thoát",
    "F2, F4" to "Lưu nhanh, mở bản lưu nhanh",
    "Dấu cách" to "Chạy nhanh gấp đôi, bấm lần nữa để về thường",
    "F11" to "Toàn màn hình",
)

private val IN_APP = listOf(
    "Mũi tên, Enter" to "Chọn và mở",
    "Ctrl + 1, 2, 3, 4" to "Chuyển màn",
    "Ctrl + F" to "Tìm game trong máy",
    "Ctrl + O" to "Thêm thư mục game",
    "F5" to "Quét lại game",
    "F11" to "Toàn màn hình, bấm Esc để thoát",
)

private val IN_JAVA_GAME = listOf(
    "Mũi tên" to "Di chuyển",
    "Enter" to "Nút giữa (chọn, bắn)",
    "Q, W" to "Phím mềm trái, phải ở hai góc màn hình",
    "0 đến 9" to "Phím số của điện thoại",
    "E, R" to "Phím *, phím #",
    "Backspace" to "Phím C (xóa)",
    "Chuột" to "Chạm màn hình",
    "Dấu cách" to "Chạy nhanh gấp đôi",
    "Esc, F1" to "Menu trong game",
)

private val JAVA_PAD = listOf(
    "Cần trái, nút hướng" to "Di chuyển",
    "A" to "Nút giữa (chọn, bắn)",
    "Back, Start" to "Phím mềm trái, phải",
    "LB, RB, X, Y, B" to "Phím 1, 3, 7, 9, 0",
    "LT, RT" to "Phím *, phím #",
    "Back + Start" to "Menu trong game",
)

private val PAD = listOf(
    "Cần trái, nút hướng" to "Di chuyển khung chọn",
    "A, B" to "Mở, quay lại",
    "LB, RB" to "Chuyển màn",
    "Start + Select" to "Mở menu trong game",
)

@Composable
fun KeysScreen() = ScrollPage("Phím bấm") {
    KeyTable("Trong game", IN_GAME)
    KeyTable("Trong Monika", IN_APP)
    KeyTable("Tay cầm kiểu Xbox", PAD)
    if (PcCatalog.systems.any { it.isJava }) {
        KeyTable("Trong game Java", IN_JAVA_GAME)
        KeyTable("Tay cầm trong game Java", JAVA_PAD)
    }
}

@Composable
private fun KeyTable(title: String, rows: List<Pair<String, String>>) = MonikaCard {
    val c = Monika.colors
    Text(title, style = Monika.type.cardTitle, color = c.text)
    rows.forEach { (key, action) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                key, style = Monika.type.bodyStrong, color = c.chipText, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 150.dp).background(c.chip, Radius.thumb).padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Text(action, style = Monika.type.body, color = c.text, modifier = Modifier.weight(1f))
        }
    }
}
