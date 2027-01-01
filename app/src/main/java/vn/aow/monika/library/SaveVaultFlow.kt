package vn.aow.monika.library

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import vn.aow.monika.diag.Diagnostics
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kết quả xuất: số mục trong tệp và những loại save **không** vào được tệp. */
data class VaultExport(val files: Int, val missing: List<String>)

/** Kết quả nhập: số mục đã ghi, bản sao lưu save cũ và những loại chưa nhập được. */
data class VaultImport(val files: Int, val backup: File, val missing: List<String>)

/** Nhập dở dang: save có thể đã đổi một phần; [backup] giữ nguyên save trước khi nhập. */
class SaveImportFailedException(val backup: File, cause: Throwable) : IOException("nhập save dở dang", cause)

/** Nút "Xuất save" / "Nhập save" ở Cài đặt. */
object SaveVaultFlow {
    const val WEB_LABEL = "save game web (HTML5/Flash)"
    const val JAVA_LABEL = "save game Java"
    private const val COMPONENT = "save"

    /** Loại save không nằm trong tệp .zip; hiện **trước** khi người chơi bấm xuất. */
    const val NOT_INCLUDED = "Chưa gồm: save của game RPG Maker XP/VX/Ace và Kirikiri (nằm trong thư mục game)."

    /** Thư mục RMS của J2ME Loader; null = app chưa đọc được nên tệp xuất/nhập sẽ thiếu save Java. */
    fun javaData(context: Context): File? = runCatching {
        val dir = File(ru.playsoftware.j2meloader.config.Config.getDataDir())
        val shared = dir.path.startsWith(Environment.getExternalStorageDirectory().path + File.separator)
        // Thư mục riêng của app cũng nằm trên bộ nhớ chung nhưng đọc ghi không cần quyền.
        val own = context.getExternalFilesDir(null)?.let { dir.path.startsWith(it.path + File.separator) } == true
        dir.takeIf { !shared || own || canUseSharedStorage(context) }
    }.onFailure { Diagnostics.recordHandled(context, COMPONENT, "tìm thư mục save Java", it) }.getOrNull()

    /**
     * Thiếu quyền thì đọc ra danh sách thiếu (Android 11+) hoặc rỗng và không ghi được (Android 10 trở xuống)
     * mà không báo lỗi rõ, nên coi như không có thư mục save Java.
     */
    private fun canUseSharedStorage(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    suspend fun export(context: Context, out: Uri, javaData: File?, web: WebSaveStore): VaultExport = withContext(Dispatchers.IO) {
        val missing = mutableListOf<String>()
        if (javaData == null) missing += JAVA_LABEL
        val dump = File.createTempFile("web-save-", ".jsonl", context.cacheDir)
        try {
            val hasWeb = attempt(context, "đọc save game web") { web.dump(dump) }
            if (!hasWeb) missing += WEB_LABEL
            // "wt": chọn đè lên tệp cũ dài hơn mà không cắt thì đuôi tệp cũ còn lại, zip hỏng.
            val count = (context.contentResolver.openOutputStream(out, "wt") ?: throw IOException("không mở được tệp để ghi"))
                .use { SaveVault.write(context, it, javaData, dump.takeIf { hasWeb }) }
            VaultExport(count, missing)
        } finally {
            dump.delete()
        }
    }

    /**
     * Nhập: giải tệp ra chỗ tạm, sao lưu toàn bộ save đang có (A54), rồi mới ghi đè. Sao lưu lỗi thì dừng,
     * không đổi gì. Ném khi tệp không có save nào, hoặc đang có game mở: game đang chạy (kể cả ở nền) giữ save trong bộ
     * nhớ và ghi lại lúc thoát, đè mất save vừa nhập.
     */
    suspend fun import(context: Context, src: Uri, javaData: File?, web: WebSaveStore): VaultImport = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "save-import-${System.nanoTime()}")
        val dump = File(work, "current-web.jsonl")
        try {
            val staged = (context.contentResolver.openInputStream(src) ?: throw IOException("không mở được tệp"))
                .use { SaveVault.stage(it, File(work, "new")) }
            if (staged.names.isEmpty()) throw IOException("tệp không có save")
            if (staged.hasJava) requireJavaStopped(context)

            // Đã bắt đầu ghi đè thì làm cho xong: rời màn Cài đặt giữa chừng không được để save game web nửa cũ nửa mới.
            GameSaveGate.acquire(context.filesDir).use {
                withContext(NonCancellable) { restore(context, staged, javaData, web, dump) }
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private suspend fun restore(context: Context, staged: SaveVault.Staged, javaData: File?, web: WebSaveStore, dump: File): VaultImport {
        val missing = mutableListOf<String>()
        if (staged.hasJava && javaData == null) missing += JAVA_LABEL
        var restoreWeb = staged.web
        // Không sao lưu được dữ liệu web đang có thì không ghi đè nó.
        if (restoreWeb != null && !attempt(context, "sao lưu save game web") { web.dump(dump) }) {
            missing += WEB_LABEL
            restoreWeb = null
        }
        val backup = backup(context, javaData, dump.takeIf { restoreWeb != null })
        try {
            var count = SaveVault.restoreFiles(context, staged, javaData)
            restoreWeb?.let { file ->
                if (attempt(context, "nhập save game web") { web.restore(file) }) count++ else missing += WEB_LABEL
            }
            return VaultImport(count, backup, missing)
        } catch (e: CancellationException) {
            throw e
        // diag: bỏ qua — ném tiếp kèm bản sao lưu, nơi gọi ghi báo cáo và cho gửi bản sao lưu.
        } catch (e: Exception) {
            throw SaveImportFailedException(backup, e)
        }
    }

    private fun backup(context: Context, javaData: File?, web: File?): File {
        val dir = File(context.filesDir, GameSaveBackup.DIR)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("chưa tạo được thư mục sao lưu")
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val target = GameSaveBackup.createUniqueBackupFile(context, dir, "truoc-khi-nhap-$stamp")
        var complete = false
        try {
            target.outputStream().use { SaveVault.write(context, it, javaData, web) }
            complete = true
        } finally {
            if (!complete) target.delete()
        }
        return target
    }

    private fun requireJavaStopped(context: Context) {
        val running = context.getSystemService(ActivityManager::class.java).runningAppProcesses
        if (running == null || running.any { it.processName == context.packageName + ":midlet" }) {
            throw SaveTransferException("Hãy thoát hẳn game Java rồi nhập lại.")
        }
    }

    /** Phần game web hỏng không được làm mất phần còn lại: ghi báo cáo, trả false. */
    private suspend fun attempt(context: Context, what: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        Diagnostics.recordHandled(context, COMPONENT, "$what: quá hạn", e)
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Diagnostics.recordHandled(context, COMPONENT, what, e)
        false
    }
}
