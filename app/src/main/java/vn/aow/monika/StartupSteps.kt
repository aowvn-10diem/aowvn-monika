package vn.aow.monika

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CancellationException
import vn.aow.monika.diag.Diagnostics

/**
 * Bước khởi động KHÔNG thiết yếu (#739 #753, nhóm crash mở app ở `app:MonikaApp`).
 *
 * Một bước như tạo kênh thông báo, đặt lịch WorkManager, dọn bộ nhớ, quét thư viện… lỗi thì app vẫn phải mở được:
 * lỗi được ghi thành báo cáo `op-fail` (thao tác [OP], bước = tên bước) qua [Diagnostics.opFail] — có vệt sự kiện,
 * chống spam 10 phút và gửi ngầm theo công tắc người chơi — rồi khởi động chạy tiếp.
 *
 * Bắt [Exception] và [LinkageError] (thiếu lớp/thư viện, khởi tạo tĩnh lỗi: thành phần phụ không nạp được trên máy
 * này — bỏ bước là an toàn). Lỗi máy ảo (`OutOfMemoryError`, `StackOverflowError`…) và các `Error` khác vẫn ném ra để
 * `CrashReporter` ghi như crash thật, vì nuốt chúng sẽ để app chạy ở trạng thái hỏng. Hủy coroutine được ném lại nguyên vẹn.
 *
 * Bước THIẾT YẾU (`CrashReporter.install`, `AppGraph.init`, khởi tạo J2ME) không đi qua đây — xem `MonikaApp`.
 */
object StartupSteps {
    /** Tên thao tác trong báo cáo: `component = "op:khoi-dong"`. */
    const val OP = "khoi-dong"

    const val DIAG_PROCESS = "chan-doan-tien-trinh"
    const val MIDLET_DIAG = "chan-doan-midlet"
    const val CHANNELS = "kenh-thong-bao"
    const val LIBRARY_SCAN = "quet-thu-vien"
    const val GHEP_OFFER = "goi-y-viet-hoa"
    const val FEED_SCHEDULE = "lich-bai-moi"
    const val CACHE_CLEAN = "lich-don-cache"
    const val STORAGE_CLEAN = "don-bo-nho"
    const val CORE_PREFETCH = "tai-san-loi"
    const val CONFIG_REFRESH = "lam-moi-cau-hinh"

    /**
     * #739: tiến trình chạy game (`:game` libretro/Ren'Py…, `:midlet` game Java) chỉ cần đồ thị thành phần; quét thư viện,
     * gợi ý Việt hóa, đặt lịch… ở đó chỉ tốn CPU và RAM của game. Tên tiến trình rỗng (API < 28) = tiến trình chính.
     */
    fun isGameProcess(processName: String): Boolean = processName.endsWith(":game") || processName.endsWith(":midlet")

    /**
     * #739 (Android tắt app vì dùng quá nhiều tài nguyên, bước cuối `app-start`): khi WorkManager hay một broadcast
     * đánh thức tiến trình ở nền thì không có màn nào mở, việc nặng lúc khởi động (quét thư viện, dọn bộ nhớ, gọi mạng
     * làm nóng hồ sơ) chạy ở nền là phí CPU và lượt gọi Worker. Hàm này chạy [block] đúng một lần, ngay khi activity
     * đầu tiên của tiến trình được tạo (người chơi mở app), trên luồng chính; [block] tự đẩy việc nặng sang luồng nền.
     */
    fun onFirstActivity(app: Application, block: () -> Unit) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                app.unregisterActivityLifecycleCallbacks(this)
                block()
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Chạy [block]; trả `true` nếu xong, `false` nếu lỗi (đã ghi báo cáo). */
    fun run(c: Context, name: String, block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diagnostics.opFail(c, OP, name, e)
            false
        } catch (e: LinkageError) {
            Diagnostics.opFail(c, OP, name, e)
            false
        }

    /** Bản `suspend` của [run] cho bước chạy trong coroutine (vd. làm mới cấu hình). */
    suspend fun runSuspend(c: Context, name: String, block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diagnostics.opFail(c, OP, name, e)
            false
        } catch (e: LinkageError) {
            Diagnostics.opFail(c, OP, name, e)
            false
        }
}
