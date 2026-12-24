@file:OptIn(ExperimentalLayoutApi::class)

package vn.aow.monika.runner

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.R
import vn.aow.monika.skin.*
import vn.aow.monika.ui.theme.*
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Trình chỉnh giao diện tay cầm (docs/dac-ta/GIAO-DIEN-TAY-CAM.md), phủ lên màn chơi hoặc màn xem thử: chạm chọn, kéo dời,
 * chụm hai ngón đổi cỡ; bảng nổi có bốn mục Nút, Nền, AI vẽ, Gói. Sửa trên bản nháp, bấm Xong mới lưu.
 */

/** Trạng thái một phiên chỉnh. Mọi thay đổi đi qua [change] để hoàn tác được. */
internal class PadEditorModel(private val context: Context, val state: InGameState, val layout: PadLayout, private val scope: CoroutineScope) {
    private val store = PadSkinStore.of(context)
    private var edit: SkinEdit? = null
    private var before: LoadedSkin? = null
    private var clean: PadSkin? = null
    private val undo = ArrayDeque<PadSkin>()
    var undoCount by mutableIntStateOf(0)
        private set
    var landscape = false
    var selected by mutableStateOf<String?>(null)
    /** Bảng chỉnh đang mở (false = chỉ còn thanh nút nhỏ). */
    var panelOpen by mutableStateOf(true)
    /** Đang kéo một thứ trên màn: bảng chỉnh mờ đi để thấy phía sau. */
    var dragging by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    var entries by mutableStateOf<List<SkinEntry>>(emptyList())
        private set
    var activeId by mutableStateOf<String?>(null)
        private set
    var ready by mutableStateOf(false)
        private set

    val skin get() = state.skin?.skin ?: PadSkin()
    val view get() = state.padView(layout, landscape) ?: PadView()
    private val changed get() = clean != null && skin != clean

