package vn.aow.monika.pc

import androidx.compose.ui.awt.ComposeWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.aow.monika.library.SavePack
import vn.aow.monika.library.SaveTransferException
import java.io.File

/** Hai nút Xuất, Nhập save ở trang game: hỏi tệp, chạy [transfer] rồi kể lại kết quả. */
internal fun saveButtons(transfer: SaveTransfer, window: () -> ComposeWindow?, library: () -> List<PcGame>): SaveButtons {
    suspend fun attempt(work: () -> SaveNote): SaveNote = withContext(Dispatchers.IO) {
        try { work() } catch (e: Exception) {
            SaveNote(if (e is SaveTransferException) e.message!! else "Không ghi được tệp: ${e.message}. Save cũ vẫn còn nguyên.", failed = true)
        }
    }
    return SaveButtons(
        export = { game ->
            val picked = Dialogs.saveAs("Xuất save của ${game.title}", SavePack.filename(game.title, game.system.id), window()) ?: return@SaveButtons null
            val to = picked.takeIf { it.extension.equals("zip", ignoreCase = true) } ?: File(picked.path + ".zip")
            if (to.exists() && !Dialogs.confirm("Xuất save", "${to.name} đã có. Ghi đè?", window())) return@SaveButtons null
            attempt { transfer.export(game, to); SaveNote("Đã xuất ${to.name}. Chép tệp này sang điện thoại, mở đúng game đó rồi nhập save.", folder = to.absoluteFile.parentFile, folderLabel = "Mở thư mục vừa xuất") }
        },
        import = { game ->
            val picked = Dialogs.file("Nhập save cho ${game.title}", "Tệp save", transfer.extensions(game), owner = window()) ?: return@SaveButtons null
            attempt {
                val done = transfer.import(game, library(), picked)
                val kept = if (done.backup == null) "" else " Save cũ đã được cất lại; muốn quay về thì nhập tệp trong thư mục sao lưu."
                SaveNote(done.message + kept, folder = done.backup, folderLabel = "Mở thư mục sao lưu")
            }
        },
    )
}
