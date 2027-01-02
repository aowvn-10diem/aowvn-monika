package vn.aow.monika.pc

import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.system.exitProcess

/** Đóng giả `monika-khung` cho [PlayTest]: nói đúng giao thức, ghi mọi lệnh nhận được ra stderr. */
fun main() {
    val input = DataInputStream(System.`in`.buffered())
    val out = System.out
    fun send(type: Char, data: ByteArray) {
        out.write(ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(type.code.toByte()).putInt(data.size).array()); out.write(data); out.flush()
    }
    fun event(text: String) = send('E', text.toByteArray())
    fun log(text: String) { System.err.write("$text\n".toByteArray()); System.err.flush() }
    while (true) {
        val type = input.read().also { if (it < 0) exitProcess(0) }.toChar()
        val size = Integer.reverseBytes(input.readInt())
        val data = ByteArray(size).also(input::readFully)
        when (type) {
            'O' -> {
                log("O ${data.decodeToString().lines().size} dòng")
                send('R', "fps=60\nrate=32768\ndisks=1\ndisk=0\nstate=1".toByteArray())
                send('O', "man\u001dMàn hình\u001ddoc\u001ddoc\u001fDọc\u001engang\u001fNgang\u001ctoc\u001dTốc độ xử lý\u001d1\u001d1\u001f1\u001e2\u001f2\u001c".toByteArray())
                // 4 x 2 điểm ảnh, nửa trái đỏ, nửa phải xanh dương, kiểu RGB565.
                val frame = ByteBuffer.allocate(12 + 16).order(ByteOrder.LITTLE_ENDIAN).putShort(4).putShort(2).put(2).put(0).putShort(0).putFloat(2f)
                repeat(2) { repeat(2) { frame.putShort(0xF800.toShort()) }; repeat(2) { frame.putShort(0x001F) } }
                send('F', frame.array())
            }
            'I' -> ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).let { b ->
                val keys = b.getShort().toInt() and 0xFFFF; val flags = b.get().toInt(); val x = b.getShort(); val y = b.getShort()
                log("I $keys $flags"); log("I $keys $flags $x $y")
            }
            'P', 'S', 'V', 'd' -> log("$type ${data[0]}")
            'K' -> log("K ${data[0]} ${data[1]}")
            's' -> { log("s "); send('S', "save nhanh của FakeCore".toByteArray()) }
            'c' -> when (val text = data.decodeToString()) {
                "TAY CẦM: menu" -> event("menu")
                "VÙNG NHỚ HỎNG" -> send('M', "khong-co-vung-nay\n4096\n1024".toByteArray())
                "ĐĨA ĐẦY" -> { event("hong-save"); event("mat-save") }
                "HỎNG" -> { event("tin sắp hỏng"); exitProcess(7) }
                else -> log("c $text")
            }
            'q' -> { log("q "); exitProcess(0) }
            else -> log("$type ${data.decodeToString()}")
        }
    }
}
