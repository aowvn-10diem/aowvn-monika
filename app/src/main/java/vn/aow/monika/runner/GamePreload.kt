package vn.aow.monika.runner

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vn.aow.monika.AppGraph
import vn.aow.monika.library.Game
import java.io.File
import java.io.FileInputStream

/**
 * Tải trước game (Cài đặt → Hiệu năng giả lập → Tải trước game). Gọi khi sắp chơi (vd. mở Thư viện có sẵn game "Tiếp tục chơi"):
 *  1. Đọc sẵn phần đầu file game để hệ điều hành giữ trong bộ nhớ đệm → lần nạp đầu không phải chờ đọc đĩa (game to: ISO/CSO).
 *  2. Dựng sẵn tiến trình ":game" và nạp thư viện native LibretroDroid → bấm Chơi là vào thẳng, khỏi khởi động tiến trình.
 * Chỉ làm ở nền, lỗi gì cũng bỏ qua (chơi vẫn bình thường). Chưa đo trên máy thật; máy ảo đo bằng scripts/do-mo-game.py.
 */
object GamePreload {
    /** Đọc sẵn tối đa từng này đầu file (game lớn hơn thì phần còn lại đọc khi chơi như cũ). */
    const val MAX_READAHEAD = 64L * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastKey: String? = null
    @Volatile private var lastAt = 0L

    /** Chờ app dựng xong màn đầu, hoặc tiến trình của game vừa thoát tắt hẳn, rồi mới dựng sẵn tiến trình mới. */
    private const val IDLE_MS = 1_500L
    /** Máy "3 GB" báo khoảng 2,7 tới 2,9 GiB. */
    private const val WARM_MIN_RAM = 2_600L * 1024 * 1024
    private const val JAVA_RECENT_MS = 7 * 24 * 3600_000L