    /** Chạy việc nặng ngoài luồng giao diện; lỗi thành câu báo trên bảng. */
    private fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            // diag: bỏ qua lỗi ghi/đọc gói — báo ngay trên bảng chỉnh, người chơi thử lại được; không làm hỏng ván chơi.
            try { block() } catch (e: SkinException) { message = e.message }
            // diag: bỏ qua lỗi đọc/ghi tệp (thường do hết chỗ hoặc nguồn ảnh bị rút) — đã báo người chơi trên bảng chỉnh.
            catch (e: java.io.IOException) { message = "Không đọc hoặc ghi được tệp. Bạn kiểm tra bộ nhớ máy còn trống rồi thử lại nhé." }
            finally { busy = false }
        }
    }

    private suspend fun open() {
        ready = false
        val (session, loaded) = withContext(Dispatchers.IO) {
            activeId = store.activeId()
            entries = store.list()
            before = activeId?.let { store.load(it, layout.skinKey) }
            val e = store.edit(activeId)
            e to LoadedSkin(e.start, before?.bitmaps.orEmpty())
        }
        edit = session
        undo.clear(); undoCount = 0; selected = null
        state.skin = loaded
        clean = loaded.skin
    }

    fun start() = task { open() }

    /** Bố cục mặc định đang hiện → chụp lại thành vị trí từng nút, để người chơi sửa tiếp từ đúng cái đang thấy. */
    fun capture(w: Int, h: Int): Boolean {
        val placed = state.placed.getValue(landscape)
        if (edit == null || view.places.any { it.key != PadIds.SCREEN }) { ready = edit != null; return ready }
        if (placed[PadIds.of("START")] == null) return false
        val known = padControls(layout).map { it.id }.toSet()
        val places = placed.filterKeys { it in known }.mapValues { (_, r) -> PxRect(r.left, r.top, r.width, r.height).place(w, h) }.toMutableMap()
        if (layout.hasStick) {
            places[PadIds.DPAD]?.let { places.putIfAbsent(PadIds.STICK, it) }
            places[PadIds.STICK]?.let { places.putIfAbsent(PadIds.DPAD, it) }
        }
        val own = skin.views[PadSkin.viewKey(layout.skinKey, landscape)] ?: PadView()
        val board = !view.hasBackdrop && (if (landscape) state.gripWidth > 0 else state.deckShown)
        val same = skin == clean
        put(skin.withView(layout.skinKey, landscape, own.copy(places = own.places + places, board = board)))
        // Chụp bố cục không phải là thay đổi của người chơi: mở rồi đóng thì không tạo gói mới.
        if (same) clean = skin
        ready = true
        return true
    }

    private fun put(next: PadSkin) { state.skin = (state.skin ?: LoadedSkin(next)).copy(skin = next) }

    fun mark() { if (undo.lastOrNull() != skin) { undo.addLast(skin); if (undo.size > 50) undo.removeFirst() }; undoCount = undo.size }

    fun change(record: Boolean = true, block: (PadSkin) -> PadSkin) { if (record) mark(); put(block(skin)) }

    fun undo() {
        undo.removeLastOrNull()?.let(::put)
        undoCount = undo.size
        // Bước cũ có thể ghi trước khi xoay máy, lúc chiều màn này chưa chụp bố cục → chụp lại, không thì không còn nút nào để chọn.
        if (view.places.none { it.key != PadIds.SCREEN }) ready = false
    }

    fun changeView(record: Boolean = true, block: (PadView) -> PadView) =
        change(record) { it.withView(layout.skinKey, landscape, block(view)) }

    fun place(id: String): Place? = view.places[id]
        ?: if (id == PadIds.SCREEN) state.gameFrame?.let { f -> size?.let { (w, h) -> f.place(w, h) } } else null

    /** Cỡ màn (px), do lớp vẽ báo. */
    var size: Pair<Int, Int>? = null

    fun setPlace(id: String, place: Place, record: Boolean = true) =
        changeView(record) { it.copy(places = it.places + (id to place.bounded())) }

    fun hide(id: String) {
        val both = id == PadIds.SWAP
        changeView { v ->
            val p = v.places[id] ?: return@changeView v
            var places = v.places + (id to p.copy(hidden = true))
            // Bỏ nút đổi: mũi tên và cần cùng hiện, đang trùng chỗ thì xếp cần ngay phía trên.
            val d = places[PadIds.DPAD]
            val s = places[PadIds.STICK]
            val h = size?.second ?: 1
            if (both && d != null && s != null && abs(d.x - s.x) < .05f && abs(d.y - s.y) < .05f) {
                val short = minOf(size?.first ?: 1, h)
                val small = s.scaled(.75f, .1f)
                places = places + (PadIds.STICK to small.copy(y = (d.y - (d.h + small.h) / 2 * short / h).coerceIn(.05f, .95f)))
            }
            v.copy(places = places)
        }
        selected = null
    }

    fun show(id: String) {
        val control = padControls(layout).first { it.id == id }
        val old = view.places[id]
        val (w, h) = size ?: return
        val density = context.resources.displayMetrics.density
        val short = minOf(w, h) / density
        setPlace(id, old?.copy(hidden = false) ?: Place(.5f, .5f, control.kind.w / short, control.kind.h / short))
        selected = id
    }

    /** Nút đã ẩn hoặc gói không có, để thêm lại. */
    fun missing() = padControls(layout).filter { view.places[it.id]?.hidden != false }

    fun color(ids: List<String>, hex: String?) = change { s ->
        var colors = s.colors; var images = s.images
        ids.forEach { id ->
            if (hex == null) colors = colors - id else { colors = colors + (id to hex); images = images - id - (id + PadSkin.DOWN) }
        }
        s.copy(colors = colors, images = images)
    }

    /** Mọi nút một màu: bỏ hết ảnh và màu riêng. */
    fun colorAll(hex: String) = change { it.copy(colors = mapOf(PadSkin.ANY to hex), images = emptyMap(), plain = emptySet()) }

    private suspend fun picture(uri: Uri, maxSide: Int) = withContext(Dispatchers.IO) {
        PadSkinStore.decodeBitmap({ context.contentResolver.openInputStream(uri) }, maxSide)
    } ?: throw SkinException("Không mở được ảnh này.")

    private suspend fun attach(files: Collection<String>, maxSide: Int = PadSkinStore.BUTTON_SIDE) {
        val dir = edit?.dir ?: return
        val loaded = withContext(Dispatchers.IO) { files.mapNotNull { n -> PadSkinStore.decode(java.io.File(dir, n), maxSide)?.let { n to it } } }
        state.skin = state.skin?.let { it.copy(bitmaps = it.bitmaps + loaded) }
    }

    fun buttonImage(ids: List<String>, down: Boolean, uri: Uri) = task {
        val e = edit ?: return@task
        val bmp = picture(uri, 1024)
        val file = withContext(Dispatchers.IO) { SkinTemplate.importButton(e, ids.first(), bmp) }
        attach(listOf(file))
        val keys = ids.map { if (down) it + PadSkin.DOWN else it }
        change { it.copy(images = it.images + keys.associateWith { file }, colors = it.colors - ids.toSet()) }
    }

    fun sheet(uri: Uri) = task {
        val e = edit ?: return@task
        val bmp = picture(uri, 1536)
        val files = withContext(Dispatchers.Default) { SkinTemplate.importSheet(e, bmp) }
        attach(files.values)
        change { it.copy(images = files, colors = emptyMap(), plain = emptySet()) }
        val lost = SheetCutter.CELLS.size - files.size
        message = if (lost == 0) "Đã lắp đủ bộ nút từ ảnh AI." else "Đã lắp ${files.size}/${SheetCutter.CELLS.size} hình. Phần thiếu dùng nút mặc định, bạn có thể nhờ AI vẽ lại."
    }

    fun background(uri: Uri) = task {
        val e = edit ?: return@task
        val bmp = picture(uri, PadSkinStore.MAX_SIDE)
        val file = withContext(Dispatchers.IO) { e.addImage("nen", bmp, photo = !bmp.hasAlpha()) }
        attach(listOf(file), PadSkinStore.MAX_SIDE)
        backdrop { it.copy(background = file, backgroundColor = null, backgroundColor2 = null) }
    }

    fun backdrop(block: (PadView) -> PadView) = changeView { v -> block(v).let { if (it.hasBackdrop) it.copy(board = false) else it } }

    /** Đưa nền đang dùng thành nền chung cho mọi hệ máy, cùng chiều màn. */
    fun backdropForAll() {
        val v = view
        change { s ->
            val shared = PadView(background = v.background, stretch = v.stretch, backgroundColor = v.backgroundColor, backgroundColor2 = v.backgroundColor2)
            s.copy(views = s.views.filterKeys { !it.endsWith(PadSkin.viewKey("", landscape)) }).let { rest ->
                val others = s.views.filterKeys { it.endsWith(PadSkin.viewKey("", landscape)) && it != PadSkin.viewKey(PadSkin.ANY, landscape) }
                    .mapValues { (_, o) -> o.copy(background = null, backgroundColor = null, backgroundColor2 = null, board = false) }
                rest.copy(views = rest.views + others + (PadSkin.viewKey(PadSkin.ANY, landscape) to shared))
            }
        }
        message = "Đã dùng nền này cho mọi hệ máy (màn ${if (landscape) "ngang" else "dọc"})."
    }

    /** Bỏ bố cục riêng của hệ máy này ở chiều màn đang xem. */
    fun resetView() {
        state.scale = 1f; state.dpadOffset = Offset.Zero; state.faceOffset = Offset.Zero
        state.placed.getValue(landscape).clear()
        ready = false
        selected = null
        change { it.withView(layout.skinKey, landscape, null) }
    }

    fun rename(name: String) = change(record = false) { it.copy(name = name.take(40)) }

    private suspend fun save(): String? {
        val e = edit ?: return activeId
        if (!changed) return activeId
        withContext(Dispatchers.IO) { store.commit(e, skin) }
        clean = skin
        activeId = e.id
        return e.id
    }

    fun finish(done: () -> Unit) = task {
        save()
        close(reload = true)
        done()
    }

    fun cancel(done: () -> Unit) = task { close(reload = true); done() }

    private suspend fun close(reload: Boolean) {
        val e = edit ?: return
        val now = withContext(Dispatchers.IO) { store.discard(e); if (reload) store.loadActive(layout.skinKey) else null }
        edit = null
        state.skin = now
    }

    /** Lưu cái đang sửa rồi chuyển sang gói khác. */
    fun use(id: String?) = task {
        save()
        withContext(Dispatchers.IO) { store.setActive(id) }
        open()
    }

    fun delete(id: String) = task {
        val current = id == activeId
        if (!current) save()
        withContext(Dispatchers.IO) { store.delete(id) }
        if (current) open() else entries = withContext(Dispatchers.IO) { store.list() }
        message = "Đã xóa gói."
    }

    fun importPack(uri: Uri) = task {
        val id = withContext(Dispatchers.IO) { (context.contentResolver.openInputStream(uri) ?: throw SkinException("Không mở được tệp này.")).use(store::import) }
        save()
        withContext(Dispatchers.IO) { store.setActive(id) }
        open()
        message = "Đã nhập và đang dùng gói \"${skin.name}\"."
    }

    fun fileName() = java.text.Normalizer.normalize(skin.name.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "tay-cam" } + "." + PadSkinStore.EXTENSION

    fun sharePack() = task {
        val id = save() ?: throw SkinException("Bạn đang dùng bộ nút mặc định. Hãy sửa hoặc chọn một gói trước khi chia sẻ.")
        val file = withContext(Dispatchers.IO) { SkinTemplate.writeShared(context, fileName()) { store.export(id, it) } }
        SkinTemplate.share(context, file, "application/octet-stream", null, "Chia sẻ gói tay cầm")
        entries = withContext(Dispatchers.IO) { store.list() }
    }

    fun savePack(uri: Uri) = task {
        val id = save() ?: throw SkinException("Bạn đang dùng bộ nút mặc định. Hãy sửa hoặc chọn một gói trước khi lưu.")
        withContext(Dispatchers.IO) { (context.contentResolver.openOutputStream(uri, "wt") ?: throw SkinException("Không ghi được tệp.")).use { store.export(id, it) } }
        message = "Đã lưu gói ra tệp."
    }

    fun prompt(buttons: Boolean, style: String) =
        if (buttons) SkinTemplate.buttonPrompt(context, style) else SkinTemplate.backgroundPrompt(context, style, padTitle(layout), landscape)

    private fun template(buttons: Boolean) = if (buttons) SkinTemplate.buttonSheet()
        else SkinTemplate.background(view, place(PadIds.SCREEN) ?: Place(.5f, .25f, 1f, .67f), landscape)

    fun copyPrompt(buttons: Boolean, style: String) { SkinTemplate.copy(context, prompt(buttons, style)); message = "Đã chép câu lệnh. Bạn dán vào Gemini hoặc ChatGPT cùng ảnh mẫu nhé." }

    fun shareTemplate(buttons: Boolean, style: String) = task {
        val text = prompt(buttons, style)
        SkinTemplate.copy(context, text) // có app AI chỉ nhận ảnh, bỏ mất chữ
        val bmp = template(buttons)
        val file = withContext(Dispatchers.IO) {
            SkinTemplate.writeShared(context, if (buttons) "mau-bo-nut.png" else "mau-nen.png") { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        SkinTemplate.share(context, file, "image/png", text, "Gửi mẫu cho AI")
        message = "Câu lệnh cũng đã được chép. App AI chưa hiện chữ thì bạn dán vào."
    }

    fun saveTemplate(buttons: Boolean, uri: Uri) = task {
        val bmp = template(buttons)
        withContext(Dispatchers.IO) {
            (context.contentResolver.openOutputStream(uri) ?: throw SkinException("Không ghi được tệp.")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        message = "Đã lưu ảnh mẫu."
    }
}

/** Tên hệ máy của bố cục phím, cho người chơi đọc. */
internal fun padTitle(layout: PadLayout) = when (layout) {
    PadLayout.GB -> "Game Boy / NES"; PadLayout.GBA -> "Game Boy Advance"; PadLayout.NDS -> "Nintendo DS"
    PadLayout.PS -> "PlayStation"; PadLayout.RPG -> "RPG Maker"; PadLayout.SNES -> "Super Nintendo"
    PadLayout.GEN -> "Mega Drive"; PadLayout.N64 -> "Nintendo 64"; PadLayout.DC -> "Dreamcast"
    PadLayout.PSP -> "PSP"; PadLayout.N3DS -> "Nintendo 3DS"
}

const val PAD_EDITOR_TAG = "pad-editor"
const val PAD_EDITOR_CANVAS_TAG = "pad-editor-canvas"

@Composable
internal fun PadEditor(state: InGameState, layout: PadLayout, screenEditable: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember(state, layout) { PadEditorModel(context.applicationContext, state, layout, scope) }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(model) { model.start() }
    BackHandler { model.finish { close() } }
    BoxWithConstraints(Modifier.fillMaxSize().testTag(PAD_EDITOR_TAG)) {
        val (w, h) = constraints.maxWidth to constraints.maxHeight
        model.landscape = w > h
        model.size = w to h
        // Xoay máy, đổi gói hoặc về mặc định: chờ bố cục mặc định bày xong rồi chụp vị trí.
        LaunchedEffect(model.ready, w, h, model.busy) {
            repeat(120) { if (model.capture(w, h)) return@LaunchedEffect; withFrameNanos { } }
        }
        EditCanvas(model, w, h, screenEditable)
        EditPanel(model, screenEditable) { save -> if (save) model.finish { close() } else model.cancel { close() } }
    }
}

/** Lớp bắt chạm: khung từng nút, kéo dời (hít vào giữa màn và thẳng hàng nút khác), chụm hoặc kéo góc để đổi cỡ. */
@Composable
private fun EditCanvas(model: PadEditorModel, w: Int, h: Int, screenEditable: Boolean) {
    val accent = Monika.colors.accentOrange
    var guides by remember { mutableStateOf<Pair<Float?, Float?>>(null to null) }
    val useStick = model.layout.hasStick && (model.state.stickMode ?: model.layout.stickDefault)
    fun shown(): Map<String, Place> {
        val v = model.view
        val both = v.places[PadIds.SWAP]?.hidden != false
        val known = padControls(model.layout).map { it.id }.toSet()
        val pads = v.places.filter { (id, p) ->
            id in known && !p.hidden && (both || (id != PadIds.DPAD || !useStick) && (id != PadIds.STICK || useStick))
        }
        val screen = if (screenEditable) model.place(PadIds.SCREEN) else null
        return if (screen == null) pads else pads + (PadIds.SCREEN to screen)
    }
    val current by rememberUpdatedState(::shown)
    Box(
        Modifier.fillMaxSize().testTag(PAD_EDITOR_CANVAS_TAG).pointerInput(model, w, h) {
            val slop = viewConfiguration.touchSlop
            val grab = 28.dp.toPx()
            val snap = 6.dp.toPx()
            val min = 36.dp.toPx() / minOf(w, h)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                if (!model.ready) return@awaitEachGesture
                val at = down.position
                val places = current()
                val chosen = model.selected?.takeIf { it in places }
                val corner = chosen?.let { places.getValue(it).px(w, h) }?.let { abs(at.x - it.right) < grab && abs(at.y - it.bottom) < grab } == true
                // Nút nhỏ nằm trên thì được chọn trước; màn hình game rộng nhất nên chọn sau cùng.
                val hit = if (corner) chosen else places.entries.filter { it.value.px(w, h).contains(at.x, at.y) }
                    .minByOrNull { if (it.key == PadIds.SCREEN) Float.MAX_VALUE else it.value.w * it.value.h }?.key
                model.selected = hit
                if (hit == null) return@awaitEachGesture
                val start = places.getValue(hit)
                val box = start.px(w, h)
                val center = Offset(start.x * w, start.y * h)
                val others = places.filterKeys { it != hit }.values
                val xs = others.map { it.x * w } + w / 2f
                val ys = others.map { it.y * h } + h / 2f
                var pan = Offset.Zero
                var zoom = 1f
                var moving = false
                try { do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) break
                    zoom *= event.calculateZoom()
                    pan += event.calculatePan()
                    if (!moving && (pan.getDistance() > slop || abs(zoom - 1f) > .03f)) { moving = true; model.dragging = true; model.mark() }
                    if (moving) {
                        if (corner) {
                            val reach = ((at + pan - center).getDistance() / (at - center).getDistance().coerceAtLeast(1f))
                            model.setPlace(hit, start.scaled(reach, min), record = false)
                        } else {
                            val raw = center + pan
                            val sx = xs.minByOrNull { abs(it - raw.x) }?.takeIf { abs(it - raw.x) < snap }
                            val sy = ys.minByOrNull { abs(it - raw.y) }?.takeIf { abs(it - raw.y) < snap }
                            guides = sx to sy
                            model.setPlace(hit, start.scaled(zoom, min).copy(x = (sx ?: raw.x) / w, y = (sy ?: raw.y) / h), record = false)
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed }) } finally { guides = null to null; model.dragging = false }
            }
        }.drawBehind {
            if (!model.ready) return@drawBehind
            val line = Stroke(1.dp.toPx())
            shown().forEach { (id, place) ->
                val r = place.px(w, h)
                val on = id == model.selected
                val round = CornerRadius(12.dp.toPx())
                if (on) drawRoundRect(accent.copy(alpha = .18f), Offset(r.left, r.top), Size(r.width, r.height), round)
                drawRoundRect(if (on) accent else Color(0x99FFFFFF), Offset(r.left, r.top), Size(r.width, r.height), round,
                    style = if (on) Stroke(2.dp.toPx()) else line)
                if (on) {
                    drawCircle(Color.White, 9.dp.toPx(), Offset(r.right, r.bottom))
                    drawCircle(accent, 7.dp.toPx(), Offset(r.right, r.bottom))
                }
            }
            guides.first?.let { drawLine(accent, Offset(it, 0f), Offset(it, size.height), 1.dp.toPx()) }
            guides.second?.let { drawLine(accent, Offset(0f, it), Offset(size.width, it), 1.dp.toPx()) }
        },
    )
}

private val SWATCHES = listOf("#26252B", "#FFFFFF", "#9A9AA3", "#E5484D", "#FF7A32", "#FFC94D", "#3FA66B", "#22D3EE", "#3D7BD9", "#7C5CD6", "#FF5C93", "#8B5E3C")

private enum class Tab(val title: String) { BUTTON("Nút"), BACKDROP("Nền"), AI("AI vẽ"), PACK("Gói") }

@Composable
private fun BoxWithConstraintsScope.EditPanel(model: PadEditorModel, screenEditable: Boolean, onClose: (save: Boolean) -> Unit) {
    var tab by remember { mutableStateOf(Tab.BUTTON) }
    val open = model.panelOpen
    val fade by animateFloatAsState(if (model.dragging) .2f else 1f, tween(Monika.motion.fast.coerceAtLeast(1)), label = "bang-mo")
    var shift by remember { mutableStateOf(Offset.Zero) }
    val landscape = maxWidth > maxHeight
    LaunchedEffect(landscape) { shift = Offset.Zero }
    val limitX = with(LocalDensity.current) { (maxWidth / 2 - 80.dp).toPx() }
    val limitY = with(LocalDensity.current) { (maxHeight - 160.dp).toPx() }
    Column(
        Modifier.align(if (landscape) Alignment.Center else Alignment.TopCenter).offset { IntOffset(shift.x.roundToInt(), shift.y.roundToInt()) }
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.statusBars)).padding(8.dp)
            .widthIn(max = if (landscape) 340.dp else 420.dp).then(if (open) Modifier.fillMaxWidth() else Modifier)
            .graphicsLayer { alpha = fade }.clip(Radius.large).background(SheetColors.background).border(1.dp, SheetColors.border, Radius.large)
            .pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.pointerInput(landscape) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val next = shift + drag
                    shift = Offset(next.x.coerceIn(-limitX, limitX), if (landscape) next.y.coerceIn(-limitY / 2, limitY / 2) else next.y.coerceIn(0f, limitY))
                }
            },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(R.drawable.ic_fluent_navigation_24_regular), "Kéo để dời bảng", Modifier.size(20.dp), tint = SheetColors.textSecondary)
            if (open) Spacer(Modifier.weight(1f))
            MiniButton(R.drawable.ic_fluent_arrow_counterclockwise_24_regular, "Hoàn tác", model.undoCount > 0) { model.undo() }
            MiniButton(R.drawable.ic_fluent_chevron_right_24_regular, if (open) "Thu gọn bảng" else "Mở bảng", turn = if (open) -90f else 90f) { model.panelOpen = !open }
            MiniButton(R.drawable.ic_fluent_dismiss_24_regular, "Hủy, không lưu", !model.busy) { onClose(false) }
            SheetChip("Xong", true) { onClose(true) }
        }
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tab.entries.forEach { t ->
                    Box(Modifier.weight(1f).clip(Radius.pill).background(if (t == tab) SheetColors.text.copy(alpha = .22f) else Color.Transparent)
                        .clickable(role = Role.Tab) { tab = t }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(t.title, style = Monika.type.bodyStrong, color = if (t == tab) SheetColors.text else SheetColors.textSecondary, maxLines = 1)
                    }
                }
            }
            model.message?.let { Text(it, style = Monika.type.caption, color = Monika.colors.accentYellow) }
            Column(Modifier.heightIn(max = this@EditPanel.maxHeight * (if (landscape) .55f else .36f)).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tab) {
                    Tab.BUTTON -> ButtonTab(model, screenEditable)
                    Tab.BACKDROP -> BackdropTab(model)
                    Tab.AI -> AiTab(model)
                    Tab.PACK -> PackTab(model)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = Monika.type.caption, color = SheetColors.textSecondary)

