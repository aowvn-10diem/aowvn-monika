package vn.aow.monika.pc

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Phím của điện thoại, đúng thứ tự mà FreeJ2ME-Plus dùng (Mobile.keyArray). */
enum class PhoneKey { UP, DOWN, LEFT, RIGHT, NUM9, NUM7, NUM0, FIRE, SOFT_RIGHT, SOFT_LEFT, NUM1, NUM3, STAR, POUND, NUM2, NUM4, NUM6, NUM8, NUM5, CLEAR }

/**
 * Phần chạy game Java không cửa sổ, ở trong tiến trình có rào ([runJavaGame]). Nói cùng giao thức với `monika-khung` (đầu tệp
 * pc/khung/khung.c): nhận I, K, P, S, q; gửi R, F.
 *
 * Gọi thẳng các hàm công khai của FreeJ2ME-Plus, như bản libretro của nó vẫn làm. Không đưa đối tượng nào của Monika vào bên trong:
 * game với tới được chúng thì rào có thêm một chỗ để dò.
 */
internal class JavaStage {
    // Giữ hai ống thật trước khi dựng rào; từ đây game chỉ in được vào nhật ký, không chen được vào đường hình.
    private val out = FileOutputStream(FileDescriptor.out)
    private val input = DataInputStream(FileInputStream(FileDescriptor.`in`).buffered())

    init {
        System.setOut(System.err)
        System.setIn(ByteArrayInputStream(ByteArray(0)))
    }

    fun play(loader: ClassLoader, game: File, width: Int, height: Int) {
        val mobile = loader.loadClass("org.recompile.mobile.Mobile")
        val platform = loader.loadClass("org.recompile.mobile.MobilePlatform")
        mobile.getMethod("clearOldLog").invoke(null)
        mobile.getField("lcdWidth").setInt(null, width)
        mobile.getField("lcdHeight").setInt(null, height)
        val int = Int::class.javaPrimitiveType
        val phone = platform.getConstructor(int, int).newInstance(width, height)
        // Hàm báo đổi cài đặt: không có bảng cài đặt nào nên dùng một Thread rỗng, chạy thì không làm gì.
        mobile.getMethod("setPlatform", platform, Runnable::class.java).invoke(null, phone, Thread())
        mark("dựng máy")
        check(platform.getMethod("load", String::class.java).invoke(phone, game.toURI().toString()) == true) { "Trình chạy không nạp được game" }
        @Suppress("UNCHECKED_CAST")
        val settings = mobile.getField("config").get(null).let { it.javaClass.getField("settings").get(it) as MutableMap<String, String> }
        settings["scrwidth"] = "$width"
        settings["scrheight"] = "$height"
        mobile.getMethod("updateSettings").invoke(null)
        platform.getMethod("resizeLCD", int, int).invoke(phone, width, height)

        val midlet = mobile.getField("midlet")
        val terminated = platform.getField("appTerminated")
        fun running() = midlet.get(null) != null
        fun ended() = terminated.getBoolean(null)
        running(); ended() // nạp hai lớp này ở đây: hai luồng cùng nạp lần đầu thì có thể chờ nhau mãi
        mark("nạp game")
        waitForStart()
        packet('R', "fps=60\nrate=0\ndisks=0\ndisk=0\nstate=0".toByteArray())
        thread(name = "MIDlet") { platform.getMethod("runJar").invoke(phone) }
        thread(isDaemon = true, name = "hinh") { pump(phone, platform, ::ended) }
        thread(isDaemon = true, name = "phim") { runCatching { Controls(mobile, platform, width, height).listen() }; exitProcess(0) }
        while (!running() && !ended() && Thread.getAllStackTraces().keys.any { it.name == "MIDlet" }) Thread.sleep(100)
        check(running() || ended()) { "Trình chạy không nạp được game" }
    }

    /** Gửi hình ngay khi đổi, nhiều nhất khoảng 60 lần mỗi giây. So hình rẻ hơn nhiều so với gửi, nên xem thường xuyên để hình không nằm chờ. */
    private fun pump(phone: Any, platform: Class<*>, ended: () -> Boolean) {
        val front = platform.getMethod("getLcdFrontbuffer")
        val type = front.returnType
        val (pixelsOf, widthOf, heightOf) = listOf("getDataBuffer", "getWidth", "getHeight").map(type::getMethod)
        var sent = IntArray(0) // hình vừa gửi, đúng như trong game
        var solid = IntArray(0) // thêm độ đặc cho bên vẽ
        var size = 0 to 0
        var first = true
        var bytes = ByteBuffer.allocate(0)
        while (!ended()) {
            val picture = front.invoke(phone)
            val w = widthOf.invoke(picture) as Int
            val h = heightOf.invoke(picture) as Int
            val changed = synchronized(picture) {
                val now = pixelsOf.invoke(picture) as IntArray
                if (now.size != w * h || size == w to h && now.contentEquals(sent)) false
                else { if (sent.size == now.size) now.copyInto(sent) else sent = now.clone(); true }
            }
            if (changed) {
                if (size != w to h) {
                    size = w to h
                    solid = IntArray(sent.size)
                    bytes = ByteBuffer.allocate(5 + FrameHead.SIZE + 4 * sent.size).order(ByteOrder.LITTLE_ENDIAN)
                }
                for (i in sent.indices) solid[i] = sent[i] or (0xFF shl 24)
                bytes.clear()
                bytes.put('F'.code.toByte()).putInt(FrameHead.SIZE + 4 * sent.size)
                    .putShort(w.toShort()).putShort(h.toShort()).put(1).put(0).putShort(PlayStats.stampOf(System.nanoTime()).toShort()).putFloat(w.toFloat() / h)
                bytes.asIntBuffer().put(solid)
                synchronized(this) { out.write(bytes.array()) }
                if (first) { first = false; mark("hình đầu") }
                Thread.sleep(13)
            } else Thread.sleep(3)
        }
        // Người chơi chọn Thoát trong game: đóng luôn để về Thư viện, chờ một chút vì game có thể còn đang ghi save.
        Thread.sleep(500)
        exitProcess(0)
    }

