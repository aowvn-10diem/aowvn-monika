package vn.aow.monika.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import vn.aow.monika.library.NdsContent
import java.util.concurrent.Executors
import kotlin.math.floor

/** Cách đặt hình game vào cửa sổ. */
enum class ScreenFit(val label: String) { ORIGINAL("Đúng tỉ lệ"), WHOLE("Phóng chẵn"), STRETCH("Kéo đầy") }

/** Chỗ của hình trong khung rộng [room]. [rows] là số dòng điểm ảnh sau khi xoay, để "phóng chẵn" gấp đúng số lần. */
internal fun fitPicture(room: Size, rows: Int, shape: Float, fit: ScreenFit): Rect {
    val tall = minOf(room.height, room.width / shape)
    val size = when (fit) {
        ScreenFit.STRETCH -> room
        ScreenFit.ORIGINAL -> Size(tall * shape, tall)
        ScreenFit.WHOLE -> floor(tall / rows).let { if (it < 1) Size(tall * shape, tall) else Size(rows * it * shape, rows * it) }
    }
    return Rect(Offset(((room.width - size.width) / 2).toInt().toFloat(), ((room.height - size.height) / 2).toInt().toFloat()), size)
}

/** Phần điều khiển của màn chơi: phím, tay cầm, menu, dừng khi rời cửa sổ. Không vẽ gì, nên test gọi thẳng được. */
class PlayControl(val session: CoreSession, private val data: PcData, private val window: ShellActions, private val keys: GameKeys = GameKeys.load(java.io.File(data.dir, "retroarch.cfg"))) {
    enum class Sheet { MAIN, OPTIONS, CHEATS }

    var sheet by mutableStateOf<Sheet?>(null)
        private set
    var focused by mutableStateOf(true)
        private set
    var speed by mutableIntStateOf(1)
        private set
    var slot by mutableIntStateOf(0)
    var leaving by mutableStateOf(false)
        private set
    var fit by mutableStateOf(data.screenFit)
        private set
    var sharp by mutableStateOf(data.sharpPicture)
        private set
    var volume by mutableIntStateOf(data.volume)
        private set

    /** Đi trong menu bằng phím và tay cầm, dùng lại phần của khung app. */
    val shell = Shell(object : ShellActions by window { override fun leaveFullscreen() = false }).apply { onBack = { back(); true } }

    /** Chỗ hình game đang hiện, để đổi chuột thành bút cảm ứng. */
    var shown = Rect.Zero

    private val down = HashSet<Key>()
    private var touch: Pair<Float, Float>? = null
    private val presses = PadPresses()

