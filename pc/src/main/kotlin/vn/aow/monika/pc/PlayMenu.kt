package vn.aow.monika.pc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Màu của thẻ menu, cùng giá trị với SheetColors của Android (MonikaSheet.kt). */
private object SheetColors {
    val text = Color.White
    val textSecondary = Color(0xFFC8C5CB)
    val tile = Color(0x1AFFFFFF)
    val row = Color(0x12FFFFFF)
    val background = Brush.verticalGradient(listOf(Color(0xFF34323A), Color(0xFF232227)))
    val border = Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x0FFFFFFF)))
}

/** Một ô lưu; [time] 0 là chưa có gì. */
private class Slot(val index: Int, val time: Long, val picture: ImageBitmap?)

/** Ô 0 là ô của phím F2, F4; người chơi cũ có thể đã lưu tới ô 9 bằng RetroArch thì các ô đó vẫn hiện. */
private fun readSlots(files: SessionFiles): List<Slot> = (0..9).map { i ->
    val file = files.state(i)
    val time = if (file.isFile) file.lastModified() else 0
    Slot(i, time, if (time == 0L) null else runCatching { org.jetbrains.skia.Image.makeFromEncoded(files.picture(i).readBytes()).toComposeImageBitmap() }.getOrNull())
}.filter { it.index <= 4 || it.time > 0 }

/** Menu trong game: thẻ than bo tròn trượt lên từ dưới, nút tròn có chữ, như menu của bản Android. */
@Composable
internal fun BoxScope.PlayMenu(control: PlayControl, fullscreen: Boolean) {
    val open = control.sheet
    AnimatedVisibility(open != null, Modifier.matchParentSize(), enter = fadeIn(tween(Monika.motion.normal)), exit = fadeOut(tween(Monika.motion.fast))) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Đóng menu", onClick = control::resume))
    }
    AnimatedVisibility(
        open != null, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(tween(Monika.motion.normal)) { it / 3 } + fadeIn(tween(Monika.motion.normal)), exit = slideOutVertically(tween(Monika.motion.fast)) { it / 4 } + fadeOut(tween(Monika.motion.fast)),
    ) {
        // Lúc thẻ đang trượt xuống thì vẫn vẽ nội dung vừa rồi.
        var last by remember { mutableStateOf(PlayControl.Sheet.MAIN) }
        if (open != null) last = open
        Box(Modifier.padding(start = 12.dp, end = 12.dp, top = TITLE_BAR + 8.dp, bottom = 12.dp)) {
            when (last) {
                PlayControl.Sheet.MAIN -> MainSheet(control, fullscreen)
                PlayControl.Sheet.OPTIONS -> OptionsSheet(control)
                PlayControl.Sheet.CHEATS -> CheatSheet(control)
            }
        }
    }
}

@Composable
private fun SheetCard(title: String, subtitle: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = 660.dp).fillMaxWidth().clip(Radius.hero).background(SheetColors.background).border(1.dp, SheetColors.border, Radius.hero)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(horizontal = 20.dp, vertical = 16.dp).focusGroup(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Monika.type.cardTitle, color = SheetColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = Monika.type.caption, color = SheetColors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(36.dp).background(SheetColors.tile, Radius.pill).tap(Radius.pill, label = "Đóng", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(painterResource("icon/ic_fluent_dismiss_24_regular.xml"), "Đóng", Modifier.size(18.dp), tint = SheetColors.text)
            }
        }
        content()
    }
}

@Composable
private fun MainSheet(control: PlayControl, fullscreen: Boolean) {
    val session = control.session
    val game = session.game
    SheetCard(game.title, "${game.system.name} · đang tạm dừng", control::resume) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (session.canSave) Slots(control)
            val first = remember { FocusRequester() }
            var ready by remember { mutableStateOf(false) }
            // Đứng sẵn ở Chơi tiếp cho phím và tay cầm. Máy chậm thì lần xin đầu có khi chưa được: xin lại tới khi được.
            LaunchedEffect(Unit) { while (!ready) { delay(40); runCatching { first.requestFocus() } } }
            var sure by remember { mutableStateOf(false) }
            LaunchedEffect(sure) { if (sure) { delay(3_000); sure = false } }
            val tiles = buildList<@Composable (Modifier) -> Unit> {
                add { Tile("Chơi tiếp", "play", it.focusRequester(first).onFocusEvent { f -> if (f.hasFocus) ready = true }, highlight = true, onClick = control::resume) }
                add { Tile("Tốc độ ${control.speed}x", "top_speed", it, highlight = control.speed > 1) { control.changeSpeed(control.speed % 4 + 1) } }
                add { Tile("Hình: ${control.fit.label.lowercase()}", "eye", it, onClick = control::nextFit) }
                add { Tile(if (control.sharp) "Nét điểm ảnh" else "Làm mịn", "search", it, onClick = control::toggleSharp) }
                add { Tile(if (fullscreen) "Thu về cửa sổ" else "Toàn màn hình", null, it) { control.toggleFullscreen(); control.resume() } }
                if (!control.phone) add { Tile("Mã cheat", "document", it) { control.open(PlayControl.Sheet.CHEATS) } }
                if (session.options.isNotEmpty()) add { Tile("Tùy chọn giả lập", "settings", it) { control.open(PlayControl.Sheet.OPTIONS) } }
                if (session.discs > 1) add { Tile("Đĩa ${session.disc + 1}/${session.discs}, đổi đĩa", "arrow_sync", it, onClick = control::nextDisc) }
                if (!control.phone) add { Tile(if (sure) "Bấm lần nữa để chơi lại từ đầu" else "Chơi lại từ đầu", "arrow_clockwise", it, highlight = sure) { if (sure) control.restart() else sure = true } }
                add { Tile("Thoát game", "door_arrow_left", it, onClick = control::leave) }
            }
            BoxWithConstraints {
                val columns = if (maxWidth >= 480.dp) 5 else 3
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { it(Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (!control.phone) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Âm lượng", style = Monika.type.bodyStrong, color = SheetColors.textSecondary)
                listOf(0, 25, 50, 75, 100).forEach { v -> SheetChip("$v", control.volume == v, Modifier.weight(1f)) { control.changeVolume(v) } }
            }
        }
    }
}

