package vn.aow.monika.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.aow.monika.Prefs
import vn.aow.monika.R
import vn.aow.monika.ui.theme.*

/** Giới thiệu quyền đọc bộ nhớ một lần (V211 bỏ thẻ đầu trang; cấp quyền sau ở "+ Thêm"). */
@Composable
internal fun LibraryStorageAccess(granted: Boolean, prefs: Prefs, onRequest: () -> Unit, onManual: () -> Unit) {
    val c = Monika.colors
    var explain by remember { mutableStateOf(!granted && !prefs.libraryStorageExplained) }
    LaunchedEffect(Unit) { prefs.libraryStorageExplained = true }
    if (explain && !granted) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Tự tìm game trong máy", style = Monika.type.sectionTitle, color = c.text) },
        text = { Text("Cho phép Monika đọc bộ nhớ để tự quét và đưa game có sẵn vào Thư viện. File gốc không bị chép hay di chuyển. Bạn có thể từ chối và chọn từng file bằng Thêm game từ máy.",
            style = Monika.type.body, color = c.textSecondary) },
        confirmButton = { GradientButton("Cấp quyền", { explain = false; onRequest() }, height = 44.dp) },
        dismissButton = { DarkButton("Thêm game từ máy", { explain = false; onManual() }) },
        containerColor = c.surface, shape = Radius.large,
    )
}