@Composable
private fun MiniButton(icon: Int, label: String, enabled: Boolean = true, turn: Float = 0f, onClick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(Radius.pill).background(SheetColors.tile).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(icon), label, Modifier.size(20.dp).rotate(turn), tint = if (enabled) SheetColors.text else SheetColors.textSecondary.copy(alpha = .4f)) }


@Composable
private fun Chips(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun Knob(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onStart: () -> Unit, onChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(64.dp), style = Monika.type.caption, color = SheetColors.text)
        Slider(value.coerceIn(range), { if (!dragging) { dragging = true; onStart() }; onChange(it) }, Modifier.weight(1f).height(36.dp).semantics { contentDescription = label },
            valueRange = range, onValueChangeFinished = { dragging = false },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Monika.colors.accentOrange, inactiveTrackColor = SheetColors.tile))
        Text(text, Modifier.width(48.dp).padding(start = 8.dp), style = Monika.type.caption, color = SheetColors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun Swatches(current: String?, onPick: (String) -> Unit) = Chips {
    SWATCHES.forEach { hex ->
        val on = hex.equals(current, true)
        Box(Modifier.size(34.dp).clip(Radius.pill).background(skinColor(hex))
            .border(if (on) 3.dp else 1.dp, if (on) Monika.colors.accentOrange else Color(0x55FFFFFF), Radius.pill)
            .clickable(role = Role.Button, onClickLabel = "Màu $hex") { onPick(hex) }.semantics { contentDescription = "Màu $hex" })
    }
}

/** Thanh sắc màu cho ai muốn màu ngoài bảng. */
@Composable
private fun HueKnob(current: String?, onStart: () -> Unit, onPick: (String) -> Unit) {
    val hsv = FloatArray(3).also { a -> current?.let { android.graphics.Color.colorToHSV(skinColor(it).toArgb(), a) } }
    Knob("Sắc màu", hsv[0], 0f..359f, "", onStart) { hue ->
        onPick("#%06X".format(android.graphics.Color.HSVToColor(floatArrayOf(hue, .72f, .92f)) and 0xFFFFFF))
    }
}

@Composable
private fun ButtonTab(model: PadEditorModel, screenEditable: Boolean) {
    val id = model.selected
    val place = id?.let(model::place)
    var target by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val t = target
        if (uri != null && t != null) model.buttonImage(t.first, t.second, uri)
    }
    if (id == null || place == null) {
        Hint(if (screenEditable) "Chạm vào một nút hoặc màn hình game để chọn. Kéo để dời, chụm hai ngón hoặc kéo chấm cam ở góc để đổi cỡ."
            else "Chạm vào một nút để chọn. Kéo để dời, chụm hai ngón hoặc kéo chấm cam ở góc để đổi cỡ.")
        // Màn hình game hay nằm dưới bảng: chọn từ đây thì bảng thu gọn để kéo được ngay.
        if (screenEditable) Chips { SheetChip("Dời, đổi cỡ màn hình game", false) { model.selected = PadIds.SCREEN; model.panelOpen = false } }
        val missing = model.missing()
        if (missing.isNotEmpty()) {
            Text("Thêm lại nút đã ẩn", style = Monika.type.bodyStrong, color = SheetColors.text)
            Chips { missing.forEach { c -> SheetChip(PadIds.title(c.id).removePrefix("Nút "), false) { model.show(c.id) } } }
        }
        Text("Một màu cho mọi nút", style = Monika.type.bodyStrong, color = SheetColors.text)
        Swatches(model.skin.colors[PadSkin.ANY]) { model.colorAll(it) }
        Chips { SheetChip("Trả lại bố cục gốc", false) { model.resetView() } }
        return
    }
    Text(PadIds.title(id), style = Monika.type.bodyStrong, color = SheetColors.text)
    val control = padControls(model.layout).firstOrNull { it.id == id }
    Knob("Cỡ", place.w, .06f..(if (id == PadIds.SCREEN) 2.2f else .9f), "${(place.w * 100).roundToInt()}%", model::mark) { v ->
        model.setPlace(id, place.scaled(v / place.w, .05f), record = false)
    }
    if (id == PadIds.SCREEN) {
        Hint("Hình game luôn giữ đúng tỉ lệ, phần dư trong khung là viền đen.")
        Chips { SheetChip("Trả màn hình về chỗ cũ", false) { model.changeView { it.copy(places = it.places - PadIds.SCREEN) } } }
        return
    }
    Knob("Độ đậm", place.alpha ?: 1f, .1f..1f, "${((place.alpha ?: 1f) * 100).roundToInt()}%", model::mark) { v ->
        model.setPlace(id, place.copy(alpha = v), record = false)
    }
    if (control?.kind != PadControl.Kind.SWAP) {
        // Cần xoay gồm hai phần: đế và núm.
        var knob by remember(id) { mutableStateOf(true) }
        if (id == PadIds.STICK) Chips { SheetChip("Núm", knob) { knob = true }; SheetChip("Đế", !knob) { knob = false } }
        val key = if (id == PadIds.STICK) (if (knob) PadIds.STICK_KNOB else PadIds.STICK_BASE) else id
        val color = model.skin.colors[key]
        Swatches(color) { model.color(listOf(key), it) }
        HueKnob(color, model::mark) { hex -> model.change(record = false) { it.copy(colors = it.colors + (key to hex), images = it.images - key - (key + PadSkin.DOWN)) } }
        Chips {
            SheetChip("Chọn ảnh", false) { target = listOf(key) to false; pick.launch("image/*") }
            if (model.skin.images[key] != null && id != PadIds.DPAD && key != PadIds.STICK_BASE)
                SheetChip("Ảnh lúc nhấn", false) { target = listOf(key) to true; pick.launch("image/*") }
            if (control?.label?.isNotEmpty() == true && id != PadIds.FAST) {
                val plain = id in model.skin.plain
                SheetChip(if (plain) "Hiện chữ" else "Bỏ chữ", false) { model.change { it.copy(plain = if (plain) it.plain - id else it.plain + id) } }
            }
            if (color != null || model.skin.images[key] != null) SheetChip("Bỏ màu, ảnh", false) {
                model.change { it.copy(colors = it.colors - key, images = it.images - key - (key + PadSkin.DOWN)) }
            }
        }
    }
    Chips { SheetChip(if (id == PadIds.SWAP) "Bỏ nút này, hiện cả hai" else "Ẩn nút này", false) { model.hide(id) } }
}

