package vn.aow.monika.ghep

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import net.lingala.zip4j.ZipFile
import net.sf.sevenzipjbinding.SevenZipNativeInitializationException
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.ExtractProgress
import vn.aow.monika.library.MultiPart
import vn.aow.monika.library.SevenZipNative
import vn.aow.monika.ui.ghep.GhepException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * ROM nén (zip/rar/7z) cho luồng ghép: xem trong tệp nén có tệp đúng cỡ không, rồi giải ra thư mục tạm để
 * [vn.aow.monika.patch.RomIndex] băm tệp bên trong. Tệp của người chơi không bị đụng.
 */
internal object RomArchive {
    /** Tên tệp nén mà [uri] trỏ tới, hoặc null nếu đó là thư mục hay tệp thường. */
    fun archiveName(context: Context, uri: Uri): String? {
        val name = when (uri.scheme) {
            "file" -> uri.path?.let(::File)?.takeIf { it.isFile }?.name
            "content" -> if (runCatching { DocumentsContract.isTreeUri(uri) }.getOrDefault(false)) null else displayName(context, uri)
            else -> null
        } ?: return null
        return name.takeIf { ArchiveExtractor.isArchiveName(it) }
    }

    /**
     * [file] có tệp nào [accept] nhận không, chỉ đọc danh sách. Null = không xem trước được (thiếu bộ 7-Zip,
     * mật khẩu che cả tên tệp, tệp hỏng).
     */
    fun mayContain(file: File, passwords: List<String>, accept: (name: String, size: Long) -> Boolean): Boolean? = try {
        if (file.extension.equals("zip", ignoreCase = true)) {
            ZipFile(file).fileHeaders.any { !it.isDirectory && accept(it.fileName, it.uncompressedSize) }
        } else {
            SevenZipNative.entries(file, passwords)?.any { (name, size) -> accept(name, size) }
        }
    } catch (e: SevenZipNativeInitializationException) { // diag: bỏ qua — máy không khởi tạo được 7-Zip, như dưới.
        null
    } catch (e: IOException) { // diag: bỏ qua — null để nơi gọi tự quyết (giải thử hoặc bỏ qua kèm ghi chú).
        null
    } catch (e: UnsatisfiedLinkError) { // diag: bỏ qua — máy không nạp được 7-Zip, như trên.
        null
    } catch (e: RuntimeException) { // diag: bỏ qua — tệp nén dị dạng, như trên.
        null
    }

    /** Giải nén [uri] (tên [name]) vào [work] (thư mục mới, chưa có). Trả thư mục chứa các tệp đã giải. */
    fun unpack(context: Context, uri: Uri, name: String, work: File, passwords: List<String>, progress: ExtractProgress): File {
        if (MultiPart.parse(name) != null) {
            throw GhepException("Tệp nén chia nhiều phần: hãy thêm đủ các phần vào Thư viện để giải nén, rồi bấm Quét lại.")
        }
        val ext = name.substringAfterLast('.').lowercase()
        val out = File(work, "ra")
        var copy: File? = null
        try {
            if (!out.mkdirs()) throw IOException("Không tạo được thư mục tạm")
            val source = if (uri.scheme == "file") {
                File(requireNotNull(uri.path))
            } else {
                val tmp = File(work, "tep.$ext").also { copy = it }
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Không mở được tệp")
                input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                tmp
            }
            ArchiveExtractor.extract(source, out, passwords, progress)
            return out
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArchiveExtractor.PasswordException) {
            work.deleteRecursively()
            throw GhepException("Tệp nén có mật khẩu Monika chưa biết. Hãy thêm tệp vào Thư viện để nhập mật khẩu và giải nén, rồi bấm Quét lại.")
        } catch (e: ArchiveExtractor.NeedsExtractorPackException) {
            work.deleteRecursively()
            throw GhepException(e.message ?: "Chưa giải nén được tệp này.")
        } catch (e: IOException) {
            work.deleteRecursively()
            Diagnostics.opFail(context, Diagnostics.Op.PATCH_ROM, "giai-nen", e, ext)
            throw GhepException("Không giải nén được tệp này. Kiểm tra tệp và dung lượng trống rồi thử lại.")
        } finally {
            copy?.delete()
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/**
 * Trần chép tệp nén của thư mục chọn qua trình chọn tệp (phải chép ra mới đọc được danh sách): mỗi lượt quét
 * tối đa [files] tệp và tổng [bytes] byte, để thư mục đầy game nén không bị chép hết.
 */
internal class CopyBudget(private var files: Int, private var bytes: Long) {
    /** Chép [input] sang [out]. False = vượt trần (tệp đích dở dang, nơi gọi xóa). [size] là cỡ khai báo, -1 = không biết. */
    fun copy(input: InputStream, out: OutputStream, size: Long): Boolean {
        if (files <= 0 || size > bytes) return false
        files--
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return true
            if (n > bytes) { bytes = 0; return false }
            bytes -= n
            out.write(buf, 0, n)
        }
    }
}
