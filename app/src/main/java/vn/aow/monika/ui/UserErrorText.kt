package vn.aow.monika.ui

import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.util.zip.DataFormatException
import javax.net.ssl.SSLException

/**
 * Lỗi đã có sẵn câu tiếng Việt viết cho người chơi (không phải chữ kỹ thuật). [UserErrorText] hiện nguyên câu đó,
 * thêm bước tiếp theo nếu câu chưa có. Lớp ngoại lệ nào ném câu viết sẵn cho người chơi thì cài interface này.
 */
interface UserFacingError

/** IOException mang câu tiếng Việt viết sẵn cho người chơi (dùng thay `IOException("…")` khi câu đã có hướng xử lý). */
class UserFacingIOException(message: String, cause: Throwable? = null) : IOException(message, cause), UserFacingError

/**
 * V212 chỉ số 4c: đổi một lỗi thành câu lời thường cho người chơi, gồm **chuyện gì xảy ra** và **làm gì tiếp**.
 *
 * - Nhận diện bằng **kiểu ngoại lệ** (cả chuỗi `cause`), chỉ đọc thêm mã errno chuẩn của hệ điều hành
 *   (`ENOSPC`, `EACCES`…), không dò chữ tiếng Anh khác.
 * - Không bao giờ đưa `message`, tên lớp hay đường dẫn của ngoại lệ kỹ thuật ra câu trả về.
 * - Chi tiết kỹ thuật vẫn do chỗ gọi ghi vào `Diagnostics`/log như cũ; hàm này chỉ lo phần người chơi đọc.
 */
object UserErrorText {

    /**
     * Việc người chơi đang làm khi gặp lỗi. [doing] ghép vào câu "Có lỗi khi …"; [retry] là việc làm lại sau khi đã xử lý
     * nguyên nhân rõ (hết chỗ, mất mạng…); [fix] là việc nên làm khi chưa rõ nguyên nhân (mặc định = [retry]).
     */
    enum class Action(val doing: String, val usesNetwork: Boolean, val retry: String = "thử lại", fix: String? = null) {
        ADD_GAME("thêm game", usesNetwork = false, retry = "thêm lại game"),
        EXTRACT("giải nén", usesNetwork = false, retry = "bấm \"Giải nén\" ở game đó để thử lại"),
        OPEN_GAME("mở game", usesNetwork = false, retry = "mở lại game"),
        LOAD_CORE("chuẩn bị lõi giả lập", usesNetwork = true, retry = "mở lại game"),
        INSTALL_PACK("tải thành phần chạy game", usesNetwork = true, retry = "mở lại game để tải lại"),
        DOWNLOAD("tải tệp", usesNetwork = true, retry = "tải lại"),
        SAVE_FILE("lưu tệp", usesNetwork = false, retry = "thử lưu lại"),
        COPY_GAME_DATA("chép dữ liệu game", usesNetwork = false, retry = "cài lại game để thử lại"),
        INSTALL_APK("cài game", usesNetwork = false, retry = "cài lại game để thử lại"),
        SAVE_BACKUP("sao lưu save", usesNetwork = false),
        PATCH("ghép bản Việt hóa", usesNetwork = false),
        CHECKIN("điểm danh", usesNetwork = true, retry = "bấm điểm danh lại"),
        LOAD_PROFILE("đọc hồ sơ tài khoản", usesNetwork = true, retry = "mở lại trang này"),
        LOAD_PAGE("đọc trang", usesNetwork = true, retry = "mở lại trang này"),
        SAVE_REVIEW("lưu đánh giá", usesNetwork = true, retry = "bấm đăng lại"),
        TRANSLATE("dịch", usesNetwork = true, fix = "kiểm tra khóa API, địa chỉ và tên mô hình rồi thử lại"),
        UPDATE_CONFIG("cập nhật cấu hình", usesNetwork = true, retry = "bấm cập nhật lại sau ít phút"),
        CONNECT("kết nối", usesNetwork = true),
        SIGN_IN("đăng nhập", usesNetwork = true, retry = "đăng nhập lại", fix = "kiểm tra tên và mật khẩu rồi đăng nhập lại"),
        START_ENGINE("chạy engine 3DS", usesNetwork = false, retry = "khởi động lại máy rồi thử lại"),
        ;