@Composable
private fun BackdropTab(model: PadEditorModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(model::background) }
    val v = model.view
    Hint("Ảnh phủ sau nút và màn hình game. Muốn AI vẽ thì sang mục AI vẽ.")
    Chips {
        SheetChip("Chọn ảnh nền", v.background == null) { pick.launch("image/*") }
        if (v.background != null) {
            SheetChip("Phủ kín", !v.stretch) { model.backdrop { it.copy(stretch = false) } }
            SheetChip("Kéo giãn", v.stretch) { model.backdrop { it.copy(stretch = true) } }
        }
    }
    Text("Màu nền", style = Monika.type.bodyStrong, color = SheetColors.text)
    Swatches(v.backgroundColor) { hex -> model.backdrop { it.copy(backgroundColor = hex, backgroundColor2 = null, background = null) } }
    HueKnob(v.backgroundColor, model::mark) { hex -> model.changeView(record = false) { it.copy(backgroundColor = hex, backgroundColor2 = null, background = null, board = false) } }
    if (v.hasBackdrop) Chips {
        SheetChip("Dùng cho mọi hệ máy", false) { model.backdropForAll() }
        SheetChip("Bỏ nền", false) {
            model.change { s ->
                val any = PadSkin.viewKey(PadSkin.ANY, model.landscape)
                s.copy(views = s.views - any).withView(model.layout.skinKey, model.landscape,
                    v.copy(background = null, backgroundColor = null, backgroundColor2 = null, board = if (model.landscape) model.state.gripWidth > 0 else model.state.gameBottom > 0 && model.layout != PadLayout.NDS))
            }
        }
    }
}