@Composable
private fun Slots(control: PlayControl) {
    val files = control.session.files
    val slots by produceState(emptyList<Slot>(), control.session.saved) { value = withContext(Dispatchers.IO) { readSlots(files) } }
    val chosen = slots.find { it.index == control.slot }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        slots.chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { SlotCard(it, it.index == control.slot, Modifier.weight(1f)) { control.slot = it.index } }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val name = CoreSession.slotName(control.slot)
            SheetChip("Lưu $name", true, Modifier.weight(1f)) { control.save() }
            SheetChip("Tải $name", false, Modifier.weight(1f), enabled = (chosen?.time ?: 0) > 0) { control.load() }
        }
    }
}

@Composable
private fun SlotCard(slot: Slot, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(Radius.thumb).background(SheetColors.row).then(if (selected) Modifier.border(2.dp, Monika.colors.accentCoral, Radius.thumb) else Modifier)
            .tap(Radius.thumb, role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.4f).clip(Radius.thumb).background(Color(0x33000000)), contentAlignment = Alignment.Center) {
            if (slot.picture != null) Image(slot.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(if (slot.time > 0) "Đã lưu" else "Trống", style = Monika.type.caption, color = SheetColors.textSecondary)
        }
        Text(if (slot.index == 0) "Ô nhanh" else "Ô ${slot.index}", style = Monika.type.caption, color = SheetColors.text, maxLines = 1)
        Text(if (slot.time > 0) dayAndTime(slot.time).replace(" ", "\n") else "\n", style = Monika.type.caption, color = SheetColors.textSecondary, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Nút tròn có chữ bên dưới. */
@Composable
private fun Tile(label: String, icon: String?, modifier: Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    Column(modifier.tap(Radius.medium, onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(52.dp).then(if (highlight) Modifier.background(primaryGradient(), Radius.pill) else Modifier.background(SheetColors.tile, Radius.pill)).border(1.dp, Color(0x1FFFFFFF), Radius.pill),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(if (icon == null) FULLSCREEN_ICON else "icon/ic_fluent_${icon}_24_regular.xml"), null, Modifier.size(22.dp), tint = if (highlight) Monika.colors.controlInk else Color.White) }
        Text(label, style = Monika.type.caption, color = SheetColors.text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
private fun SheetChip(label: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f).then(if (on) Modifier.background(primaryGradient(), Radius.pill) else Modifier.background(SheetColors.tile, Radius.pill))
            .tap(Radius.pill, enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Monika.type.bodyStrong, color = if (on) Monika.colors.controlInk else Color.White, maxLines = 1) }
}

/** Bấm một dòng là chuyển sang giá trị kế tiếp, áp ngay vào game và ghi vào đúng tệp tùy chọn của RetroArch. */
@Composable
private fun OptionsSheet(control: PlayControl) = SheetCard("Tùy chọn giả lập", "Bấm để đổi. Vài tùy chọn chỉ có tác dụng sau khi mở lại game.", control::back) {
    Column(Modifier.weight(1f, fill = false).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        control.session.options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().background(SheetColors.row, Radius.thumb).tap(Radius.thumb) { control.setOption(option) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(option.label, Modifier.weight(1f), style = Monika.type.body, color = SheetColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(option.shown, style = Monika.type.bodyStrong, color = Monika.colors.accentCoral, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CheatSheet(control: PlayControl) = SheetCard("Mã cheat", "Mỗi dòng một mã, kiểu mã tùy máy. Thêm dấu # ở đầu dòng để tạm tắt. Mã được nhớ riêng cho game này.", control::back) {
    var text by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) { runCatching { control.session.files.cheats.readText() }.getOrDefault("") }
        delay(60)
        runCatching { field.requestFocus() }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 300.dp).background(SheetColors.row, Radius.small).padding(14.dp)) {
        BasicTextField(
            text.orEmpty(), { text = it }, Modifier.fillMaxWidth().focusRequester(field).verticalScroll(rememberScrollState()), enabled = text != null,
            textStyle = Monika.type.body.copy(color = SheetColors.text), cursorBrush = SolidColor(Monika.colors.accentCoral),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetChip("Dùng mã", true, Modifier.weight(1f)) { control.setCheats(text.orEmpty()); control.resume() }
        SheetChip("Quay lại", false, Modifier.weight(1f), onClick = control::back)
    }
}
