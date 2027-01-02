package vn.aow.monika.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** Một tùy chọn của lõi giả lập: [values] là giá trị và chữ hiện ra. */
data class CoreOption(val key: String, val label: String, val value: String, val values: List<Pair<String, String>>) {
    val shown: String get() = values.find { it.first == value }?.second ?: value
}

/** Một hình của game. [turns] là số lần xoay 90° ngược chiều kim đồng hồ, [aspect] là tỉ lệ rộng trên cao mà máy thật hiện ra (chưa xoay). */
class Picture(val image: Image, val turns: Int, aspect: Float, val stamp: Int = 0) {
    /** Tỉ lệ sau khi xoay. Có lõi báo sẵn tỉ lệ đã xoay, có lõi không. */
    val shape: Float = if (turns % 2 == 1 && (aspect > 1) == (image.width > image.height)) 1 / aspect else aspect
}

/** Các tệp của một ván chơi. Tên và chỗ nằm giống hệt RetroArch. */
class SessionFiles(val save: File, val states: File, val name: String, val options: File, val cheats: File) {
    fun state(slot: Int) = File(states, if (slot == 0) "$name.state" else "$name.state$slot")
    fun picture(slot: Int) = File(states, state(slot).name + ".png")
}

/**
 * Một ván chơi trong khung Monika: nói chuyện với tiến trình `monika-khung` (pc/khung/khung.c, xem giao thức ở đầu tệp đó).
 * Các thuộc tính đọc được ngay từ Compose. Lệnh gửi đi qua một luồng riêng nên không hàm nào ở đây làm đứng giao diện.
 */
class CoreSession(val game: PcGame, val files: SessionFiles, private val process: Process, settings: Map<String, String>, /** Chạy trong `monika-khung`, nhận đủ mọi lệnh; máy Java thì không. */ val hosted: Boolean = false) {
    /** Tăng lên mỗi khi có hình mới; đọc ở phần vẽ để chỉ vẽ lại hình, không dựng lại màn. */
    var frame by mutableIntStateOf(0)
        private set
    /** Đã có hình đầu tiên. Tách khỏi [frame] để phần chữ của màn chơi không phải dựng lại theo từng hình. */
    var shown by mutableStateOf(false)
        private set
    var started by mutableStateOf(false)
        private set
    var canSave by mutableStateOf(false)
        private set
    var discs by mutableIntStateOf(0)
        private set
    var disc by mutableIntStateOf(0)
        private set
    var options by mutableStateOf(emptyList<CoreOption>())
        private set
    /** Dòng báo ngắn hiện trên hình; số đi kèm để hai lần báo giống nhau vẫn hiện lại. */
    var notice by mutableStateOf<Pair<Int, String>?>(null)
        private set
    /** Tăng lên khi có ô lưu vừa ghi xong, để danh sách ô đọc lại. */
    var saved by mutableIntStateOf(0)
        private set
    /** Nút tay cầm đang giữ trong lúc game dừng, để đi trong menu. */
    var padHeld by mutableIntStateOf(0)
        private set
    /** Gọi từ luồng đọc khi bấm Start + Select trên tay cầm. */
    @Volatile var onMenuButton: () -> Unit = {}

    /** Lõi báo không mở được card đồ họa: nên chuyển sang RetroArch. */
    @Volatile var noGraphics = false
        private set

    /** Thoát rồi mà vẫn chưa ghi được vào tệp save: lời phải nói cho người chơi, không lặng lẽ bỏ qua. */
    @Volatile var saveTrouble: String? = null
        private set

    val stats = PlayStats()
    private var shared: SharedFrames? = null
    private val lock = Any()
    private var picture: Picture? = null
    private var drawn: Picture? = null
    private val outbox = LinkedBlockingQueue<Pair<Char, ByteArray>>()
    private val saving = ConcurrentLinkedQueue<Int>()

    init {
        send('O', settings.entries.joinToString("\n") { "${it.key}=${it.value}" }.toByteArray())
        thread(isDaemon = true, name = "khung-gui") {
            runCatching {
                process.outputStream.use { out ->
                    while (true) {
                        val (type, data) = outbox.take()
                        out.write(ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(type.code.toByte()).putInt(data.size).array())
                        out.write(data)
                        out.flush()
                        if (type == QUIT) break
                    }
                }
            }
        }
    }

    /** Đọc tới khi game thoát; trả về mã thoát. */
    fun run(): Int {
        try { process.inputStream.use { read(DataInputStream(BufferedInputStream(it, 1 shl 16))) } } catch (_: java.io.IOException) { /* tiến trình đã đóng ống */ }
        finally { shared?.close(); shared = null }
        val code = process.waitFor()
        outbox.add(QUIT to ByteArray(0)) // cho luồng gửi dừng
        return code
    }