@Composable
private fun AiTab(model: PadEditorModel) {
    var buttons by remember { mutableStateOf(true) }
    var style by remember { mutableStateOf("") }
    val pickSheet = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(model::sheet) }
    val pickBackdrop = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(model::background) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { it?.let { uri -> model.saveTemplate(buttons, uri) } }
    Chips {
        SheetChip("Bộ nút", buttons) { buttons = true }
        SheetChip("Ảnh nền", !buttons) { buttons = false }
    }
    Hint("Bước 1. Ghi phong cách bạn thích (để trống cũng được):")
    Field(style, "Ví dụ: rồng lửa đỏ đen, viền vàng") { style = it.take(300) }
    Hint("Bước 2. Gửi ảnh mẫu kèm câu lệnh sang Gemini hoặc ChatGPT. AI vẽ xong thì bạn lưu ảnh về máy.")
    Chips {
        SheetChip("Gửi sang app AI", true) { model.shareTemplate(buttons, style) }
        SheetChip("Chép câu lệnh", false) { model.copyPrompt(buttons, style) }
        SheetChip("Lưu ảnh mẫu", false) { save.launch(if (buttons) "mau-bo-nut.png" else "mau-nen.png") }
    }
    Hint(if (buttons) "Bước 3. Chọn ảnh AI vừa vẽ. App tự tách nền, cắt từng nút và lắp cho mọi hệ máy." else "Bước 3. Chọn ảnh nền AI vừa vẽ.")
    Chips { SheetChip("Chọn ảnh AI đã vẽ", true) { if (buttons) pickSheet.launch("image/*") else pickBackdrop.launch("image/*") } }
}

