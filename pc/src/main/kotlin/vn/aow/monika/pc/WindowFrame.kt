package vn.aow.monika.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.util.concurrent.ConcurrentHashMap

/** Ba nút ở góc phải cửa sổ. */
enum class FrameButton(internal val hit: Int) { MINIMIZE(8), MAXIMIZE(9), CLOSE(20) }

/**
 * Khung cửa sổ tự vẽ của Monika: bốn góc bo tròn và bóng đổ do app vẽ, nên giống nhau trên Windows 10, Windows 11 và máy ảo (Windows
 * chỉ tự bo góc trên Windows 11 máy thật). Mọi việc còn lại vẫn để Windows làm: kéo, sát mép để xếp, bấm đúp để phóng to, kéo giãn,
 * bảng xếp cửa sổ khi rê vào nút phóng to, bảng chuột phải. Làm vậy bằng cách trả lời Windows chỗ nào là thanh tiêu đề, chỗ nào là mép
 * (WM_NCHITTEST). Cách làm học từ compose-fluent-ui (Apache-2.0) và aurora.
 */
class WindowFrame private constructor(private val hwnd: Pointer) {
    /** Cửa sổ đang phóng to hoặc xếp sát mép: góc vuông, không chừa lề bóng, đúng như Windows. */
    var flat by mutableStateOf(false)
        private set
    /** Riêng lúc phóng to: nút giữa đổi thành nút thu lại. Cửa sổ xếp sát mép thì vẫn là nút phóng to, như Windows. */
    var zoomed by mutableStateOf(false)
        private set
    var hovered by mutableStateOf<FrameButton?>(null)
        private set
    var pressed by mutableStateOf<FrameButton?>(null)
        private set
    var active by mutableStateOf(true)
        private set

    /** Giao diện báo lại sau mỗi lần xếp, tính bằng điểm ảnh từ góc trái trên cửa sổ. */
    @Volatile var caption = Rect.Zero
    val buttons = ConcurrentHashMap<FrameButton, Rect>()

    /** Ô bấm được nằm trong dải tiêu đề. */
    private val holes = ConcurrentHashMap<Any, Rect>()
    fun hole(owner: Any, at: Rect) { holes[owner] = at }
    fun release(owner: Any) { holes.remove(owner) }

    /** Bề dày mép kéo giãn: phần lề bóng cộng vài điểm ảnh bên trong. */
    @Volatile var edge = 0f
    /**
     * Toàn màn hình tự làm, không qua AWT: AWT đổi nền cửa sổ thành đục khi vào toàn màn hình, lúc ra thì góc và bóng thành màu đen.
     */
    var fullscreen by mutableStateOf(false)
        private set
    private val before = Memory(44)
    private var looks = 0
    private var squaring = false

    /** JNA không giữ hộ hàm gọi ngược: mất tham chiếu là Windows gọi vào chỗ trống. */
    private val procs = mutableListOf<WindowProc>()

    private fun subclass(target: Pointer, handle: (old: Pointer, msg: Int, w: Long, l: Long) -> Long?) {
        var old: Pointer? = null
        val proc = WindowProc { h, msg, w, l ->
            val own = runCatching { old?.let { handle(it, msg, w, l) } }.getOrNull()
            own ?: old?.let { U.CallWindowProcW(it, h, msg, w, l) } ?: U.DefWindowProcW(h, msg, w, l)
        }
        procs += proc
        old = U.GetWindowLongPtrW(target, GWLP_WNDPROC)
        U.SetWindowLongPtrW(target, GWLP_WNDPROC, proc)
    }

