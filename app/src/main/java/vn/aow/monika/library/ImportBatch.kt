package vn.aow.monika.library

import vn.aow.monika.ui.UserErrorText
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Thêm nhiều tệp một lượt vào Thư viện (dùng chung cho bản GitHub và bản Google Play).
 * Máy hết chỗ thì dừng ngay ở tệp đó: chép tiếp chỉ làm máy đầy thêm và mỗi tệp hỏng lại thành một lỗi (#731 #740 #742).
 */
object ImportBatch {
    /** [messages]: câu báo theo thứ tự tệp. [added]: thư mục game thêm được sau cùng; null = không thêm được game nào. */
    data class Outcome(val messages: List<String>, val added: File?)

    suspend fun <T> run(items: List<T>, importOne: suspend (T) -> ImportResult): Outcome {
        val messages = mutableListOf<String>()
        var added: File? = null
        for ((i, item) in items.withIndex()) {
            val noSpace = try {
                val r = importOne(item)
                when {
                    r.pending -> messages += r.error.orEmpty()
                    r.error == null -> { messages += "Đã thêm: ${r.dir.name}"; added = r.dir }
                    else -> messages += "\"${r.dir.name}\" chưa giải nén được: " +
                        r.extractFailureText("Bấm \"Giải nén\" ở game đó để thử lại.")
                }
                r.noSpace
            } catch (e: CancellationException) { // diag: bỏ qua — hủy thì ném lại, không phải lỗi.
                throw e
            } catch (e: Throwable) { // diag: bỏ qua — Importer đã lập báo cáo; ở đây chỉ đổi thành câu cho người chơi.
                messages += UserErrorText.of(e, UserErrorText.Action.ADD_GAME)
                ArchiveExtractor.isNoSpace(e)
            }
            val left = items.size - i - 1
            if (noSpace && left > 0) {
                messages += "Đã dừng vì máy hết chỗ: còn $left tệp chưa thêm. Xoá bớt tệp rồi chọn lại các tệp đó."
                break
            }
        }
        return Outcome(messages, added)
    }
}