    /** Game Java: phím là phím điện thoại, tay cầm do Monika đọc, không có ô lưu, cheat hay tùy chọn lõi. */
    val phone = session.game.system.isJava
    /** Máy Java chưa nhận lệnh âm lượng và chơi lại; nano_j2me thì nhận. */
    val basic = phone && !session.hosted
    private var phoneHeld = emptySet<PhoneKey>()
    private var padKeys = emptySet<PhoneKey>()
    private var padRested = true
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "khung-tep").apply { isDaemon = true } }

    init {
        session.onMenuButton = { java.awt.EventQueue.invokeLater { if (sheet == null) open(Sheet.MAIN) } }
        if (volume != 100) session.volume(volume)
        if (!phone) disk.execute { runCatching { if (session.files.cheats.isFile) session.cheats(session.files.cheats.readText()) } }
    }

    /** Phím tới đây trước mọi ô trên màn hình. */
    fun onPreviewKey(e: KeyEvent): Boolean {
        val first = e.type == KeyEventType.KeyDown && down.add(e.key)
        if (e.type == KeyEventType.KeyUp) down.remove(e.key)
        if (first && (e.key == Key.F11 || e.isAltPressed && e.key == Key.Enter)) { window.toggleFullscreen(); return true }
        if (e.key == Key.Escape || e.key == Key.F1) {
            if (first) { if (sheet == null) open(Sheet.MAIN) else back() }
            return true
        }
        if (sheet != null) {
            if (e.key == Key.Tab) shell.showFocus = true
            return false
        }
        if (first && !inGame(e.key)) shortcut(e.key)
        send()
        return true
    }

    /** Phím tắt lúc chơi; phím nào game đang dùng thì không tới đây. */
    private fun shortcut(key: Key) {
        when (key) {
            Key.F2 -> if (!phone) save(0)
            Key.F4 -> if (!phone) load(0)
            Key.Spacebar -> changeSpeed(if (speed == 1) 2 else 1)
            else -> Unit
        }
    }

    /** Phím mà menu không dùng. */
    fun onKey(e: KeyEvent): Boolean = sheet != null && shell.onKey(e)

    /** Nút tay cầm lúc menu mở; [mask] theo thứ tự của libretro. */
    fun onPad(mask: Int, now: Long) {
        if (sheet == null) return presses.reset()
        presses.next(PAD.filterKeys { mask and it.mask != 0 }.values.toSet(), now).forEach(shell::onPad)
    }

    /** Tay cầm của game Java: các nút đang giữ, đọc từ Windows. Giữ Back và Start cùng lúc thì mở menu như các hệ khác. */
    fun onPhonePad(held: Set<Pad>, now: Long) {
        if (held.isEmpty()) padRested = true
        if (sheet != null) return presses.next(if (padRested) held else emptySet(), now).forEach(shell::onPad)
        presses.reset()
        if (Pad.BACK in held && Pad.START in held) { padKeys = emptySet(); padRested = false; return open(Sheet.MAIN) }
        val next = if (padRested && focused) held.mapTo(HashSet()) { GameKeys.PHONE_PAD.getValue(it) } else emptySet()
        if (next != padKeys) { padKeys = next; send() }
    }

    fun onFocus(on: Boolean) {
        if (on == focused) return
        focused = on
        if (!on) { down.clear(); touch = null }
        apply()
    }

    /** Chuột trên hình: Nintendo DS có màn cảm ứng, vài điện thoại Java cũng có. */
    fun onPointer(at: Offset?, pressed: Boolean) {
        if (!phone && session.game.system.core != NdsContent.CORE) return
        val next = at?.takeIf { pressed && sheet == null && !shown.isEmpty && (touch != null || shown.contains(it)) }
            ?.let { (it.x - shown.left) / shown.width to (it.y - shown.top) / shown.height }
        if (next == touch) return
        touch = next
        send()
    }

    fun open(which: Sheet) {
        sheet = which
        apply()
    }

    fun back() {
        sheet = if (sheet == Sheet.MAIN) null else Sheet.MAIN
        apply()
    }

    fun resume() { sheet = null; apply() }

    fun save(to: Int = slot) { if (session.canSave) session.save(to) else session.say("Game này không lưu nhanh được") }

    fun load(from: Int = slot) { disk.execute { session.load(from) }; resume() }

    fun changeSpeed(times: Int) {
        speed = times
        session.speed(times)
        session.say(if (times == 1) "Tốc độ thường" else "Chạy nhanh ${times}x")
    }

    fun nextFit() { fit = ScreenFit.entries[(fit.ordinal + 1) % ScreenFit.entries.size]; data.screenFit = fit }
    fun toggleSharp() { sharp = !sharp; data.sharpPicture = sharp }
    fun changeVolume(percent: Int) { volume = percent; data.volume = percent; session.volume(percent) }
    fun toggleFullscreen() = window.toggleFullscreen()
    fun restart() { session.reset(); resume() }
    fun nextDisc() { session.insertDisc((session.disc + 1) % session.discs); resume() }

    fun setOption(option: CoreOption) {
        if (option.values.isEmpty()) return
        val next = option.values[(option.values.indexOfFirst { it.first == option.value } + 1) % option.values.size].first
        disk.execute { session.setOption(option.key, next) }
    }

    fun setCheats(text: String) = disk.execute {
        runCatching {
            session.files.cheats.parentFile.mkdirs()
            if (text.isBlank()) session.files.cheats.delete() else session.files.cheats.replaceWith { it.writeText(text) }
        }
        session.cheats(text)
        session.say(if (text.isBlank()) "Đã bỏ hết mã cheat" else "Đã áp mã cheat")
    }

    fun leave() {
        leaving = true
        session.quit()
    }

    /** Menu mở hay cửa sổ không được chọn thì game dừng; đồng thời nhả hết phím để game không thấy phím kẹt. */
    private fun apply() {
        down.removeAll(::inGame)
        padRested = false
        send()
        session.pause(sheet != null || !focused)
    }

    private fun inGame(key: Key) = if (phone) key in GameKeys.PHONE else keys.maskOf(key) != 0

    private fun send() {
        if (phone) {
            val next = if (sheet != null || !focused) emptySet() else down.mapNotNullTo(HashSet()) { GameKeys.PHONE[it] } + padKeys
            (phoneHeld - next).forEach { session.phoneKey(it, false) }
            (next - phoneHeld).forEach { session.phoneKey(it, true) }
            phoneHeld = next
            session.input(0, focused, touch.takeIf { sheet == null })
        } else sendButtons()
    }

    private fun sendButtons() = session.input(if (sheet == null) down.fold(0) { all, k -> all or keys.maskOf(k) } else 0, focused, touch.takeIf { sheet == null })

    private companion object {
        /** Nút dưới của tay cầm (A của Xbox) là B của libretro. */
        val PAD = mapOf(
            GameButton.UP to Pad.UP, GameButton.DOWN to Pad.DOWN, GameButton.LEFT to Pad.LEFT, GameButton.RIGHT to Pad.RIGHT, GameButton.B to Pad.A, GameButton.A to Pad.B,
        )
    }
}
