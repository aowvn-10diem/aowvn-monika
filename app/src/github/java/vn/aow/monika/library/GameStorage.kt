package vn.aow.monika.library

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Game lưu ở Download/AowVN Monika/ để app ngoài (Kirikiroid2, JoiPlay...) đọc được
 * và game không mất khi gỡ app. Không ghi được thì lùi về thư mục riêng của app.
 */
object GameStorage {
    const val FOLDER = vn.aow.monika.BuildConfig.GAME_FOLDER

    fun isPublic(context: Context): Boolean = publicRoot().let { (it.isDirectory || it.mkdirs()) && it.canWrite() }

    fun root(context: Context): File =
        if (isPublic(context)) publicRoot() else privateRoot(context)

    fun games(context: Context) = File(root(context), "Game").apply { mkdirs() }

    /**
     * Mọi thư mục game cần liệt kê: thư mục đang dùng, cộng thư mục riêng khi đang dùng thư mục công khai.
     * Android 10 trở xuống: game thêm lúc chưa có quyền ghi nằm ở thư mục riêng; cấp quyền xong [root] đổi sang
     * Tải xuống nhưng game cũ vẫn phải hiện trong Thư viện.
     */
    fun gameDirs(context: Context): List<File> {
        val current = games(context)
        val own = File(privateRoot(context), "Game")
        return if (own.isDirectory && own.canonicalPath != current.canonicalPath) listOf(current, own) else listOf(current)
    }

    private fun privateRoot(context: Context): File = context.getExternalFilesDir(FOLDER) ?: File(context.filesDir, FOLDER)

    fun downloads(context: Context) = File(root(context), "_TaiVe").apply { mkdirs() }

    private fun publicRoot() =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
}
