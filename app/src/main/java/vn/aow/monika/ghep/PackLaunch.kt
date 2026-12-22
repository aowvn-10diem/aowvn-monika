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

    /** false cho tới lần tạo Activity đầu tiên của tiến trình. */
    internal var startedInProcess = false

    /**
     * Gọi ở mọi `onCreate`. Xét mở khi Activity mới ([restored] = false) hoặc tiến trình mới: máy ít RAM tắt app lúc người
     * chơi đi tìm ROM thì quay lại vẫn thấy màn ghép. Tạo lại Activity trong cùng tiến trình thì thôi.
     */
    fun onActivityCreated(context: Context, intent: Intent?, restored: Boolean, packed: () -> List<PatchEntry> = { PackFile.read(context) }) {
        val first = !startedInProcess
        startedInProcess = true
        if (!restored || first) onLauncherStart(context, intent, packed)
    }

    /** Chỉ mở khi vào từ icon. Mở từ tệp hay thông báo (đã có yêu cầu riêng) thì giữ nguyên. */
    fun onLauncherStart(context: Context, intent: Intent?, packed: () -> List<PatchEntry> = { PackFile.read(context) }) {
        if (intent?.action != Intent.ACTION_MAIN || GhepRequests.pending.value != null) return
        pick(packed(), done(context))?.let { GhepRequests.pending.value = GhepRequest.Entry(it) }
    }

    /**
     * V212: màn chào lần đầu không hiện khi APK là Monika Pack (có `assets/monika-pack.json`) hoặc đang có yêu cầu ghép:
     * người chơi đến để ghép, màn ghép hiện trước và ghép xong thì vào thẳng app, không bị màn chào chặn lại.
     */
    fun skipsOnboarding(context: Context, packed: () -> List<PatchEntry> = { PackFile.read(context) }): Boolean =
        GhepRequests.pending.value != null || runCatching { packed().isNotEmpty() }.getOrDefault(false)

    fun markDone(context: Context, id: String, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_DONE, done(context) + key(id, version)).apply()
    }
}
