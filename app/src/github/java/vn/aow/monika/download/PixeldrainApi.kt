package vn.aow.monika.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** [A109] API công khai của Pixeldrain (không khóa API): thông tin tệp và danh sách tệp. */
class PixeldrainApi(private val http: OkHttpClient) {
    @Serializable
    data class FileInfo(val id: String = "", val name: String = "", val size: Long = -1, val availability: String = "")

    @Serializable
    data class FileList(val title: String = "", val files: List<FileInfo> = emptyList())

    /** Pixeldrain từ chối; [message] đã là lời thường cho người dùng. */
    class Refused(message: String) : IOException(message)

    suspend fun info(id: String): FileInfo = json.decodeFromString(FileInfo.serializer(), get("file/$id/info"))

    suspend fun list(id: String): FileList = json.decodeFromString(FileList.serializer(), get("list/$id"))

    private suspend fun get(path: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("https://pixeldrain.com/api/$path").build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw Refused(PixeldrainHost.errorText(errorValue(body), r.code))
            body
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        @Serializable
        private data class Error(val value: String? = null)

        /** Mã lỗi `value` trong JSON; null nếu thân không phải JSON lỗi của Pixeldrain. */
        fun errorValue(body: String): String? =
            // diag: bỏ qua thân lỗi không phải JSON — vẫn báo theo mã HTTP.
            runCatching { json.decodeFromString(Error.serializer(), body).value }.getOrNull()
    }
}
