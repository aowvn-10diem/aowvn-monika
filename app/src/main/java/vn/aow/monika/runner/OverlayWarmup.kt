package vn.aow.monika.runner

import android.app.Presentation
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import vn.aow.monika.ui.theme.MonikaTheme

/**
 * Vẽ thử lớp phím ảo một lần trong tiến trình ":game" đang chờ sẵn, trên một màn hình ảo không ai thấy.
 * Lần đầu Compose chạy trong một tiến trình phải nạp vài nghìn lớp và dịch mã nóng: trên máy ảo Android 14 mất 1,1 tới 1,9 giây,
 * dài hơn mọi chặng khác cộng lại, và làm chậm cả luồng đang nạp game. Vẽ thử trước thì lúc bấm Chơi phần này đã xong.
 */
internal class OverlayWarmup(private val context: Context, private val onDone: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val owner = Owner()
    private var padShown by mutableStateOf(false)
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var window: Presentation? = null
    private var closed = false
    private var started = android.os.SystemClock.uptimeMillis()

    /** Gọi ở luồng giao diện. Lỗi gì cũng chỉ bỏ qua: màn chơi tự dựng phím như thường. */
    fun start() {
        val marks = context.getSharedPreferences(MARKS, Context.MODE_PRIVATE)
        val failures = marks.getInt(PENDING, 0)
        if (failures >= MAX_FAILURES) return close("bỏ sau $failures lần hỏng")
        started = android.os.SystemClock.uptimeMillis()
        // Ghi trước, xóa khi xong: máy nào vẽ thử mà làm sập tiến trình thì sau hai lần không thử nữa.
        marks.edit().putInt(PENDING, failures + 1).commit()
        runCatching { show() }.onFailure { // diag: bỏ qua lỗi vẽ thử — chỉ mất phần làm nóng, màn chơi không phụ thuộc
            finish(it.javaClass.simpleName)
        }
    }

    private fun show() {
        val dm = context.resources.displayMetrics
        // Nửa độ phân giải, cùng số dp: bố cục y như thật mà bộ nhớ ảnh chỉ bằng một phần tư.
        val w = minOf(dm.widthPixels, dm.heightPixels) / 2
        val h = maxOf(dm.widthPixels, dm.heightPixels) / 2
        val images = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).also { reader = it }
        images.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
        val screen = context.getSystemService(DisplayManager::class.java)
            .createVirtualDisplay("monika-warmup", w, h, dm.densityDpi / 2, images.surface, 0).also { display = it }
        owner.resume()
        window = Presentation(context, screen.display).apply {
            val content = overlay(context, owner) { padShown }
            setContentView(content)
            window!!.decorView.let(owner::attach)
            show()
            content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    main.postDelayed({ padShown = true }, STEP_MS) // giống lúc chơi: phím hiện sau khung hình đầu của game
                    main.postDelayed({ finish("drawn") }, STEP_MS * 4)
                    return true
                }
            })
        }
        main.postDelayed({ finish("timeout") }, GIVE_UP_MS)
    }

    /** Còn sống tới đây nghĩa là vẽ thử không làm sập tiến trình: xóa dấu. Cũng gọi khi màn chơi thật mở ra giữa chừng. */
    fun finish(result: String) {
        if (closed) return
        context.getSharedPreferences(MARKS, Context.MODE_PRIVATE).edit().putInt(PENDING, 0).apply()
        close(result)
    }

    private fun close(result: String) {
        if (closed) return
        closed = true
        lastResult = "$result ${android.os.SystemClock.uptimeMillis() - started}ms"
        main.removeCallbacksAndMessages(null)
        runCatching { window?.dismiss() } // diag: bỏ qua lỗi đóng cửa sổ thử, tiến trình sắp dùng cho game
        owner.destroy()
        display?.release()
        reader?.close()
        onDone()
    }

    /** Ba vai mà Compose cần ở cửa sổ không thuộc Activity nào. */
    internal class Owner : SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry
        override val onBackPressedDispatcher = OnBackPressedDispatcher()

        fun attach(view: View) {
            view.setViewTreeLifecycleOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setViewTreeOnBackPressedDispatcherOwner(this)
        }

        fun resume() {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            if (registry.currentState != Lifecycle.State.INITIALIZED) registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    companion object {
        /** Vẽ thử xong thế nào và mất bao lâu, ghi kèm mốc "pad-ready" để đọc số đo. */
        @Volatile var lastResult = "none"
            private set
        private const val MARKS = "monika_warmup"
        private const val PENDING = "pending"
        private const val MAX_FAILURES = 2
        private const val STEP_MS = 100L
        private const val GIVE_UP_MS = 6_000L

        /** Cùng lớp phím với màn chơi, không nối vào game nào. */
        internal fun overlay(context: Context, owner: Owner, padShown: () -> Boolean): ComposeView = ComposeView(context).apply {
            owner.attach(this)
            val state = InGameState()
            setContent {
                MonikaTheme {
                    InGameOverlay(
                        state = state, system = "", title = "", layout = PadLayout.GBA, showPad = padShown(),
                        send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                        padButtonFades = true, screenEditable = true,
                    )
                }
            }
        }
    }
}
