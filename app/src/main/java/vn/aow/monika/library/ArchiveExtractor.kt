package vn.aow.monika.library

import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Báo tiến độ giải nén 0..100 (chỉ gọi khi % đổi). */
fun interface ExtractProgress {
    fun update(percent: Int)
}

/**
 * Bước nhỏ bên trong một lần giải nén (V207). Báo cáo `op-fail` chỉ ghi một bước — bước cuối cùng trước khi lỗi —
 * nên mỗi bộ giải phải điểm tên việc đang làm: mở tệp, đọc danh sách, thử mật khẩu, ghi ra đích, dọn tạm.
 * Nhờ vậy đọc báo cáo là biết hỏng ở đâu, không chỉ biết "giai-nen:rar".
 */
fun interface ExtractStage {
    fun at(stage: String)
}

/**
 * Giải nén zip / rar (cả RAR5) / 7z. Không còn libarchive (tiết kiệm ~2 MB APK):
 * - .zip → zip4j (Java thuần; ZipCrypto + AES, mật khẩu thử lần lượt).
 * - rar / 7z / zip lạ → 7-Zip native (gói tải khi cần, xem SevenZipNative) → lỗi thì 7z có bộ giải thuần Java.
 */
object ArchiveExtractor {
    val EXTENSIONS = setOf("zip", "rar", "7z")

    class PasswordException(message: String) : IOException(message)

