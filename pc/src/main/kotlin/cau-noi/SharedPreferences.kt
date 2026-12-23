@file:Suppress("PackageDirectoryMismatch")

package android.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Cài đặt lưu thành một tệp JSON. Ghi ra tệp tạm rồi đổi tên, nên mất điện giữa chừng vẫn còn bản cũ. */
class SharedPreferences(private val file: File) {
    private val values: MutableMap<String, JsonElement> =
        runCatching { Json.parseToJsonElement(file.readText()).jsonObject.toMutableMap() }.getOrElse { linkedMapOf() }

    @Synchronized private fun get(key: String): JsonElement? = values[key]
    private fun primitive(key: String) = get(key) as? JsonPrimitive

    fun contains(key: String) = get(key) != null
    fun getString(key: String, default: String?): String? = primitive(key)?.contentOrNull ?: default
    fun getBoolean(key: String, default: Boolean): Boolean = primitive(key)?.booleanOrNull ?: default
    fun getInt(key: String, default: Int): Int = primitive(key)?.intOrNull ?: default
    fun getLong(key: String, default: Long): Long = primitive(key)?.longOrNull ?: default
    fun getFloat(key: String, default: Float): Float = primitive(key)?.floatOrNull ?: default
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        (get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: default

    fun edit() = Editor()

    inner class Editor {
        private val changes = LinkedHashMap<String, JsonElement?>()
        private var clear = false

        fun putString(key: String, value: String?) = put(key, value?.let { JsonPrimitive(it) })
        fun putBoolean(key: String, value: Boolean) = put(key, JsonPrimitive(value))
        fun putInt(key: String, value: Int) = put(key, JsonPrimitive(value))
        fun putLong(key: String, value: Long) = put(key, JsonPrimitive(value))
        fun putFloat(key: String, value: Float) = put(key, JsonPrimitive(value))
        fun putStringSet(key: String, value: Set<String>?) = put(key, value?.let { set -> JsonArray(set.map { JsonPrimitive(it) }) })
        fun remove(key: String) = put(key, null)
        fun clear() = apply { clear = true }

        private fun put(key: String, value: JsonElement?) = apply { changes[key] = value }

        // Tên giống Android; tệp chỉ vài KB nên ghi luôn.
        @JvmName("applyChanges")
        fun apply() = commit(changes, clear)
    }

    @Synchronized private fun commit(changes: Map<String, JsonElement?>, clear: Boolean) {
        if (clear) values.clear()
        changes.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
        runCatching {
            file.parentFile.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.writeText(JsonObject(values).toString())
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