    /**
     * Mọi việc trên đây không cần người chơi, nên Monika cho làm từ lúc họ mở trang của game ([JavaPlayer.prepare]), rồi đứng chờ ở đây. Lệnh đầu tiên
     * (gói 'O' của [CoreSession]) là lúc bấm Chơi. Ống đóng là họ đã đi chỗ khác, hoặc Monika đã tắt.
     */
    private fun waitForStart() {
        val head = ByteArray(5)
        if (input.readNBytes(head, 0, 5) < 5) exitProcess(0)
        input.skipNBytes(ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(1).toLong())
        mark("bắt đầu")
    }

    /** Ghi vào nhật ký lần chơi: xong việc [what] sau bao lâu kể từ lúc tiến trình này được mở. */
    private fun mark(what: String) = System.err.println("[java] $what: ${sinceOpened()} ms")

    @Synchronized
    private fun packet(type: Char, data: ByteArray) {
        out.write(ByteBuffer.allocate(5 + data.size).order(ByteOrder.LITTLE_ENDIAN).put(type.code.toByte()).putInt(data.size).put(data).array())
    }

    /** Phím, chuột, dừng, chạy nhanh. Ống đóng (Monika đã tắt) thì hàm [listen] kết thúc. */
    private inner class Controls(private val mobile: Class<*>, private val platform: Class<*>, private val width: Int, private val height: Int) {
        private val int = Int::class.javaPrimitiveType
        private val held = platform.getField("pressedKeys").get(null) as BooleanArray
        private val codeOf = mobile.getMethod("getMobileKey", int)
        private val methods = listOf("keyPressed", "keyReleased", "keyRepeated").associateWith { platform.getMethod(it, int) } +
            listOf("pointerPressed", "pointerReleased", "pointerDragged").associateWith { platform.getMethod(it, int, int) }
        private var touching = false
        private var at = 0 to 0

        @Volatile private var repeating = -1
        @Volatile private var repeatAt = 0L

        private fun key(what: String, key: Int) { runCatching { methods.getValue(what).invoke(null, codeOf.invoke(null, key)) } }
        private fun pointer(what: String) { runCatching { methods.getValue(what).invoke(null, at.first, at.second) } }

        fun listen() {
            // Giữ phím thì lặp lại như điện thoại thật; cùng nhịp với bản gốc của trình chạy.
            thread(isDaemon = true, name = "lap-phim") {
                while (true) {
                    Thread.sleep(33)
                    val key = repeating
                    if (key >= 0 && System.currentTimeMillis() >= repeatAt) key("keyRepeated", key)
                }
            }
            val head = ByteArray(5)
            while (input.readNBytes(head, 0, 5) == 5) {
                val size = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(1)
                if (size !in 0..(1 shl 20)) return
                val data = ByteBuffer.wrap(input.readNBytes(size)).order(ByteOrder.LITTLE_ENDIAN)
                when (head[0].toInt().toChar()) {
                    'K' -> press(data.get(0).toInt(), data.get(1).toInt() != 0)
                    'I' -> touch(data.get(2).toInt() and 2 != 0, place(data.getShort(3), width) to place(data.getShort(5), height))
                    'P' -> if (mobile.getField("isPaused").getBoolean(null) != (data.get(0).toInt() != 0)) platform.getMethod("pauseResumeApp").invoke(null)
                    'S' -> { mobile.getField("fastForwardMultiplier").setFloat(null, data.get(0).toFloat()); held[FAST] = data.get(0) > 1 }
                    'q' -> return
                }
            }
        }

        private fun place(v: Short, size: Int) = ((v + 0x7FFF) * (size - 1L) / (2 * 0x7FFF)).toInt().coerceIn(0, size - 1)

        private fun press(key: Int, down: Boolean) {
            if (key !in PhoneKey.entries.indices || held[key] == down) return
            held[key] = down
            if (down) { repeating = key; repeatAt = System.currentTimeMillis() + 350 }
            else if (repeating == key) repeating = PhoneKey.entries.indices.firstOrNull { held[it] } ?: -1
            key(if (down) "keyPressed" else "keyReleased", key)
        }

        private fun touch(down: Boolean, to: Pair<Int, Int>) {
            val moved = to != at
            if (down) at = to
            if (down && !touching) pointer("pointerPressed") else if (!down && touching) pointer("pointerReleased") else if (down && moved) pointer("pointerDragged")
            touching = down
        }
    }

    private companion object {
        /** Ô trong pressedKeys báo đang chạy nhanh. */
        const val FAST = 20
    }
}
