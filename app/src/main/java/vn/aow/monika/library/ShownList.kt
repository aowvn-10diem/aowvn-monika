package vn.aow.monika.library

import java.util.concurrent.atomic.AtomicLong

/**
 * Danh sách đang hiện, cho nhiều luồng cùng sửa: quét đĩa, gắn tên/ảnh ([decorate]) và xóa. Phần quét đĩa chạy ngoài khóa;
 * mọi chỗ ghi danh sách nằm trong khóa. Lượt quét bắt đầu trước không ghi đè kết quả của lượt bắt đầu sau, và không đưa lại
 * thứ bị xóa trong lúc nó đang quét.
 */
internal class ShownList<T>(private val keyOf: (T) -> String, private val decorate: (T) -> T) {
    private val lock = Any()
    private val turns = AtomicLong()
    private var publishedTurn = 0L

    /** Lần quét gần nhất, trước khi gắn tên/ảnh. */
    private var raw: List<T>? = null

    /** Khóa của thứ đã xóa → lượt quét mới nhất lúc xóa: các lượt tới số đó có thể còn thấy nó trên đĩa. */
    private val removedAt = HashMap<String, Long>()

    @Volatile var value: List<T>? = null
        private set

    /** Quét rồi công bố; [published] chạy trong khóa khi kết quả được dùng. Lượt mới hơn đã xong trước thì trả về danh sách của lượt đó. */
    fun <S> scan(work: () -> S, items: (S) -> List<T>, published: (S) -> Unit = {}): List<T> {
        val turn = turns.incrementAndGet()
        val result = work()
        return synchronized(lock) {
            val newer = value
            if (turn < publishedTurn && newer != null) return newer
            publishedTurn = turn
            val found = items(result).filterNot { turn <= (removedAt[keyOf(it)] ?: 0L) }
            raw = found
            published(result)
            found.map(decorate).also { value = it }
        }
    }

    /** Gắn lại tên/ảnh vào danh sách đang hiện, không quét. Thứ vừa xóa đã rời [value] nên không hiện lại. Null = chưa quét lần nào. */
    fun redecorate(): List<T>? = synchronized(lock) {
        val keep = value?.mapTo(HashSet(), keyOf) ?: return null
        raw?.filter { keyOf(it) in keep }?.map(decorate)?.also { value = it }
    }

    fun remove(key: String) = synchronized(lock) {
        removedAt[key] = turns.get()
        value = value?.filterNot { keyOf(it) == key }
    }
}
