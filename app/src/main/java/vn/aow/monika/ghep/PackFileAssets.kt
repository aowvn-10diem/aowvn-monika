package vn.aow.monika.ghep

import android.content.Context
import vn.aow.monika.config.PatchEntry

/** Đọc tệp trong assets; APK thường không có tệp này → rỗng. */
fun PackFile.read(context: Context): List<PatchEntry> {
    val text = runCatching {
        context.assets.open(PackFile.ASSET).use { s ->
            val bytes = s.readBytes()
            if (bytes.size > PackFile.MAX_BYTES) null else String(bytes, Charsets.UTF_8)
        }
    }.getOrNull()
    return PackFile.parse(text)
}
