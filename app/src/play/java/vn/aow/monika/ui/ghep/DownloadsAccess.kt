package vn.aow.monika.ui.ghep

import androidx.compose.runtime.Composable

/** Chữ xin quyền bộ nhớ chỉ có ở bản GitHub; bản Play để trống. */
internal object DownloadsText {
    const val ALLOW = ""
    const val DIALOG_TITLE = ""
    const val DIALOG_BODY = ""
    const val ALLOW_SHORT = ""
    const val LATER = ""
}

/** Bản Play không xin quyền đọc cả bộ nhớ: người chơi dùng "Chọn tệp ROM". */
@Composable
internal fun rememberStorageAccessRequest(@Suppress("UNUSED_PARAMETER") onReturn: () -> Unit): (() -> Unit)? = null
