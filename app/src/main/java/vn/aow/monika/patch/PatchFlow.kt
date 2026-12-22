package vn.aow.monika.patch

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.ghep.GhepRequest
import vn.aow.monika.ghep.GhepRequests
import vn.aow.monika.ui.UserErrorText
import java.io.File

/** Luồng "vá Việt hóa" cho 1 game trong Thư viện: đọc bản vá từ Uri → vá → ghi "(Việt hóa)" cạnh ROM gốc. Trả thông điệp cho người chơi. */
object PatchFlow {
    private val IN_MEMORY = setOf(PatchFormat.IPS, PatchFormat.BPS, PatchFormat.UPS)
    private val NOT_PATCHABLE = setOf("cue", "m3u", "gdi", "ccd", "chd", "pbp", "cso")

    /**
     * Người chơi chọn ROM/bản vá không phù hợp (ROM quá lớn, bản vá sai định dạng hoặc của ROM khác)
     * là luồng bình thường — chỉ ghi vệt, không lập báo cáo `op:va-rom`. Lỗi thật (mkdirs/rename/OOM)
     * vẫn đi qua [Diagnostics.opFail] không kèm `expected`.
     */
    private fun inputFail(context: Context, step: String, e: PatchException, rom: File) =
        Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, step, e, rom.name, expected = { it is PatchException })

    /**
     * Chọn gói `.monikapatch` ở menu vá thì chuyển sang màn Ghép (tự tìm ROM trong Thư viện theo mã băm).
     * Trả true nếu đã chuyển; bản vá trần trả false để [run] xử lý.
     */
    fun handOffToGhep(context: Context, patchUri: Uri): Boolean {
        val name = runCatching {
            context.contentResolver.query(patchUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: patchUri.lastPathSegment.orEmpty().substringAfterLast('/')
        if (!name.lowercase().endsWith(GhepRequests.EXTENSION)) return false
        GhepRequests.pending.value = GhepRequest.Source(patchUri, name)
        return true
    }

    /** Vá [rom] bằng bản vá trần người chơi chọn. Định dạng nhận theo chữ ký đầu tệp (IPS, BPS, UPS, xdelta, PPF, APS, RUP), không theo đuôi. */
    suspend fun run(context: Context, rom: File, patchUri: Uri): String = withContext(Dispatchers.IO) {
        // Bản vá game đĩa có thể lớn: chép ra tệp tạm để bộ vá đọc theo luồng, không nạp cả tệp vào RAM.
        val patch = File(context.cacheDir, "va-ban-va-${System.nanoTime()}.tmp")
        var unfinished: File? = null
        try {
            // Game đĩa mở bằng tệp mục lục (.cue, .m3u…) hoặc tệp nén: áp bản vá vào đó chỉ ra tệp hỏng, có bộ vá không tự phát hiện được.
            val ext = rom.extension.lowercase()
            if (ext in NOT_PATCHABLE) {
                inputFail(context, "kiem-tra-rom", PatchException("tệp mục lục hoặc tệp nén .$ext"), rom)
                return@withContext "Chưa vá được game dạng .$ext trong app: bản vá cần tệp dữ liệu gốc (như .bin, .iso), không phải tệp mục lục hay tệp nén."
            }
            val input = try {
                context.contentResolver.openInputStream(patchUri)
            } catch (e: java.io.FileNotFoundException) {
                Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "doc-ban-va", e, rom.name)
                null
            } ?: run {
                inputFail(context, "doc-ban-va", PatchException("không mở được luồng bản vá"), rom)
                return@withContext "Không đọc được file bản vá."
            }
            input.use { from -> patch.outputStream().use { from.copyTo(it) } }
            val head = PatchFormats.readHead(patch)
            val fmt = PatchFormats.detect(head) ?: run {
                inputFail(context, "nhan-dang-ban-va", PatchException("không nhận ra định dạng bản vá"), rom)
                return@withContext PatchFormats.unsupportedMessage(head)
            }
            // IPS/BPS/UPS áp trong RAM nên có trần; xdelta, PPF, APS, RUP đọc theo luồng, ROM đĩa lớn vẫn vá được.
            if (fmt in IN_MEMORY && rom.length() > PatchApplier.MAX_IN_MEMORY) {
                inputFail(context, "kiem-tra-rom", PatchException("ROM vượt giới hạn vá ${rom.length() / (1024 * 1024)} MB"), rom)
                return@withContext "File game quá lớn để vá trong app (${rom.length() / (1024 * 1024)} MB)."
            }
            // Mỗi thư mục = 1 game: bản vá nằm trong thư mục riêng "<tên> (Việt hóa)" để hiện thành game riêng trong Thư viện.
            val root = vn.aow.monika.library.GameStorage.games(context)
            val base = ownFolderName(context, rom) ?: rom.nameWithoutExtension
            var dir = File(root, "$base (Việt hóa)")
            var n = 2
            while (dir.exists()) dir = File(root, "$base (Việt hóa $n)").also { n++ }
            if (!dir.mkdirs()) {
                Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "tao-thu-muc", java.io.IOException("mkdirs thất bại"), rom.name)
                return@withContext "Không tạo được thư mục cho bản đã vá."
            }
            unfinished = dir
            SeekableSource.of(rom).use { PatchApplier.apply(it, patch, File(dir, rom.name), fmt) }
            rom.parentFile?.let { vn.aow.monika.library.GameMeta.read(it) }?.let { vn.aow.monika.library.GameMeta.write(dir, it.copy(title = it.title.ifBlank { rom.nameWithoutExtension } + " (Việt hóa)")) }
            unfinished = null
            "Đã vá (${if (fmt == PatchFormat.XDELTA) "xdelta" else fmt.name}). Game \"${dir.name}\" đã có trong Thư viện, ROM gốc giữ nguyên."
        } catch (e: PatchException) {
            // Bản vá hỏng / sai ROM là lựa chọn của người chơi (BPS/UPS/xdelta có tổng kiểm): ghi vệt, không báo.
            inputFail(context, "ap-ban-va", e, rom)
            UserErrorText.of(e, UserErrorText.Action.PATCH)
        } catch (e: java.io.IOException) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "doc-ghi", e, rom.name)
            UserErrorText.of(e, UserErrorText.Action.PATCH)
        } catch (e: OutOfMemoryError) {
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "het-bo-nho", e, rom.name)
            "Không đủ bộ nhớ để vá file này."
        } finally {
            patch.delete()
            // Vá hỏng giữa chừng: xóa thư mục vừa tạo (tên mới, không đụng gì có sẵn) để Thư viện không hiện game rỗng.
            unfinished?.deleteRecursively()
        }
    }

    /** Tên thư mục riêng của game trong kho Monika (cấp ngay dưới kho). ROM để ở Tải xuống, thẻ nhớ… thì null: thư mục cha ở đó không phải tên game. */
    private fun ownFolderName(context: Context, rom: File): String? {
        val roots = vn.aow.monika.library.GameStorage.gameDirs(context).map { it.canonicalFile }
        return generateSequence(rom.canonicalFile.parentFile) { it.parentFile }.firstOrNull { it.parentFile in roots }?.name
    }
}
