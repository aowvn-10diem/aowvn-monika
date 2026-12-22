package vn.aow.monika.ghep

import android.content.Context
import android.content.Intent
import vn.aow.monika.config.PatchEntry

/**
 * APK Monika Pack: người tải về mở Monika từ icon là vào thẳng màn ghép của game trong gói, kể cả máy chưa từng cài
 * Monika và không cho phép thông báo. Mở lại ở mỗi lần khởi động cho tới khi ghép xong. APK thường không có gói nên
 * không làm gì.
 */
object PackLaunch {
    private const val PREFS = "pack_launch"
    private const val KEY_DONE = "done"

    private fun key(id: String, version: String) = "$id@$version"

    internal fun pick(packed: List<PatchEntry>, done: Set<String>): PatchEntry? =
        packed.firstOrNull { key(it.id, it.version) !in done }

    private fun done(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_DONE, emptySet()).orEmpty()

    /** Gọi khi Activity mới được tạo. Mở từ tệp hay thông báo (đã có yêu cầu riêng) thì giữ nguyên. */
    fun onLauncherStart(context: Context, intent: Intent?, packed: () -> List<PatchEntry> = { PackFile.read(context) }) {
        if (intent?.action != Intent.ACTION_MAIN || GhepRequests.pending.value != null) return
        pick(packed(), done(context))?.let { GhepRequests.pending.value = GhepRequest.Entry(it) }
    }

    fun markDone(context: Context, id: String, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_DONE, done(context) + key(id, version)).apply()
    }
}