    /**
     * Máy chưa có gói 7-Zip và không tải được (thường là mất mạng): luồng bình thường, có thông điệp hướng dẫn
     * cho người chơi → nơi gọi khai báo `expected` để chỉ ghi vệt, không lập báo cáo `op-fail`.
     */
    class NeedsExtractorPackException(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * Bộ nhiều phần còn thiếu phần (đang tải dở là chuyện thường): không phải sai mật khẩu, cũng không phải file hỏng
     * → nơi gọi chờ phần tiếp theo và chỉ ghi vệt, không lập báo cáo `op-fail`.
     */
    class MissingPartException(cause: Throwable? = null) :
        IOException("Bộ file nén còn thiếu phần. Hãy tải đủ các phần rồi thử lại.", cause), vn.aow.monika.ui.UserFacingError

    /** Biết trước là không đủ chỗ (so cỡ sau giải nén với chỗ trống): dừng trước khi ghi, không làm đầy máy người chơi. */
    class NoSpaceException(need: Long, free: Long) :
        IOException("Máy thiếu chỗ trống: cần khoảng ${(need + MEGABYTE - 1) / MEGABYTE} MB, còn ${free / MEGABYTE} MB. Xoá bớt tệp hoặc game không chơi rồi thử lại."),
        vn.aow.monika.ui.UserFacingError, vn.aow.monika.diag.KnownFailure {
        override val expected get() = true
        override val diagCode: String? get() = null
    }

    /**
     * Tệp đuôi .zip mà không bộ giải nào đọc được, đã biết hỏng kiểu gì (#980).
     * - Không phải file nén (trang web lưu nhầm, tệp đổi đuôi): tệp của người chơi sai → chỉ ghi vệt.
     * - Zip bị cụt: có thể do chính app tải thiếu → vẫn lập báo cáo, kèm mã `zip-cut` để tách nhóm.
     */
    class BrokenArchiveException private constructor(message: String, override val expected: Boolean, override val diagCode: String, cause: Throwable) :
        IOException(message, cause), vn.aow.monika.ui.UserFacingError, vn.aow.monika.diag.KnownFailure {
        companion object {
            fun notArchive(cause: Throwable) = BrokenArchiveException(
                "Tệp này không phải file nén dù có đuôi .zip. Hãy tải lại tệp gốc rồi thử lại.", true, "khong-phai-file-nen", cause)
            fun cut(cause: Throwable) = BrokenArchiveException(
                "File nén bị hỏng hoặc tải thiếu. Hãy tải lại tệp gốc rồi thử lại.", false, "zip-cut", cause)
        }
    }

    private const val MEGABYTE = 1024L * 1024

    /** Câu cho người chơi bản Google Play khi gặp .rar/.7z mà không có thư viện 7-Zip. */
    const val PLAY_NO_RAR_7Z = "Bản Google Play chưa mở được tệp .rar/.7z. Hãy giải nén trên máy tính hoặc dùng tệp .zip."

    /** Bản Google Play (flavor `play` đặt APK_DOWNLOAD_ALLOWED = false) không đóng/tải thư viện 7-Zip. */
    internal val isPlayBuild: Boolean = !vn.aow.monika.BuildConfig.APK_DOWNLOAD_ALLOWED

    /** Lỗi báo người chơi khi 7-Zip native không dùng được (và bộ giải 7z thuần Java cũng không giải được). */
    internal fun extractorUnavailable(e7: Throwable, play: Boolean = isPlayBuild): IOException = when {
        // Bản Google Play không có thư viện 7-Zip: tải lại không giúp được, nói thẳng cách khác (luồng bình thường, không lập op-fail).
        play -> NeedsExtractorPackException(PLAY_NO_RAR_7Z, e7)
        // Chỉ "chưa tải được gói" (mất mạng) mới là luồng bình thường; lib nạp lỗi/bản sai ABI vẫn là lỗi thật.
        e7 is SevenZipNative.PackUnavailableError ->
            NeedsExtractorPackException("Chưa giải nén được: cần tải bộ giải nén (kiểm tra mạng) rồi thử lại.", e7)
        else -> vn.aow.monika.ui.UserFacingIOException("Chưa giải nén được: cần tải bộ giải nén (kiểm tra mạng) rồi thử lại.", e7)
    }

    fun isArchive(file: File) = isArchiveName(file.name)

    /** Như [isArchive] nhưng chỉ theo tên: dùng khi chưa có tệp (chọn từ máy) mà vẫn phải biết là gói nén. */
    fun isArchiveName(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS || MultiPart.parse(name) != null

    fun extract(source: File, target: File, passwords: List<String>, progress: ExtractProgress? = null, stage: ExtractStage? = null) =
        extractParts(listOf(source), target, passwords, progress, stage)

    /** 1 file, hoặc file nén chia nhiều phần (part1.rar, part2.rar… / .7z.001, .002…) theo đúng thứ tự. */
    fun extractParts(parts: List<File>, target: File, passwords: List<String>, progress: ExtractProgress? = null, stage: ExtractStage? = null) {
        requireSources(parts, stage)
        target.mkdirs()
        var zipError: Throwable? = null
        // zip thường: bộ giải Java nhanh, không cần tải thêm gì.
        if (parts.size == 1 && parts[0].extension.equals("zip", ignoreCase = true)) {
            // diag: bỏ qua — lỗi giữ lại để rơi về 7-Zip (PasswordException ném lại) ngay dưới.
            val e = runCatching { ZipExtractor.extract(parts[0], target, passwords, progress, stage) }.exceptionOrNull() ?: return
            clearExtractTarget(target, stage)
            // Hàm tiến độ ném lỗi hủy để dừng giải: đừng rơi sang bộ giải khác.
            // Hết chỗ thì bộ giải nào cũng hỏng (và gói 7-Zip cũng không tải về được): báo đúng nguyên nhân ngay.
            if (e is PasswordException || e is CancellationException || isNoSpace(e)) throw e
            // zip lạ mà zip4j không đọc được (nén kiểu hiếm, hỏng nhẹ…) → thử 7-Zip.
            zipError = e
        }
        // diag: bỏ qua — lỗi được đổi thành NeedsExtractorPackException/IOException cho tầng trên, không nuốt.
        val e7 = runCatching { SevenZipNative.extract(parts, target, passwords, progress, stage) }.exceptionOrNull() ?: return
        clearExtractTarget(target, stage)
        if (e7 is PasswordException || e7 is CancellationException || isNoSpace(e7)) throw e7
        // Không bộ giải nào đọc được tệp .zip: xem chính tệp đó hỏng kiểu gì để nói đúng với người chơi.
        zipError?.let { brokenZip(parts[0], it) }?.let { throw it }
        // 7-Zip native không nạp/tải được (máy lạ, mất mạng) và là 7z → bộ giải 7z thuần Java.
        if (e7 is UnsatisfiedLinkError || e7 is net.sf.sevenzipjbinding.SevenZipNativeInitializationException) {
            if (is7z(parts.first())) {
                try {
                    SevenZipExtractor.extract(parts, target, passwords, progress, stage)
                    return
                } catch (e3: IOException) { // diag: bỏ qua — PasswordException ném lại, lỗi khác đổi thành thông báo cho người chơi ngay dưới.
                    clearExtractTarget(target, stage)
                    if (e3 is PasswordException || isNoSpace(e3)) throw e3
                }
            }
            // .zip hỏng mà máy không có 7-Zip: báo lỗi của chính tệp zip, đừng bảo người chơi đi kiểm tra mạng.
            zipError?.takeUnless { ZipExtractor.needsOtherExtractor(it) }?.let { throw it }
            throw extractorUnavailable(e7)
        }
        throw if (e7 is IOException) e7 else IOException("Không giải nén được: ${e7.message}", e7)
    }

    /** Zip hỏng kiểu nào, dựa trên dấu đầu tệp và mục lục cuối tệp; `null` = cấu trúc còn đủ, hỏng vì lý do khác. */
    internal fun brokenZip(file: File, cause: Throwable): BrokenArchiveException? = try {
        java.io.RandomAccessFile(file, "r").use { f ->
            val head = ByteArray(minOf(4L, f.length()).toInt()).also { f.readFully(it) }
            // Mục lục zip ("PK\5\6") nằm trong 22 byte cuối, cộng tối đa 65535 byte ghi chú.
            val tail = ByteArray(minOf(22L + 0xFFFF, f.length()).toInt()).also { f.seek(f.length() - it.size); f.readFully(it) }
            val hasDirectory = (0..tail.size - 4).any { i -> ZIP_END.indices.all { tail[i + it] == ZIP_END[it] } }
            when {
                hasDirectory -> null
                head.startsWith(0x50, 0x4B) -> BrokenArchiveException.cut(cause)
                // .rar/.7z đổi đuôi thành .zip: bộ giải 7-Zip lo, lỗi của nó mới là lỗi thật.
                head.startsWith(0x52, 0x61, 0x72, 0x21) || head.startsWith(0x37, 0x7A, 0xBC, 0xAF) -> null
                else -> BrokenArchiveException.notArchive(cause)
            }
        }
    } catch (e: IOException) { // diag: bỏ qua — không đọc được tệp để xem thì giữ nguyên lỗi gốc của bộ giải.
        null
    }

    private val ZIP_END = byteArrayOf(0x50, 0x4B, 5, 6)

    private fun ByteArray.startsWith(vararg magic: Int): Boolean =
        size >= magic.size && magic.indices.all { this[it] == magic[it].toByte() }

    /**
     * File nén đã biến mất (bị xoá/dời giữa chừng): nói rõ cho người chơi và ghi đúng bước, thay vì
     * `FileNotFoundException` từ bên trong bộ giải (#775).
     */
    internal fun requireSources(parts: List<File>, stage: ExtractStage?) {
        if (parts.all { it.isFile }) return
        stage?.at("mat-file-nen")
        throw vn.aow.monika.ui.UserFacingIOException("File nén không còn trên máy. Hãy tải hoặc thêm lại file rồi thử.")
    }

    /** Hết chỗ trống: biết trước ([NoSpaceException]) hoặc hệ điều hành báo khi đang ghi. */
    internal fun isNoSpace(e: Throwable?): Boolean = e is NoSpaceException ||
        vn.aow.monika.ui.UserErrorText.classify(e).first == vn.aow.monika.ui.UserErrorText.Kind.NO_SPACE

    /**
     * Dừng trước khi ghi nếu [need] byte không vừa chỗ trống của [target]. `usableSpace` = 0 nghĩa là hệ thống không
     * trả lời được → không chặn, lỗi ghi thật (nếu có) sẽ báo sau.
     */
    internal fun requireSpace(target: File, need: Long, stage: ExtractStage?) {
        val free = target.usableSpace
        if (free !in 1 until need) return
        stage?.at("thieu-cho-trong")
        throw NoSpaceException(need, free)
    }

    fun is7z(file: File): Boolean {
        val n = file.name.lowercase()
        return n.endsWith(".7z") || Regex("""\.7z\.\d{3}$""").containsMatchIn(n)
    }

    /**
     * Dọn phần đã ghi dở trong [target]. Chỉ đánh dấu bước `don-tam` khi **chính việc dọn** hỏng:
     * đánh dấu vô điều kiện sẽ đè lên bước đang hỏng (bước sau thắng) và báo cáo mất thông tin.
     */
    internal fun clearExtractTarget(target: File, stage: ExtractStage?) {
        val failed = target.listFiles()?.any { !it.deleteRecursively() } == true
        if (failed) stage?.at("don-tam")
    }

    /** Gọi [ExtractProgress] chỉ khi % tăng, tránh cập nhật thông báo quá dày. */
    internal class Tracker(private val progress: ExtractProgress?) {
        private var last = -1
        fun set(percent: Long) {
            val p = percent.coerceIn(0, 100).toInt()
            if (p > last) { last = p; progress?.update(p) }
        }
    }

}