    /** Dùng hình mới nhất trong lúc không ai thay nó. */
    fun <T> withPicture(block: (Picture) -> T): T? = synchronized(lock) { picture?.let(block) }

    /** Như [withPicture], gọi từ chỗ vẽ ra màn hình: tính cả vào [stats]. */
    fun drawPicture(block: (Picture) -> Unit) = withPicture { if (it !== drawn) { drawn = it; stats.drawn(it.stamp) }; block(it) }

    fun close() = synchronized(lock) { picture?.image?.close(); picture = null; drawn = null }

    fun input(buttons: Int, focused: Boolean, touch: Pair<Float, Float>?) {
        // Toạ độ chạm từ 0 tới 1 trên hình, đổi sang -32767 tới 32767 của libretro.
        fun axis(v: Float) = ((v.coerceIn(0f, 1f) * 2 - 1) * 0x7FFF).toInt().toShort()
        send('I', ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN).putShort(buttons.toShort()).put(((if (focused) 1 else 0) or (if (touch != null) 2 else 0)).toByte())
            .putShort(axis(touch?.first ?: 0.5f)).putShort(axis(touch?.second ?: 0.5f)).array())
    }

    /** Phím điện thoại của game Java, số thứ tự ở [PhoneKey]. */
    fun phoneKey(key: PhoneKey, down: Boolean) = send('K', byteArrayOf(key.ordinal.toByte(), if (down) 1 else 0))

    fun pause(on: Boolean) { stats.rest(); send('P', byteArrayOf(if (on) 1 else 0)) }
    fun speed(times: Int) = send('S', byteArrayOf(times.toByte()))
    fun volume(percent: Int) = send('V', byteArrayOf(percent.toByte()))
    fun reset() = send('r')
    fun insertDisc(index: Int) = send('d', byteArrayOf(index.toByte()))
    fun quit() = send(QUIT)

    /** Mỗi dòng một mã; mã bắt đầu bằng `#` là đang tắt. */
    fun cheats(text: String) = send('c', text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.joinToString("\n").toByteArray())

    fun save(slot: Int) { saving.add(slot); send('s') }

    /** Gọi ngoài luồng giao diện: tệp save nhanh của Dreamcast có thể nặng hàng chục MB. */
    fun load(slot: Int) {
        val file = files.state(slot)
        runCatching { StateFile.unwrap(file.readBytes()) }.onSuccess { send('l', it) }.onFailure { say(if (file.isFile) "Ô lưu này bị hỏng, không tải được" else "Ô này chưa có gì") }
    }

    fun setOption(key: String, value: String) {
        send('n', "$key=$value".toByteArray())
        options = options.map { if (it.key == key) it.copy(value = value) else it }
        runCatching { writeOption(files.options, key, value) }
    }

    fun say(text: String) { notice = (notice?.first ?: 0) + 1 to text }

    /** Chờ game ghi save rồi thoát, khi người dùng đóng cả Monika. */
    fun quitAndWait(ms: Long) { quit(); process.waitFor(ms, java.util.concurrent.TimeUnit.MILLISECONDS) }

    private fun send(type: Char, data: ByteArray = ByteArray(0)) { outbox.add(type to data) }

    private fun read(input: DataInputStream) {
        val head = ByteArray(5)
        var data = ByteArray(0)
        while (true) {
            if (input.readNBytes(head, 0, 5) < 5) return
            val size = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(1)
            if (size < 0 || size > MAX_PACKET) throw java.io.IOException("gói dài $size byte")
            val type = head[0].toInt().toChar()
            // Hình về 60 lần mỗi giây nên dùng lại một vùng nhớ; các gói khác thì giữ nguyên.
            if (type == 'F') {
                if (data.size != size) data = ByteArray(size)
                input.readFully(data)
                show(data)
            } else onPacket(type, ByteArray(size).also(input::readFully))
        }
    }

    private fun show(data: ByteArray) {
        if (data.size < FrameHead.SIZE) return
        val head = FrameHead(ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN))
        if (head.size == 0 || data.size != FrameHead.SIZE + head.size) return
        show(Picture(Image.makeRaster(head.info, data.copyOfRange(FrameHead.SIZE, data.size), head.width * head.bytes), head.turns, head.aspect, head.stamp))
    }

    private fun show(next: Picture) {
        synchronized(lock) {
            picture?.image?.close()
            picture = next
        }
        stats.arrived()
        frame++
        shown = true
    }

    private fun onPacket(type: Char, data: ByteArray) {
        when (type) {
            'R' -> {
                val told = data.decodeToString().lines().associate { it.substringBefore('=') to it.substringAfter('=') }
                discs = told["disks"]?.toIntOrNull() ?: 0
                disc = told["disk"]?.toIntOrNull() ?: 0
                canSave = told["state"] == "1" && !game.system.isJava // game Java tự ghi save, không có ô lưu
                started = true
            }
            'M' -> {
                shared?.close()
                // Máy không cho dùng vùng nhớ chung thì bảo tiến trình kia gửi hình qua ống.
                shared = runCatching { SharedFrames(data.decodeToString()) }.onFailure { send('h') }.getOrNull()
            }
            'H' -> shared?.take()?.let(::show)
            'O' -> options = parseOptions(data.decodeToString())
            'S' -> store(saving.poll() ?: return, data)
            'E' -> onEvent(data.decodeToString())
        }
    }

    private fun onEvent(text: String) {
        val rest = text.substringAfter(' ', "")
        when (text.substringBefore(' ')) {
            "menu" -> onMenuButton()
            "nut" -> padHeld = rest.toIntOrNull() ?: 0
            "tay-cam" -> say("Đã nhận tay cầm")
            "rut-tay-cam" -> say("Tay cầm vừa ngắt")
            "da-tai" -> say(if (rest == "1") "Đã tải" else "Ô lưu này của bản giả lập khác, không tải được")
            "dia" -> { disc = rest.substringBefore(' ').toIntOrNull() ?: disc; say(if (rest.endsWith(" 1")) "Đã đổi sang đĩa ${disc + 1}" else "Không đổi được đĩa") }
            "hong-save" -> say("Chưa ghi được save, Monika đang thử lại. Hãy xem ổ đĩa còn chỗ trống không")
            "lai-ghi-duoc-save" -> say("Đã ghi được save")
            "save-de-rieng" -> saveTrouble = SAVE_ASIDE
            "mat-save" -> saveTrouble = SAVE_LOST
            "loi-card" -> noGraphics = true
            "tin" -> if (rest.isNotBlank()) say(rest.trim())
        }
    }

    private fun store(slot: Int, state: ByteArray) {
        if (state.isEmpty()) return say("Game này không lưu nhanh được lúc này")
        runCatching {
            files.states.mkdirs()
            files.state(slot).replaceWith { it.writeBytes(StateFile.wrap(state)) }
            val shot = withPicture { it.image.encodeToData(EncodedImageFormat.PNG)?.bytes }
            files.picture(slot).let { file -> if (shot != null) file.writeBytes(shot) else file.delete() }
        }.onSuccess { say("Đã lưu ${slotName(slot)}") }.onFailure { say("Không ghi được ô lưu: ${it.message}") }
        saved++
    }

    companion object {
        private const val QUIT = 'q'
        private const val MAX_PACKET = 1 shl 28
        internal const val SAVE_ASIDE = "Tệp save đang bị chương trình khác giữ nên phần vừa chơi được cất ở tệp bên cạnh. Monika sẽ tự nhận lại ở lần chơi tới."
        internal const val SAVE_LOST = "Không ghi được save của lần chơi vừa rồi. Hãy xem ổ đĩa còn chỗ trống không. Save của lần trước vẫn còn nguyên."

        fun slotName(slot: Int) = if (slot == 0) "ô nhanh" else "ô $slot"

        internal fun parseOptions(text: String): List<CoreOption> = text.split('\u001c').filter { it.isNotEmpty() }.mapNotNull { line ->
            val (key, label, value, values) = line.split('\u001d').takeIf { it.size == 4 } ?: return@mapNotNull null
            CoreOption(key, label, value, values.split('\u001e').filter { it.isNotEmpty() }.map { it.substringBefore('\u001f') to it.substringAfter('\u001f') })
        }

        private val OPTION = Regex("""^\s*([^=\s]+)\s*=\s*"(.*)"\s*$""")

        internal fun readOptions(file: File): Map<String, String> =
            if (!file.isFile) emptyMap() else runCatching { file.readLines() }.getOrDefault(emptyList()).mapNotNull(OPTION::find).associate { it.groupValues[1] to it.groupValues[2] }

        /** Ghi vào đúng tệp tùy chọn của RetroArch, giữ nguyên các dòng khác. */
        internal fun writeOption(file: File, key: String, value: String) {
            val all = readOptions(file) + (key to value)
            file.parentFile.mkdirs()
            file.replaceSafely { it.write(RetroArch.render(all)) }
        }

        /** Đọc hết rồi bỏ: tránh tiến trình con đứng vì ống đầy. */
        internal fun InputStream.drain() = use { it.readAllBytes(); Unit }
    }
}
