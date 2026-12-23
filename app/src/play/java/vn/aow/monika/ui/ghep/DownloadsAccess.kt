package vn.aow.monika.ui.ghep

import androidx.compose.runtime.Composable

/** Chữ riêng theo bản app: bản Play chỉ mở được tệp nén .zip. */
internal object DownloadsText {
    const val ARCHIVE_HINT = "Không cần giải nén: để nguyên tệp .zip cũng được."
    const val ALLOW = ""
    const val HINT = ""
    const val DIALOG_TITLE = ""
    const val DIALOG_BODY = ""
    const val ALLOW_SHORT = ""
    const val LATER = ""
}

/** Bản Play không xin quyền đọc cả bộ nhớ: người chơi dùng "Chọn tệp ROM". */
@Composable
internal fun rememberStorageAccessRequest(@Suppress("UNUSED_PARAMETER") onReturn: () -> Unit): (() -> Unit)? = null
