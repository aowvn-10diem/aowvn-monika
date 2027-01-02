package vn.aow.monika.runner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Những gì màn chờ đang hiện lúc mở game. Chỉ đổi trên luồng giao diện. */
internal class StartupState(val progress: StartupProgress) {
    var text by mutableStateOf(progress.text())
    var slow by mutableStateOf(false)
    /** Đã dừng chủ động (thiếu tệp đĩa…) → không quay vòng chờ vô nghĩa. */
    var halted by mutableStateOf(false)
        private set
    var fallback by mutableStateOf<String?>(null)
        private set
    var onFallback: () -> Unit = {}
        private set

    /** Nút lối thoát dưới câu thông báo. */
    fun offer(label: String, action: () -> Unit) {
        onFallback = action
        fallback = label
    }

    /** Dừng hẳn ở màn chờ với câu giải thích và một nút. */
    fun halt(message: String, label: String, action: () -> Unit) {
        progress.finish()
        halted = true
        text = message
        offer(label, action)
    }
}
