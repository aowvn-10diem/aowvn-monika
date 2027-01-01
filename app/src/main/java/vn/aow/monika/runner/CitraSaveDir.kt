package vn.aow.monika.runner

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.Files

/**
 * Lõi citra giữ dữ liệu máy 3DS (NAND, thẻ SD ảo) trong `<thư mục save>/Citra/`. Không tạo được thư mục ở đó thì
 * lõi không trả lỗi mà tự sập ngay trong `retro_load_game` (#783: `mkdir` lỗi → `ResultVal::Unwrap` → SIGTRAP).
 * Vì vậy kiểm trước khi nạp, và không cho đổi chỗ lưu.
 */
internal object CitraSaveDir {
    const val CORE = "citra"
    const val SAVE_PATH_OPTION = "citra_use_libretro_save_path"

    /**
     * "Citra Default" làm lõi ghi vào `$HOME/.local/share/citra-emu` — ngoài thư mục của app, trên Android không
     * ghi được, nên lần mở game sau văng và người chơi không còn vào được menu để đổi lại.
     */
    val lockedOptions = mapOf(
        SAVE_PATH_OPTION to "LibRetro Default",
        // "GDB stub" làm lõi đứng ở `accept4` chờ máy gỡ lỗi kết nối: game treo mãi, mở lại vẫn treo (#776).
        "citra_use_gdbstub" to "disabled",
    )

    /** Thư mục lõi tạo đầu tiên (StreetPass). Chỉ dò tệp chắn đường, **không** tạo: thấy có sẵn thì lõi bỏ qua bước định dạng. */
    private const val FIRST_DIR = "Citra/nand/data/00000000000000000000000000000000/sysdata/00010026/00000000"
    private const val PROBE = ".monika-probe"

    data class Problem(val code: String, val message: String, val cause: IOException)

    /** `null` = ghi được. Không sửa, không xóa save có sẵn; chỉ tạo rồi xóa thư mục thử của chính app. */
    fun check(saveDir: File, write: (File) -> Unit = { Files.write(it.toPath(), byteArrayOf(1)) }): Problem? {
        var deepest = saveDir
        for (part in FIRST_DIR.split('/')) {
            val next = File(deepest, part)
            if (!next.exists()) break
            if (!next.isDirectory) return blocked(next.relativeTo(saveDir).invariantSeparatorsPath)
            deepest = next
        }
        val probe = File(deepest, PROBE)
        val file = File(probe, "thu")
        return try {
            Files.createDirectories(probe.toPath())
            write(file)
            null
        } catch (e: IOException) { // diag: bỏ qua — lỗi trả về cho nơi gọi, `RetroActivity` ghi và gửi báo cáo.
            problem(e)
        } finally {
            file.delete()
            probe.delete()
        }
    }

    private fun blocked(relative: String) = Problem(
        "blocked-by-file",
        "Chưa mở được game 3DS: trong thư mục save có một tệp đang nằm đúng chỗ của thư mục “$relative”. " +
            "Save cũ của bạn không bị đụng tới. Hãy gửi báo cáo lỗi cho AowVN.",
        IOException("blocked-by-file: $relative"),
    )

    private fun problem(e: IOException): Problem {
        // Chỉ lấy câu lỗi hệ điều hành, không lấy đường dẫn.
        val reason = ((e as? FileSystemException)?.reason ?: e.message).orEmpty()
        val code = when {
            listOf("ENOSPC", "No space left", "EDQUOT", "quota").any { it in reason } -> "no-space"
            e is AccessDeniedException || "EACCES" in reason || "Permission denied" in reason -> "no-access"
            "EROFS" in reason || "Read-only" in reason -> "read-only"
            else -> "io-error"
        }
        val message = if (code == "no-space") {
            "Bộ nhớ máy đã đầy nên game 3DS không ghi được dữ liệu. Hãy giải phóng bớt dung lượng rồi mở lại game. " +
                "Save cũ của bạn không bị đụng tới."
        } else {
            "Không ghi được vào thư mục save nên chưa mở được game 3DS (mã: $code). Save cũ của bạn không bị đụng tới. " +
                "Hãy khởi động lại máy rồi thử lại; nếu vẫn lỗi, gửi báo cáo cho AowVN."
        }
        // Báo cáo che đường dẫn đến hết dòng (`Diagnostics.scrub`) → bỏ đường dẫn trước, kẻo mất luôn câu lỗi.
        return Problem(code, message, IOException("${e.javaClass.simpleName}: ${reason.replace(ABSOLUTE_PATH, "…")}"))
    }

    private val ABSOLUTE_PATH = Regex("""/[^\s:]+""")
}
