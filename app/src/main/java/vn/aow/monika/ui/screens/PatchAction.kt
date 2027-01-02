package vn.aow.monika.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameTask
import vn.aow.monika.library.GameTasks
import vn.aow.monika.patch.PatchFlow
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius

/** Bản vá đổi dữ liệu trong tệp game, nên chỉ game là một tệp và chạy bằng lõi giả lập mới vá được. */
internal fun canPatch(g: Game): Boolean = g.entry?.isFile == true && !g.needsExtract && g.system?.runner == "libretro"

/** [start] mở trình chọn tệp bản vá; [busy] = đang vá (game đĩa lớn mất vài phút). */
internal class PatchAction(val busy: Boolean, val start: (Game) -> Unit)

/**
 * "Vá Việt hóa" dùng chung cho menu ⋯ và Trang game: chọn tệp bản vá (nhận theo chữ ký tệp) → tạo bản "(Việt hóa)", ROM gốc giữ nguyên.
 * Lúc đang vá hiện một ô việc trong Thư viện; xong hay hỏng đều báo bằng hộp thoại, vì câu hướng dẫn dài hơn thời gian một Toast hiện.
 */
@Composable
internal fun rememberPatchAction(
    onPatched: () -> Unit,
    run: suspend (android.content.Context, Game, Uri) -> String = { context, game, uri -> PatchFlow.run(context, game.entry!!, uri) },
): PatchAction {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<Game?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = target
        target = null
        if (uri != null && game != null && !busy && !PatchFlow.handOffToGhep(context, uri)) scope.launch {
            val id = "patch:${game.key}"
            busy = true
            GameTasks.put(GameTask(id, game.name, game.meta?.cover, "Đang vá Việt hóa", null))
            try {
                result = run(context, game, uri)
            } finally {
                GameTasks.remove(id)
                busy = false
            }
            onPatched()
        }
    }
    result?.let { text ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("Vá Việt hóa", style = Monika.type.cardTitle) },
            text = { Text(text, style = Monika.type.body, color = Monika.colors.text) },
            confirmButton = { GradientButton("OK", { result = null }, height = 48.dp) },
            containerColor = Monika.colors.surface, shape = Radius.large,
        )
    }
    return PatchAction(busy) { game -> target = game; picker.launch(arrayOf("*/*")) }
}
