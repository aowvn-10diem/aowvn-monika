package vn.aow.monika.pack

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/**
 * Kiểm toàn vẹn tệp lõi Kirikiri (`.so`) ngay trước khi `System.load`.
 *
 * Lúc cài, [PackTransaction.validate] đã kiểm ELF + SHA-256, nhưng gói nằm trong bộ nhớ máy người chơi nên vẫn có
 * thể bị cắt/hỏng sau đó (dọn dẹp, ghi dở, khôi phục sao lưu thiếu byte). `dlopen` một tệp thiếu byte sẽ chết
 * trong linker (SIGBUS/SIGSEGV) mà không có khung Java nào, nên báo cáo lỗi chỉ hiện "native". Chặn trước ở đây:
 * hỏng thì báo rõ cho người chơi và **không** nạp.
 *
 * Không phụ thuộc Android để test được bằng `testDebugUnitTest`.
 */
object KirikiriSoCheck {
    /** Câu hiện cho người chơi khi lõi không dùng được. */
    const val PLAYER_HINT = "Gói lõi Kirikiri bị hỏng, hãy cài lại gói."

    /**
     * @param code mã ngắn để gom nhóm trong báo cáo lỗi (`thieu-tep`, `tep-rong`, `khong-phai-elf`, ...).
     * @param detail chi tiết kỹ thuật (đường dẫn, số byte, `e_machine`) — chỉ vào log/báo cáo, không hiện cho người chơi.
     */
    data class Problem(val code: String, val detail: String) {
        val message: String get() = PLAYER_HINT
    }

    private val ELF_MAGIC = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
    private const val ELF_HEADER_BYTES = 20
    private const val ELF_CLASS_32 = 1
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LE = 1
    private const val MACHINE_ARM = 40
    private const val MACHINE_ARM64 = 183

    /**
     * Trả `null` khi `.so` dùng được, ngược lại là lỗi đầu tiên gặp.
     * [sha256] chỉ đối chiếu khi gói có khai báo (bản nightly có thể không có).
     *
     * Ném [java.io.IOException] khi không đọc được tệp — nơi gọi đã có nhánh báo lỗi kèm ngoại lệ.
     */
    fun check(file: File, sha256: String? = null): Problem? {
        if (!file.isFile) return Problem("thieu-tep", "không có tệp ${file.absolutePath}")
        val size = file.length()
        if (size == 0L) return Problem("tep-rong", "${file.name} dài 0 byte")
        val header = readHeader(file)
        if (header.size < ELF_HEADER_BYTES) {
            return Problem("tep-cut", "${file.name} chỉ đọc được ${header.size}/$ELF_HEADER_BYTES byte đầu")
        }
        if (!header.copyOfRange(0, 4).contentEquals(ELF_MAGIC)) {
            return Problem("khong-phai-elf", "${file.name} không có magic ELF")
        }
        if (header[5].toInt() != ELF_DATA_LE) return Problem("sai-endian", "${file.name} không phải ELF little-endian")
        val elfClass = header[4].toInt()
        val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
        val expectedClass = when (machine) {
            MACHINE_ARM64 -> ELF_CLASS_64
            MACHINE_ARM -> ELF_CLASS_32
            else -> return Problem("sai-kien-truc", "${file.name} có e_machine=$machine, không phải arm/arm64")
        }
        if (elfClass != expectedClass) {
            return Problem("sai-kien-truc", "${file.name} có e_machine=$machine nhưng EI_CLASS=$elfClass")
        }
        if (sha256 != null && !sha256.equals(sha256Of(file), ignoreCase = true)) {
            return Problem("sai-sha256", "${file.name} không khớp sha256 trong manifest.json của gói")
        }
        return null
    }

    /**
     * `sha256` mà `manifest.json` của gói khai cho [libName], `null` khi gói không khai.
     * Chỉ là lớp kiểm thêm: hỏng manifest thì vẫn còn phép kiểm ELF ở [check].
     */
    fun sha256InManifest(manifest: File, libName: String): String? {
        if (!manifest.isFile) return null
        // diag: bỏ qua — manifest thiếu/hỏng khoá thì vẫn kiểm ELF, lúc cài đã chặn manifest sai
        return runCatching {
            Json.parseToJsonElement(manifest.readText()).jsonObject["files"]?.jsonObject
                ?.get(libName)?.jsonObject?.get("sha256")?.jsonPrimitive?.content
        }.getOrNull()
    }

    private fun readHeader(file: File): ByteArray {
        val header = ByteArray(ELF_HEADER_BYTES)
        file.inputStream().use { input ->
            var n = 0
            while (n < header.size) {
                val r = input.read(header, n, header.size - n)
                if (r < 0) break
                n += r
            }
            return header.copyOf(n)
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return buildString(64) { for (b in digest.digest()) append("%02x".format(b)) }
    }
}

/**
 * Ghép [KirikiriSoCheck] với thao tác nạp thật để test được "kiểm hỏng thì **không** gọi `System.load`".
 */
object KirikiriLibLoader {
    /**
     * Kiểm [lib] rồi mới gọi [load]. Trả về lỗi khi không nạp (khi đó [load] không được gọi), `null` khi đã nạp xong.
     * Ngoại lệ của [load] để nguyên cho nơi gọi báo cáo kèm stack.
     */
    fun load(lib: File, sha256: String?, load: (File) -> Unit): KirikiriSoCheck.Problem? {
        val problem = KirikiriSoCheck.check(lib, sha256)
        if (problem != null) return problem
        load(lib)
        return null
    }
}
