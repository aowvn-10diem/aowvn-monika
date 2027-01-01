package vn.aow.monika.library

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import vn.aow.monika.AppGraph
import vn.aow.monika.notify.Notifier
import vn.aow.monika.ui.MainActivity
import java.io.File

/**
 * Giải nén game vừa tải xong ở chạy nền (game PSP/PC có thể nặng vài GB, mất vài phút).
 * Chạy bằng WorkManager nên không bị hệ thống ngắt giữa chừng như khi chạy trong BroadcastReceiver.
 */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val file = File(inputData.getString(KEY_FILE) ?: return Result.failure())
        if (!file.exists()) return Result.failure()
        // Android 12+ có thể không cho chạy dịch vụ nền từ lúc này; khi đó vẫn giải nén bình thường.
        runCatching { WorkerForeground.enter(this, getForegroundInfo()) } // diag: bỏ qua không vào được dịch vụ nền thì vẫn giải nén bình thường

        // Cập nhật % trên thông báo đang chạy.
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        val meta = GameMeta.fromJson(inputData.getString(KEY_META))
        // Ô "Đang giải nén xx%" của đúng game này trong Thư viện.
        val taskId = "import:${file.path}"
        GameTasks.put(GameTask(taskId, meta?.title?.ifBlank { null } ?: file.nameWithoutExtension, meta?.cover, "Đang giải nén", null))
        val progress = ExtractProgress { p ->
            GameTasks.progress(taskId, p)
            // Cùng ID với thông báo foreground → hệ thống thay nội dung, không tạo thông báo mới.
            runCatching { nm.notify(NOTIFICATION_ID, Notifier.progress(applicationContext, "Đang giải nén", file.name, p)) }
        }
        val result = try {
            Importer.importFile(applicationContext, file, deleteSource = true, AppGraph.config.current.archivePasswords, progress)
        // diag: bỏ qua — Importer đã lập báo cáo op-fail; ở đây chỉ báo cho người chơi (trước đây hỏng ở bước này là im lặng).
        } catch (e: java.io.IOException) {
            Notifier.downloadDone(
                applicationContext, "Chưa thêm được game: ${meta?.title?.ifBlank { null } ?: file.nameWithoutExtension}",
                vn.aow.monika.ui.UserErrorText.of(e, vn.aow.monika.ui.UserErrorText.Action.ADD_GAME),
                Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_LIBRARY, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            return Result.failure()
        } finally {
            GameTasks.remove(taskId)
            WorkerForeground.clear(applicationContext, NOTIFICATION_ID)
        }
        meta?.let { m ->
            GameMeta.write(result.dir, m)
            // Tải lại game từng bị dọn → bỏ ô "Đã dọn" cũ của cùng bài viết.
            if (m.postId != null) GameStorage.games(applicationContext).listFiles().orEmpty()
                .filter { it != result.dir && GameMeta.read(it)?.postId == m.postId && it.listFiles().orEmpty().all { f -> f.name == ".monika.json" } }
                .forEach { it.deleteRecursively() }
        }
        // Game mới tải có thể làm vượt giới hạn bộ đệm → dọn game cũ, không đụng game vừa tải.
        if (!result.pending) runCatching { StorageCleaner.clean(applicationContext, protect = result.dir) }
        val name = meta?.title?.ifBlank { null } ?: result.dir.name
        val open = Intent(applicationContext, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_LIBRARY, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (result.pending) {
            Notifier.downloadDone(applicationContext, "Đang chờ phần tiếp theo: $name", result.error.orEmpty(), open)
        } else if (result.error == null) {
            Notifier.downloadDone(applicationContext, "Đã tải xong: $name", "Bấm để mở thư viện và chơi", open)
        } else {
            Notifier.downloadDone(applicationContext, "Chưa giải nén được: $name", result.extractFailureText("Vào Thư viện → Giải nén để thử lại."), open)
        }
        // Báo xong RỒI mới tải sẵn lõi (worker riêng, có thông báo riêng) → giải nén không bao giờ bị kẹt vì mạng tải lõi.
        if (!result.pending && result.error == null) runCatching {
            CorePrefetchWorker.enqueue(applicationContext, vn.aow.monika.ui.screens.coreIdsOf(AppGraph.library.list().filter { it.dir == result.dir }))
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(inputData.getString(KEY_FILE)?.let { File(it).name }.orEmpty(), null)

    private fun foregroundInfo(name: String, percent: Int?): ForegroundInfo {
        val notification = Notifier.progress(applicationContext, "Đang giải nén", name, percent)
        return WorkerForeground.info(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val KEY_FILE = "file"
        private const val KEY_META = "meta"
        private const val NOTIFICATION_ID = 4201

        /** Một tệp tải về chỉ có đúng một lượt giải nén tại một thời điểm. */
        internal fun workName(file: File) = "import:${file.absolutePath}"

        /**
         * #775: tệp tải xong được xếp giải nén tự động, và bấm vào lượt tải đó ở mục Tải xuống lại xếp thêm lượt nữa.
         * Hai lượt chạy song song trên cùng tệp: lượt xong trước xoá (hoặc dời) file nén, lượt kia mở không thấy.
         * `KEEP`: đang có lượt cho tệp này thì bỏ qua lượt mới.
         */
        fun enqueue(context: Context, file: File, metaJson: String? = null) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(file), ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ImportWorker>()
                    .setInputData(workDataOf(KEY_FILE to file.absolutePath, KEY_META to metaJson)).build()
            )
        }
    }
}
