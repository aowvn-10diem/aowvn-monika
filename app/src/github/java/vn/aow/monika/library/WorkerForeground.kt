package vn.aow.monika.library

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo

/** Bản GitHub: worker chạy lâu nâng lên dịch vụ nền dataSync (khai trong manifest bản này). */
internal object WorkerForeground {
    fun info(id: Int, notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id, notification)

    suspend fun enter(worker: CoroutineWorker, info: ForegroundInfo) = worker.setForeground(info)

    /** Thông báo của dịch vụ nền tự biến mất khi worker xong. */
    fun clear(context: Context, id: Int) = Unit
}
