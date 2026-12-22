package vn.aow.monika

import android.content.Context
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