    private fun onFrame(old: Pointer, msg: Int, w: Long, l: Long): Long? {
        when (msg) {
            WM_NCCALCSIZE -> {
                // Cả cửa sổ là vùng vẽ. Lúc phóng to, Windows cho cửa sổ thò ra ngoài màn hình một mép: cắt lại theo vùng dùng được.
                if (U.IsZoomed(hwnd) && !fullscreen) workArea()?.let { a -> Pointer(l).write(0, intArrayOf(a[0], a[1], a[2], a[3]), 0, 4) }
                return 0
            }
            WM_FULLSCREEN -> { applyFullscreen(w != 0L); return 0 }
            WM_NCHITTEST -> return hit(l).toLong()
            // Không cho Windows vẽ khung cũ của nó đè lên khi cửa sổ được chọn hay mất chọn.
            WM_NCPAINT -> return 0
            WM_NCACTIVATE -> { active = w != 0L; return U.DefWindowProcW(hwnd, msg, w, -1) }
            WM_WINDOWPOSCHANGED -> {
                val done = U.CallWindowProcW(old, hwnd, msg, w, l)
                updateFlat()
                // Windows xếp xong một lúc mới ghi nhận cửa sổ đang xếp sát mép mà không báo: xem lại vài lần cho tới khi đã yên.
                looks = 15
                U.SetTimer(hwnd, SETTLED, 200, null)
                return done
            }
            WM_TIMER -> if (w == SETTLED) { if (--looks <= 0) U.KillTimer(hwnd, SETTLED); updateFlat(); return 0 }
            WM_NCMOUSEMOVE, WM_NCMOUSELEAVE, WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK, WM_NCLBUTTONUP, WM_NCRBUTTONUP -> return onCaptionMouse(msg, w, l)
            WM_SYSCOMMAND -> if (w and 0xFFF0 == SC_KEYMENU && l == ' '.code.toLong()) {
                val r = rect() ?: return 0
                systemMenu(r[0] + edge.toInt(), r[1] + caption.bottom.toInt())
                return 0
            }
        }
        return null
    }

    /** Chuột trên ba nút và trên thanh tiêu đề; null là để Windows làm như thường. */
    private fun onCaptionMouse(msg: Int, w: Long, l: Long): Long? {
        val over = button(w)
        when (msg) {
            WM_NCMOUSEMOVE -> {
                hovered = over
                if (pressed != over) pressed = null
                if (over == null) return null
                U.TrackMouseEvent(TrackMouse(hwnd))
            }
            WM_NCMOUSELEAVE -> { hovered = null; pressed = null; return null }
            WM_NCRBUTTONUP -> if (w == HTCAPTION) systemMenu(x(l), y(l)) else return null
            WM_NCLBUTTONUP -> { if (over == null) return null; if (pressed == over) click(over); pressed = null }
            else -> pressed = over ?: return null
        }
        return 0
    }

    /** Làm ở luồng của chính cửa sổ, để không lẫn với lúc Windows đang kéo hay đổi cỡ nó. */
    fun toggleFullscreen(on: Boolean) { U.PostMessageW(hwnd, WM_FULLSCREEN, if (on) 1 else 0, 0) }