        val fix: String = fix ?: retry
    }

    /** Nhóm lỗi người chơi xử lý được bằng cùng một việc. */
    enum class Kind { USER_FACING, NO_SPACE, NO_PERMISSION, OFFLINE, BROKEN_FILE, MISSING_FILE, OUT_OF_MEMORY, UNKNOWN }

    /** Lớp mã nguồn chính đã ném câu tiếng Việt viết sẵn (chưa cài [UserFacingError]). Đối chiếu theo kiểu, không theo chữ. */
    private val authoredTypes: List<Class<out Throwable>> = listOf(
        vn.aow.monika.library.ArchiveExtractor.PasswordException::class.java,
        vn.aow.monika.library.ArchiveExtractor.NeedsExtractorPackException::class.java,
        vn.aow.monika.library.SaveTransferException::class.java,
        vn.aow.monika.patch.PatchException::class.java,
        vn.aow.monika.patch.PatchPackException::class.java,
        vn.aow.monika.ui.ghep.GhepException::class.java,
        vn.aow.monika.translate.TranslateException::class.java,
        vn.aow.monika.achievements.RaAuthException::class.java,
    )

    private val noSpaceErrno = listOf("ENOSPC", "EDQUOT", "No space left on device", "Disk quota exceeded")
    private val deniedErrno = listOf("EACCES", "EPERM", "EROFS", "Permission denied", "Operation not permitted", "Read-only file system")

    /** Câu cho người chơi. [e] = null coi như lỗi không rõ. */
    fun of(e: Throwable?, action: Action): String {
        val (kind, authored) = classify(e)
        return when (kind) {
            Kind.USER_FACING -> withNextStep(authored.orEmpty(), action)
            Kind.NO_SPACE -> "Máy hết chỗ trống nên chưa ${action.doing} được. Xoá bớt tệp hoặc game không chơi rồi ${action.retry}."
            Kind.NO_PERMISSION -> "Aow Monika chưa được phép đọc hoặc ghi tệp ở đây. Cấp quyền truy cập tệp cho Aow Monika " +
                "(Cài đặt của máy → Ứng dụng → Aow Monika → Quyền) rồi ${action.retry}."
            Kind.OFFLINE ->
                if (action.usesNetwork) "Không kết nối được mạng nên chưa ${action.doing} được. Bật Wi-Fi hoặc dữ liệu di động rồi ${action.retry}."
                else unknown(action)
            Kind.BROKEN_FILE -> "Tệp này bị hỏng hoặc không phải tệp game. Thử tải lại tệp gốc rồi ${action.retry}."
            Kind.MISSING_FILE -> "Không tìm thấy tệp cần dùng (có thể đã bị xoá hoặc chuyển chỗ). Kiểm tra lại tệp rồi ${action.retry}."
            Kind.OUT_OF_MEMORY -> "Máy không đủ bộ nhớ để ${action.doing}. Đóng bớt ứng dụng khác rồi ${action.retry}."
            Kind.UNKNOWN -> unknown(action)
        }
    }

    /** Câu dự phòng khi chỉ biết việc đang làm, không có ngoại lệ (vd. trạng thái lỗi không kèm nguyên nhân). */
    fun unknown(action: Action): String =
        "Có lỗi khi ${action.doing}. ${action.fix.replaceFirstChar { it.uppercase() }}; nếu vẫn lỗi, vào Cài đặt → Nhật ký lỗi để gửi báo lỗi."

