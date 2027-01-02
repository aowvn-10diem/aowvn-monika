package vn.aow.monika.pc

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Vài hàm của Windows mà Java không có sẵn. Máy khác Windows, hoặc Windows cũ thiếu hàm, thì lặng lẽ bỏ qua. */
object Windows {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    private fun function(library: String, name: String): Function? =
        if (isWindows) runCatching { NativeLibrary.getInstance(library).getFunction(name) }.getOrNull() else null

    private val setAttribute by lazy { function("dwmapi", "DwmSetWindowAttribute") }
    private const val DARK_MODE_OLD = 19 // Windows 10 trước bản 2004
    private const val DARK_MODE = 20
    private const val BORDER_COLOR = 34 // ba mục màu chỉ có từ Windows 11
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36

    /**
     * Tô thanh tiêu đề GỐC của Windows theo màu app. Không tự vẽ thanh riêng, nhờ vậy giữ nguyên nút hệ thống,
     * bảng xếp cửa sổ khi rê vào nút phóng to, kéo sát mép và trình đọc màn hình.
     * @return true khi Windows nhận màu nền (Windows 11); Windows 10 chỉ đổi sáng hoặc tối.
     */
    fun paintTitleBar(hwnd: Long, colors: MonikaColors): Boolean {
        val call = setAttribute ?: return false
        fun set(id: Int, value: Int) =
            runCatching { call.invokeInt(arrayOf(Pointer(hwnd), id, IntByReference(value), 4)) == 0 }.getOrDefault(false)
        val dark = if (colors.isDark) 1 else 0
        if (!set(DARK_MODE, dark)) set(DARK_MODE_OLD, dark)
        set(TEXT_COLOR, colorRef(colors.text))
        set(BORDER_COLOR, colorRef(colors.track))
        return set(CAPTION_COLOR, colorRef(colors.surface))
    }

    /** Cửa sổ đã tự vẽ góc bo thì Windows 11 đừng bo và kẻ viền thêm lần nữa. */
    internal fun noSystemFrame(hwnd: Pointer) {
        val call = setAttribute ?: return
        for ((id, value) in listOf(33 to 1 /* không bo */, BORDER_COLOR to -2 /* không viền */))
            runCatching { call.invokeInt(arrayOf(hwnd, id, IntByReference(value), 4)) }
    }

    /** Windows xếp màu theo thứ tự xanh dương, xanh lá, đỏ. */
    internal fun colorRef(color: Color): Int {
        val argb = color.toArgb()
        return (argb and 0xFF shl 16) or (argb and 0xFF00) or (argb shr 16 and 0xFF)
    }

    private val parameters by lazy { function("user32", "SystemParametersInfoW") }

    /** Người dùng tắt hiệu ứng trong Cài đặt của Windows (Trợ năng, Hiệu ứng hình ảnh) thì app cũng không chuyển động. */
    fun animations(): Boolean {
        val on = IntByReference(1)
        runCatching { parameters?.invokeInt(arrayOf(0x1042, 0, on, 0)) } // SPI_GETCLIENTAREAANIMATION
        return on.value != 0
    }

    private val getState by lazy { function("xinput1_4", "XInputGetState") ?: function("xinput9_1_0", "XInputGetState") }

    /** Trạng thái tay cầm kiểu Xbox ở cổng [port] (0 đến 3); null khi cổng trống. */
    fun pad(port: Int): PadState? {
        val call = getState ?: return null
        val m = Memory(16)
        if (call.invokeInt(arrayOf(port, m)) != 0) return null
        return PadState(m.getShort(4).toInt() and 0xFFFF, m.getShort(8).toInt(), m.getShort(10).toInt(), m.getByte(6).toInt() and 0xFF, m.getByte(7).toInt() and 0xFF)
    }

    /**
     * Máy có card đồ họa thật không. Không có (máy ảo, chưa cài trình điều khiển) thì Direct3D vẫn chạy nhưng do CPU đóng giả, chậm hơn để Skia
     * tự vẽ. Không hỏi được thì coi như có.
     */
    fun hasGraphicsCard(): Boolean = runCatching {
        val make = function("dxgi", "CreateDXGIFactory1") ?: return true
        val id = Memory(16).apply { // IDXGIFactory1
            setInt(0, 0x770aae78); setShort(4, 0xf26f.toShort()); setShort(6, 0x4dba.toShort())
            write(8, byteArrayOf(0xa8.toByte(), 0x29, 0x25, 0x3c, 0x83.toByte(), 0xd1.toByte(), 0xb3.toByte(), 0x87.toByte()), 0, 8)
        }
        val made = PointerByReference()
        if (make.invokeInt(arrayOf(id, made)) != 0) return true
        fun call(what: Pointer, index: Long, vararg args: Any?) = Function.getFunction(what.getPointer(0).getPointer(index * Native.POINTER_SIZE)).invokeInt(arrayOf(what, *args))
        val factory = made.value
        var real = false
        try {
            for (i in 0..15) {
                val found = PointerByReference()
                if (call(factory, 12, i, found) != 0) break // EnumAdapters1
                val told = Memory(312) // DXGI_ADAPTER_DESC1
                if (call(found.value, 10, told) == 0 && told.getInt(304) and 2 == 0 && "Basic Render" !in told.getWideString(0)) real = true
                call(found.value, 2)
            }
        } finally { call(factory, 2) }
        real
    }.getOrDefault(true)

    /** Dọn rác rồi trả phần nhớ đang thừa cho Windows: cả của máy Java lẫn của Skia và các thư viện viết bằng C. */
    fun giveBackMemory() {
        System.gc()
        if (!isWindows) return
        runCatching { function("kernel32", "HeapCompact")?.invokeLong(arrayOf(function("kernel32", "GetProcessHeap")?.invokePointer(emptyArray()), 0)) }
    }

    private val foreground by lazy { function("user32", "GetForegroundWindow") }
    private val windowProcess by lazy { function("user32", "GetWindowThreadProcessId") }

    /** Tiến trình có cửa sổ đang được chọn; null khi không biết. */
    fun foregroundPid(): Long? {
        val window = foreground?.invokePointer(emptyArray()) ?: return null
        val pid = IntByReference()
        windowProcess?.invokeInt(arrayOf(window, pid)) ?: return null
        return pid.value.toLong() and 0xFFFFFFFF
    }
}
