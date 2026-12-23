/*
 * CẦU NỐI ANDROID (chỉ có trong bản PC).
 *
 * Mã dùng chung lấy thẳng từ app/ vẫn gọi vài lớp Android rất nhỏ (Context để hỏi thư mục, SharedPreferences,
 * LruCache, Uri.encode…). Tệp này và các tệp cạnh nó cung cấp đúng những chỗ đó cho Windows, nhờ vậy không phải
 * sửa hay chép mã của app Android. Chỉ thêm khi mã dùng chung thật sự cần; không dùng trong mã riêng của PC.
 */
@file:Suppress("unused", "PackageDirectoryMismatch")

package android.content

import java.io.File
import java.io.InputStream

open class Context(private val dir: File) {
    val applicationContext: Context get() = this
    val filesDir: File get() = File(dir, "du-lieu").apply { mkdirs() }
    val cacheDir: File get() = File(dir, "tam-app").apply { mkdirs() }

    private val stores = HashMap<String, SharedPreferences>()

    fun getSharedPreferences(name: String, @Suppress("UNUSED_PARAMETER") mode: Int): SharedPreferences =
        synchronized(stores) { stores.getOrPut(name) { SharedPreferences(File(filesDir, "$name.prefs.json")) } }

    val assets = Assets()

    class Assets {
        fun open(name: String): InputStream =
            checkNotNull(Context::class.java.getResourceAsStream("/$name")) { "Thiếu $name trong app" }
    }

    companion object {
        const val MODE_PRIVATE = 0
    }
}