    /**
     * Máy không chạy được lõi/engine của hệ máy (thường là chip 32 bit, còn lõi chỉ có bản arm64, vd. 3DS). Mở lại không giúp được:
     * câu nói rõ máy này chưa chơi được hệ đó và việc người chơi làm được. [systemNames] trống = chưa biết hệ máy nào.
     */
    fun deviceNotSupported(systemNames: List<String>, deviceAbi: String): String {
        val is32 = deviceAbi in abi32
        val chip = if (is32) "dùng chip 32 bit" else "dùng loại chip chưa được hỗ trợ"
        val other = if (is32) "điện thoại chip 64 bit" else "điện thoại khác"
        val names = systemNames.filter { it.isNotBlank() }.distinct()
        return if (names.isEmpty()) "Máy của bạn $chip nên chưa chạy được phần này. Hãy dùng $other, hoặc chọn game hệ máy khác."
        else "Máy của bạn $chip nên chưa chơi được game ${names.joinToString(" / ")}. Hãy chơi game này trên $other, hoặc chọn game hệ máy khác."
    }

    private val abi32 = setOf("armeabi-v7a", "armeabi", "x86")

    /** Phân loại theo kiểu ngoại lệ trên cả chuỗi `cause`. Trả về nhóm và (nếu có) câu tiếng Việt viết sẵn. */
    fun classify(e: Throwable?): Pair<Kind, String?> {
        val chain = generateSequence(e) { it.cause.takeIf { c -> c !== it } }.take(8).toList()
        chain.firstOrNull { isAuthored(it) }?.message?.trim()?.takeIf { it.isNotEmpty() }?.let { return Kind.USER_FACING to it }
        for (t in chain) {
            val msg = t.message.orEmpty()
            // ErrnoException của Android không kế thừa IOException; tên lớp hệ thống không bị R8 đổi.
            val io = t is IOException || t.javaClass.name == "android.system.ErrnoException"
            when {
                t is OutOfMemoryError -> return Kind.OUT_OF_MEMORY to null
                io && noSpaceErrno.any { msg.contains(it) } -> return Kind.NO_SPACE to null
                // Kho tệp của Android (MediaProvider) hết chỗ thì ném lỗi cơ sở dữ liệu thay cho ENOSPC (#742).
                t.javaClass.name == "android.database.sqlite.SQLiteFullException" -> return Kind.NO_SPACE to null
                t is SecurityException || t is AccessDeniedException -> return Kind.NO_PERMISSION to null
                io && deniedErrno.any { msg.contains(it) } -> return Kind.NO_PERMISSION to null
                t is UnknownHostException || t is ConnectException || t is NoRouteToHostException ||
                    t is InterruptedIOException || t is SSLException || t is SocketException -> return Kind.OFFLINE to null
                t is NoSuchFileException || t is FileNotFoundException -> return Kind.MISSING_FILE to null
                t is java.util.zip.ZipException || t is DataFormatException || t is EOFException ||
                    t is net.lingala.zip4j.exception.ZipException -> return Kind.BROKEN_FILE to null
            }
        }
        return Kind.UNKNOWN to null
    }

    private fun isAuthored(t: Throwable): Boolean = t is UserFacingError || authoredTypes.any { it.isInstance(t) }

    /** Câu viết sẵn đôi khi chỉ nói chuyện gì xảy ra: thêm bước tiếp theo nếu câu chưa chỉ việc phải làm. */
    private fun withNextStep(text: String, action: Action): String {
        val lower = text.lowercase()
        val hasStep = nextStepWords.any { lower.contains(it) }
        if (hasStep) return text
        val sentence = text.trimEnd().let { if (it.endsWith('.') || it.endsWith('!') || it.endsWith('?')) it else "$it." }
        return "$sentence ${action.fix.replaceFirstChar { it.uppercase() }}."
    }

    /** Từ chỉ việc làm tiếp trong câu tiếng Việt do đội tự viết (không phải chữ hệ thống). */
    private val nextStepWords = listOf("thử lại", "hãy ", "bấm", "kiểm tra", "nhập ", "chọn ", "mở lại", "mở menu", "đăng nhập", "tải lại", "thoát", "vào ")
}
