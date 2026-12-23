package vn.aow.monika.library

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo

/**
 * V212: bản Play không khai quyền và loại dịch vụ nền dataSync, nên worker không được vào chế độ nền trước
 * (Android 14 trở lên sẽ văng). Worker chạy như việc thường của WorkManager và tự dọn thông báo tiến độ.
 */
internal object WorkerForeground {
    fun info(id: Int, notification: Notification): ForegroundInfo = ForegroundInfo(id, notification)

    suspend fun enter(worker: CoroutineWorker, info: ForegroundInfo) = Unit

    fun clear(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }
}