    private fun applyFullscreen(on: Boolean) {
        if (on == fullscreen) return
        val style = U.GetWindowLongW(hwnd, GWL_STYLE)
        if (on) {
            val all = monitor(4) ?: return
            before.clear()
            before.setInt(0, 44)
            if (!U.GetWindowPlacement(hwnd, before)) return
            fullscreen = true
            U.SetWindowLongW(hwnd, GWL_STYLE, style and FRAMED.inv())
            U.SetWindowPos(hwnd, null, all[0], all[1], all[2] - all[0], all[3] - all[1], SWP_FRAMECHANGED and 0x0003.inv())
        } else {
            fullscreen = false
            U.SetWindowLongW(hwnd, GWL_STYLE, style or FRAMED)
            U.SetWindowPlacement(hwnd, before)
            U.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FRAMECHANGED)
        }
    }

    fun click(button: FrameButton) {
        val command = when (button) {
            FrameButton.MINIMIZE -> SC_MINIMIZE
            FrameButton.MAXIMIZE -> if (U.IsZoomed(hwnd)) SC_RESTORE else SC_MAXIMIZE
            FrameButton.CLOSE -> SC_CLOSE
        }
        U.PostMessageW(hwnd, WM_SYSCOMMAND, command, 0)
    }

    private fun updateFlat() {
        if (U.IsIconic(hwnd)) return
        // IsWindowArranged có từ Windows 10 bản 1903; bản cũ hơn thì cửa sổ xếp sát mép vẫn giữ góc bo.
        if (fullscreen) return
        val big = U.IsZoomed(hwnd)
        if (big != zoomed) zoomed = big
        val now = big || runCatching { Arranged.IsWindowArranged(hwnd) }.getOrDefault(false)
        if (now != flat) flat = now
        if (now) square()
    }

    /**
     * Mỗi lần đổi cỡ, Windows tự cắt hai góc trên của cửa sổ thành góc bo nhỏ kiểu cũ (window region). Bình thường chỗ bị cắt nằm trong
     * lề bóng nên không thấy, còn khi xếp sát mép thì hở ra hai lỗ thủng: bỏ phần cắt đó.
     */
    private fun square() {
        if (squaring || U.GetWindowRgnBox(hwnd, IntArray(4)) == 0) return
        squaring = true // SetWindowRgn lại báo cửa sổ vừa đổi
        U.SetWindowRgn(hwnd, null, true)
        squaring = false
    }

    private fun hit(l: Long): Int {
        val r = rect() ?: return HTCLIENT
        val at = Offset((x(l) - r[0]).toFloat(), (y(l) - r[1]).toFloat())
        val width = (r[2] - r[0]).toFloat()
        val height = (r[3] - r[1]).toFloat()
        // Lúc phóng to, góc cửa sổ nằm ngoài màn hình còn hình vẽ thì bắt đầu từ mép màn hình.
        val shown = if (U.IsZoomed(hwnd) && !fullscreen) workArea()?.let { at - Offset((it[0] - r[0]).toFloat(), (it[1] - r[1]).toFloat()) } ?: at else at
        if (fullscreen) return HTCLIENT
        if (!U.IsZoomed(hwnd)) edgeAt(at, width, height, edge)?.let { return it }
        buttons.entries.firstOrNull { shown in it.value }?.let { return it.key.hit }
        return if (shown in caption && holes.values.none { shown in it }) HTCAPTION.toInt() else HTCLIENT
    }

    private fun button(hit: Long) = FrameButton.entries.firstOrNull { it.hit.toLong() == hit }

    private fun systemMenu(x: Int, y: Int) {
        val menu = U.GetSystemMenu(hwnd, false) ?: return
        val zoomed = U.IsZoomed(hwnd)
        for ((command, on) in listOf(SC_RESTORE to zoomed, SC_MOVE to !zoomed, SC_SIZE to !zoomed, SC_MINIMIZE to true, SC_MAXIMIZE to !zoomed, SC_CLOSE to true))
            U.EnableMenuItem(menu, command.toInt(), if (on) 0 else 1)
        val picked = U.TrackPopupMenu(menu, TPM_RETURNCMD or TPM_RIGHTBUTTON, x, y, 0, hwnd, null)
        if (picked != 0) U.PostMessageW(hwnd, WM_SYSCOMMAND, picked.toLong(), 0)
    }

    private fun rect(): IntArray? = IntArray(4).takeIf { U.GetWindowRect(hwnd, it) }

    private fun workArea() = monitor(20)

    /** Khung của màn hình đang chứa cửa sổ: [at] 4 là cả màn hình, 20 là phần không có thanh tác vụ. */
    private fun monitor(at: Long): IntArray? {
        val info = Memory(40).apply { clear(); setInt(0, 40) }
        if (!U.GetMonitorInfoW(U.MonitorFromWindow(hwnd, 2) ?: return null, info)) return null
        return info.getIntArray(at, 4)
    }

    private fun interface WindowProc : StdCallLibrary.StdCallCallback { fun callback(hwnd: Pointer, msg: Int, w: Long, l: Long): Long }

    @Structure.FieldOrder("size", "flags", "window", "hoverTime")
    internal class TrackMouse(@JvmField var window: Pointer? = null) : Structure() {
        @JvmField var size = 0
        @JvmField var flags = 0x12 // TME_LEAVE, TME_NONCLIENT
        @JvmField var hoverTime = 0
        init { size = size() }
    }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun GetWindowLongPtrW(h: Pointer, index: Int): Pointer?
        fun SetWindowLongPtrW(h: Pointer, index: Int, proc: WindowProc): Pointer?
        fun GetWindowLongW(h: Pointer, index: Int): Int
        fun SetWindowLongW(h: Pointer, index: Int, value: Int): Int
        fun CallWindowProcW(old: Pointer, h: Pointer, msg: Int, w: Long, l: Long): Long
        fun DefWindowProcW(h: Pointer, msg: Int, w: Long, l: Long): Long
        fun PostMessageW(h: Pointer, msg: Int, w: Long, l: Long): Boolean
        fun SetWindowPos(h: Pointer, after: Pointer?, x: Int, y: Int, w: Int, c: Int, flags: Int): Boolean
        fun GetWindowRect(h: Pointer, rect: IntArray): Boolean
        fun GetWindowPlacement(h: Pointer, place: Pointer): Boolean
        fun SetWindowPlacement(h: Pointer, place: Pointer): Boolean
        fun IsZoomed(h: Pointer): Boolean
        fun SetTimer(h: Pointer, id: Long, ms: Int, proc: Pointer?): Pointer?
        fun KillTimer(h: Pointer, id: Long): Boolean
        fun IsIconic(h: Pointer): Boolean
        fun GetWindowRgnBox(h: Pointer, box: IntArray): Int
        fun SetWindowRgn(h: Pointer, region: Pointer?, redraw: Boolean): Int
        fun MonitorFromWindow(h: Pointer, flags: Int): Pointer?
        fun GetMonitorInfoW(monitor: Pointer, info: Pointer): Boolean
        fun TrackMouseEvent(track: TrackMouse): Boolean
        fun GetSystemMenu(h: Pointer, revert: Boolean): Pointer?
        fun EnableMenuItem(menu: Pointer, item: Int, flags: Int): Int
        fun TrackPopupMenu(menu: Pointer, flags: Int, x: Int, y: Int, zero: Int, h: Pointer, rect: Pointer?): Int
    }

    @Suppress("FunctionName")
    private interface User32New : StdCallLibrary { fun IsWindowArranged(h: Pointer): Boolean }

    companion object {
        private val U by lazy { Native.load("user32", User32::class.java) as User32 }
        private val Arranged by lazy { Native.load("user32", User32New::class.java) as User32New }

        /**
         * Gọi trước khi cửa sổ hiện. Trả null (giữ cửa sổ không khung như Compose tạo ra) khi không phải Windows hoặc có hàm bị từ chối.
         */
        fun install(window: ComposeWindow): WindowFrame? {
            if (!System.getProperty("os.name").startsWith("Windows")) return null
            return runCatching {
                if (!window.isDisplayable) window.addNotify()
                val hwnd = Native.getWindowPointer(window)
                val frame = WindowFrame(hwnd)
                frame.subclass(hwnd, frame::onFrame)
                // Các cờ này cho Windows biết cửa sổ kéo giãn, xếp sát mép, thu nhỏ có hiệu ứng như cửa sổ thường.
                U.SetWindowLongW(hwnd, GWL_STYLE, U.GetWindowLongW(hwnd, GWL_STYLE) and WS_POPUP.inv() or FRAMED)
                // Vùng vẽ của Compose phủ kín cửa sổ: chỗ nào là tiêu đề hay mép thì nó nhường cho cửa sổ trả lời.
                canvases(window).forEach { canvas ->
                    frame.subclass(Native.getComponentPointer(canvas)) { _, msg, _, l -> if (msg == WM_NCHITTEST && frame.hit(l) != HTCLIENT) HTTRANSPARENT else null }
                }
                Windows.noSystemFrame(hwnd)
                U.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FRAMECHANGED)
                frame
            }.onFailure { System.err.println("Không dựng được khung cửa sổ: $it") }.getOrNull()
        }

        private fun canvases(c: Component): List<Canvas> = if (c is Canvas) listOf(c) else (c as? Container)?.components?.flatMap(::canvases).orEmpty()

        private fun x(l: Long) = l.toInt().toShort().toInt()
        private fun y(l: Long) = (l.toInt() shr 16).toShort().toInt()

        /** Mép kéo giãn ở điểm [at]; góc rộng gấp đôi mép cho dễ trúng. */
        internal fun edgeAt(at: Offset, width: Float, height: Float, edge: Float): Int? {
            if (edge <= 0) return null
            val onEdge = at.x < edge || at.y < edge || at.x >= width - edge || at.y >= height - edge
            if (!onEdge) return null
            val corner = edge * 2
            val left = at.x < corner
            val right = at.x >= width - corner
            val top = at.y < corner
            val bottom = at.y >= height - corner
            return when {
                top && left -> 13
                top && right -> 14
                bottom && left -> 16
                bottom && right -> 17
                at.x < edge -> 10
                at.x >= width - edge -> 11
                at.y < edge -> 12
                else -> 15
            }
        }

        private const val GWLP_WNDPROC = -4
        private const val GWL_STYLE = -16
        private const val WS_POPUP = 0x80000000.toInt()
        private const val WS_CAPTION = 0x00C00000
        private const val WS_SYSMENU = 0x00080000
        private const val WS_THICKFRAME = 0x00040000
        private const val WS_MINIMIZEBOX = 0x00020000
        private const val WS_MAXIMIZEBOX = 0x00010000
        private const val FRAMED = WS_CAPTION or WS_THICKFRAME or WS_MINIMIZEBOX or WS_MAXIMIZEBOX or WS_SYSMENU
        private const val WM_FULLSCREEN = 0x8000 + 0x4D // WM_APP, riêng của Monika
        private const val SWP_FRAMECHANGED = 0x0001 or 0x0002 or 0x0004 or 0x0010 or 0x0020
        private const val WM_WINDOWPOSCHANGED = 0x0047
        private const val WM_NCCALCSIZE = 0x0083
        private const val WM_NCHITTEST = 0x0084
        private const val WM_NCPAINT = 0x0085
        private const val WM_NCACTIVATE = 0x0086
        private const val WM_NCMOUSEMOVE = 0x00A0
        private const val WM_NCLBUTTONDOWN = 0x00A1
        private const val WM_NCLBUTTONUP = 0x00A2
        private const val WM_NCLBUTTONDBLCLK = 0x00A3
        private const val WM_NCRBUTTONUP = 0x00A5
        private const val WM_NCMOUSELEAVE = 0x02A2
        private const val WM_SYSCOMMAND = 0x0112
        private const val WM_TIMER = 0x0113
        private const val SETTLED = 0x4D4FL // mã đồng hồ riêng của Monika
        private const val HTTRANSPARENT = -1L
        private const val HTCLIENT = 1
        private const val HTCAPTION = 2L
        private const val SC_SIZE = 0xF000L
        private const val SC_MOVE = 0xF010L
        private const val SC_MINIMIZE = 0xF020L
        private const val SC_MAXIMIZE = 0xF030L
        private const val SC_CLOSE = 0xF060L
        private const val SC_KEYMENU = 0xF100L
        private const val SC_RESTORE = 0xF120L
        private const val TPM_RIGHTBUTTON = 0x0002
        private const val TPM_RETURNCMD = 0x0100
    }
}