    /**
     * Thoát game là tiến trình ":game" bị tắt để nhả sạch RAM của lõi, nên lần mở sau phải dựng lại từ đầu (chậm nhất trong các chặng).
     * Dựng sẵn một tiến trình trống mỗi khi người chơi ở trong app; máy thiếu RAM thì Android tự thu hồi nó trước tiên.
     */
    fun install(app: Application) {
        val handler = Handler(Looper.getMainLooper())
        val start = Runnable {
            // diag: bỏ qua lỗi dựng sẵn — app vừa ra nền thì Android không cho; bấm Chơi vẫn vào được như thường
            if (AppGraph.prefs.preloadGame && !running(app, ":game")) runCatching { app.startService(Intent(app, GameWarmService::class.java)) }
            // diag: bỏ qua lỗi dựng sẵn cho game Java, lý do như trên
            if (AppGraph.prefs.preloadGame && playsJava(app) && !running(app, ":midlet")) runCatching { app.startService(Intent(app, JavaWarmService::class.java)) }
        }
        // Nạp sẵn Ruffle tốn CPU hơn, nên chờ app đứng yên lâu hơn.
        val flash = Runnable { if (AppGraph.prefs.preloadGame && FlashWarmup.wanted(app)) FlashWarmup.prepare(app) }
        app.registerActivityLifecycleCallbacks(object : ActivityEvents {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is WebGameActivity) {
                    handler.removeCallbacks(flash)
                    handler.postDelayed(flash, IDLE_MS * 2)
                }
                handler.removeCallbacks(start)
                handler.postDelayed(start, IDLE_MS)
                handler.postDelayed(start, IDLE_MS * 2) // game cũ tắt chậm thì lượt đầu gặp tiến trình sắp chết
            }
            override fun onActivityPaused(activity: Activity) {
                handler.removeCallbacks(start)
                handler.removeCallbacks(flash)
            }
        })
    }

    private fun running(app: Context, process: String): Boolean =
        app.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().any { it.processName.endsWith(process) }

    /** Game Java chạy ở tiến trình riêng; chỉ dựng sẵn cho người vừa chơi game Java trong tuần, trên máy còn RAM. */
    private fun playsJava(app: Context): Boolean =
        System.currentTimeMillis() - ru.playsoftware.j2meloader.MonikaReady.lastPlayed(app) < JAVA_RECENT_MS && hasRoom(app)

    /** Máy còn đủ RAM để giữ sẵn phần làm nóng. Máy ít RAM thì để dành cho game. */
    internal fun hasRoom(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return hasRoom(memory.totalMem, memory.lowMemory, manager.isLowRamDevice)
    }

    internal fun hasRoom(totalMem: Long, lowMemory: Boolean, lowRamDevice: Boolean): Boolean =
        !lowRamDevice && !lowMemory && totalMem >= WARM_MIN_RAM

    /**
     * Gọi khi tiến trình ":game" vừa có. Làm sẵn ở luồng nền việc mọi game đều cần: đọc cấu hình, nạp thư viện giả lập.
     * Tiến trình có thể nằm chờ lâu, nên mỗi lần mở màn chơi đọc lại thiết lập và cấu hình nếu app vừa đổi.
     */
    fun primeGameProcess(app: Application) {
        Thread({
            // diag: bỏ qua lỗi làm nóng — màn chơi tự nạp lại và báo lỗi thật nếu có
            runCatching { AppGraph.config.current }
            runCatching { // diag: bỏ qua lỗi làm nóng, lý do như trên
                // Khởi tạo lớp → System.loadLibrary("libretrodroid") chạy sẵn ở đây thay vì lúc vào game.
                Class.forName("com.swordfish.libretrodroid.LibretroDroid")
                Class.forName("com.swordfish.libretrodroid.GLRetroView")
            }
        }, "monika-prime").start()
        app.registerActivityLifecycleCallbacks(object : ActivityEvents {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                gameOpened = true
                overlayWarmup?.finish("cut")
                AppGraph.prefs.reread()
                AppGraph.config.rereadIfChanged()
            }
        })
    }

    /** Trong tiến trình ":game": đã có màn chơi mở ra. */
    var gameOpened = false
        private set
    private var overlayWarmup: OverlayWarmup? = null

    private const val CORE_MARKS = "monika_core_cuoi"

    fun rememberCore(context: Context, core: File) =
        context.getSharedPreferences(CORE_MARKS, Context.MODE_PRIVATE).edit().putString("path", core.absolutePath).apply()

    /** Người chơi thường mở lại đúng hệ vừa chơi: đưa sẵn lõi đó vào bộ nhớ. Mở hệ khác thì lõi này được bỏ ra. */
    internal fun warmCore(context: Context) {
        val core = context.getSharedPreferences(CORE_MARKS, Context.MODE_PRIVATE).getString("path", null)?.let(::File) ?: return
        // diag: bỏ qua lỗi nạp trước — màn chơi tự nạp lại và báo lỗi thật nếu có
        if (core.isFile) Thread({ runCatching { com.swordfish.libretrodroid.LibretroDroid.preloadCore(core.path) } }, "monika-prime").start()
    }

    internal fun warmOverlay(context: Context, done: () -> Unit) {
        overlayWarmup = OverlayWarmup(context.applicationContext) { overlayWarmup = null; done() }.also { it.start() }
    }

    /** Chỉ cần ghi đè đúng sự kiện mình dùng. */
    private interface ActivityEvents : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Hệ chạy bằng lõi libretro mới cần tải trước (J2ME/web/APK có trình chạy riêng). */
    fun applies(game: Game) = game.system?.runner == "libretro" && game.entry?.isFile == true

    fun warm(context: Context, game: Game) {
        if (!AppGraph.prefs.preloadGame || !applies(game)) return
        val now = System.currentTimeMillis()
        // Cùng 1 game trong 2 phút thì không làm lại.
        if (lastKey == game.key && now - lastAt < 120_000) return
        lastKey = game.key; lastAt = now
        val entry = game.entry ?: return
        val app = context.applicationContext
        scope.launch {
            runCatching { readahead(entry) }
            // Đang ở nền thì Android không cho khởi động service → bỏ qua, không sao.
            runCatching { app.startService(Intent(app, GameWarmService::class.java)) }
        }
    }

    /** Đọc (và bỏ) phần đầu file để hệ điều hành giữ nó trong bộ nhớ đệm. Trả số byte đã đọc. Chạy ở luồng nền. */
    fun readahead(file: File, max: Long = MAX_READAHEAD): Long {
        if (!file.isFile) return 0
        val limit = minOf(file.length(), max)
        if (limit <= 0) return 0
        val buf = ByteArray(1 shl 20)
        var total = 0L
        FileInputStream(file).use { input ->
            while (total < limit) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), limit - total).toInt())
                if (n < 0) break
                total += n
            }
        }
        return total
    }
}

/** Chạy trong tiến trình ":game": dựng sẵn tiến trình, vẽ thử lớp phím ảo rồi tự tắt (tiến trình vẫn còn trong bộ nhớ đệm). */
class GameWarmService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // `MonikaApp` đã gọi [GamePreload.primeGameProcess] khi dựng tiến trình này.
        // Máy ít RAM hoặc đang có màn chơi thì không vẽ thử. Dịch vụ còn chạy tới khi vẽ xong để Android không đóng băng tiến trình giữa chừng.
        if (ran || GamePreload.gameOpened || !GamePreload.hasRoom(this)) stopSelf(startId)
        else {
            GamePreload.warmCore(this)
            GamePreload.warmOverlay(this) { stopSelf() }
        }
        ran = true
        return START_NOT_STICKY
    }

    companion object {
        /** Tiến trình này được dựng sẵn từ trước, không phải dựng vội lúc bấm Chơi (chỉ để đọc số đo). */
        @Volatile var ran = false
            private set
    }
}

/** Chạy trong tiến trình ":midlet": nạp sẵn các lớp của màn chơi game Java rồi tự tắt. */
class JavaWarmService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Thread({
            // diag: bỏ qua lỗi làm nóng — màn chơi Java tự nạp lại và báo lỗi thật nếu có
            runCatching { ru.playsoftware.j2meloader.MonikaReady.warm(this) }
            stopSelf(startId)
        }, "monika-prime").start()
        return START_NOT_STICKY
    }
}
