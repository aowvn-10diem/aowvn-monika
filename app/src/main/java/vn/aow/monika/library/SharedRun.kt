package vn.aow.monika.library

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * Nhiều nơi cùng cần một kết quả tốn công (vd. quét Thư viện lúc mở app): nơi gọi đầu tiên làm, nơi gọi tới
 * trong lúc đó chờ và dùng chung kết quả. Xong rồi thì lần gọi sau làm lại từ đầu (không giữ kết quả cũ).
 */
internal class SharedRun<T>(private val work: () -> T) {
    private val lock = Any()
    private var running: FutureTask<T>? = null

    fun get(): T {
        var mine: FutureTask<T>? = null
        val task = synchronized(lock) { running ?: FutureTask(work).also { running = it; mine = it } }
        mine?.let {
            try { it.run() } finally { synchronized(lock) { running = null } }
        }
        return try { task.get() } catch (e: ExecutionException) { throw e.cause ?: e } // diag: bỏ qua — ném tiếp lỗi gốc cho nơi gọi
    }
}