@Composable
private fun PackTab(model: PadEditorModel) {
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importPack) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(model::savePack) }
    var confirm by remember { mutableStateOf<String?>(null) }
    Text("Tên gói đang sửa", style = Monika.type.bodyStrong, color = SheetColors.text)
    Field(model.skin.name, PadSkin.DEFAULT_NAME) { model.rename(it) }
    Chips {
        SheetChip("Chia sẻ gói", true) { model.sharePack() }
        SheetChip("Lưu ra tệp", false) { export.launch(model.fileName()) }
        SheetChip("Nhập gói", false) { import.launch(arrayOf("*/*")) }
    }
    Text("Gói trên máy", style = Monika.type.bodyStrong, color = SheetColors.text)
    SheetRow("Mặc định của Monika", trailing = { if (model.activeId == null) Using() }) { model.use(null) }
    model.entries.forEach { e ->
        SheetRow(e.skin.name, subtitle = if (e.builtin) "Có sẵn trong app" else e.skin.author.ifBlank { null },
            trailing = {
                if (model.activeId == e.id) Using()
                if (!e.builtin) Box(Modifier.padding(start = 6.dp)) {
                    if (confirm == e.id) SheetChip("Xóa thật", true) { confirm = null; model.delete(e.id) }
                    else MiniButton(R.drawable.ic_fluent_delete_24_regular, "Xóa gói ${e.skin.name}") { confirm = e.id }
                }
            }) { model.use(e.id) }
    }
}

@Composable
private fun Using() = Icon(painterResource(R.drawable.ic_fluent_checkmark_circle_24_filled), "Đang dùng", Modifier.size(22.dp), tint = Monika.colors.accentOrange)

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit) = BasicTextField(
    value, onChange, Modifier.fillMaxWidth(), textStyle = Monika.type.body.copy(color = SheetColors.text), singleLine = true, cursorBrush = SolidColor(Color.White),
    decorationBox = { inner ->
        Box(Modifier.clip(Radius.small).background(SheetColors.tile).padding(horizontal = 12.dp, vertical = 12.dp)) {
            if (value.isEmpty()) Text(hint, style = Monika.type.body, color = SheetColors.textSecondary, maxLines = 1)
            inner()
        }
    },
)
