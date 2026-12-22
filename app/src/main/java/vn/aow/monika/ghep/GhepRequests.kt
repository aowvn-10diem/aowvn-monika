package vn.aow.monika.ghep

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import vn.aow.monika.config.PatchEntry

/** Yêu cầu mở luồng ghép: từ tệp `.monikapatch`, hoặc từ mục `patches` (thông báo / gói Pack). */
sealed interface GhepRequest {
    data class Source(val uri: Uri, val label: String = "") : GhepRequest
    data class Entry(val entry: PatchEntry) : GhepRequest
}

/**
 * Cầu nối Intent → giao diện, dùng chung hai flavor (MainActivity mỗi flavor chỉ gọi [take]).
 * Không giữ Activity/Context; [pending] được màn ghép lấy rồi xóa, nên xoay màn hình không mở lại.
 */
object GhepRequests {
    val pending = MutableStateFlow<GhepRequest?>(null)

    /** Tăng mỗi lần ghép xong. Màn Ghép là Dialog (không tạo RESUMED mới) nên Thư viện theo số này để quét lại. */
    val completed = MutableStateFlow(0)

    /** Mimetype riêng cho gói patch; đuôi tệp là đường chính vì nhiều trình quản lý tệp không biết mimetype. */
    const val MIME = "application/x-monikapatch"
    const val EXTENSION = ".monikapatch"

    fun isPatchPack(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW) return false
        val data = intent.data ?: return false
        return intent.type == MIME || data.lastPathSegment.orEmpty().lowercase().endsWith(EXTENSION)
    }

    /**
     * Nhận Intent của MainActivity. Trả true nếu đã nhận (gói `.monikapatch` hoặc thông báo "có bản Việt hóa") —
     * khi đó MainActivity KHÔNG đưa tệp vào nhập game. [entryLookup] tra mục theo id (config + Pack).
     */
    fun take(intent: Intent?, entryLookup: (String) -> PatchEntry?): Boolean {
        intent ?: return false
        intent.getStringExtra(GhepIntents.EXTRA_PATCH_ENTRY_ID)?.takeIf { it.isNotBlank() }?.let { id ->
            intent.removeExtra(GhepIntents.EXTRA_PATCH_ENTRY_ID) // xoay màn hình không mở lại
            entryLookup(id)?.let { pending.value = GhepRequest.Entry(it) }
            return true
        }
        if (isPatchPack(intent)) {
            val uri = intent.data ?: return false
            pending.value = GhepRequest.Source(uri, uri.lastPathSegment.orEmpty().substringAfterLast('/'))
            intent.action = null
            return true
        }
        return false
    }
}
