package vn.aow.monika.library

import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.IArchiveOpenCallback
import net.sf.sevenzipjbinding.IArchiveOpenVolumeCallback
import net.sf.sevenzipjbinding.ICryptoGetTextPassword
import net.sf.sevenzipjbinding.IInStream
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import vn.aow.monika.ui.FlavorText
import vn.aow.monika.ui.UserFacingIOException

/**
 * Giải nén bằng 7-Zip (thư viện native, 7-Zip-JBinding 16.02): RAR/RAR5 **có mật khẩu** (kể cả mã hóa tên file),
 * RAR nhiều phần, 7z AES… — những thứ libarchive không làm được. Dùng khi libarchive báo lỗi.
 */
object SevenZipNative {

    /**
     * Gói 7-Zip chưa có trên máy và không tải được (thường là mất mạng / chưa mở mạng lần đầu).
     * Vẫn là `UnsatisfiedLinkError` để [ArchiveExtractor] rơi về bộ giải thuần Java; khác biệt ở chỗ đây là
     * luồng bình thường, không phải lỗi app.
     */
    class PackUnavailableError(message: String) : UnsatisfiedLinkError(message)

    @Volatile private var inited = false

    private fun init() {
        if (inited) return
        synchronized(this) {
            if (inited) return
            // Nạp thẳng lib7-Zip-JBinding.so rồi khởi tạo; không dùng initSevenZipFromPlatformJAR
            // (cách đó tìm file .properties trong classpath, không chắc có trong APK).
            try {
                System.loadLibrary("7-Zip-JBinding") // bản cũ/bản đóng sẵn trong APK
                // diag: bỏ qua lỗi nạp lib có sẵn — chuyển sang gói tải khi cần (xử lý ngay dưới).
            } catch (_: UnsatisfiedLinkError) {
                // Bản nhẹ: thư viện nằm trong gói tải khi cần (config.modules.sevenzip), tải ngay nếu chưa có.
                // V212: phần tải/nạp gói tách theo flavor ([SevenZipPack]); bản Play không tải mã nên báo không có gói.
                try {
                    SevenZipPack.load()
                    // diag: bỏ qua lỗi gói tại đây — đổi thành PackUnavailableError để ArchiveExtractor phân loại.
                } catch (e: java.io.IOException) {
                    throw PackUnavailableError("Gói 7-Zip chưa tải được: ${e.message}") // ArchiveExtractor rơi về bộ giải thuần Java
                }
            }
            SevenZip.initLoadedLibraries()
            inited = true
        }
    }

    /** [parts]: 1 file, hoặc các phần của file nén nhiều phần (phần đầu tiên đứng trước). */
    fun extract(parts: List<File>, target: File, passwords: List<String>, progress: ExtractProgress? = null, stage: ExtractStage? = null) {
        stage?.at("nap-thu-vien")
        init()
        val candidates = listOf<String?>(null) + passwords.filter { it.isNotEmpty() }.distinct()
        var sawPassword = false
        for (pw in candidates) {
            when (val r = tryOnce(parts, target, pw, progress, stage)) {
                Result.OK -> return
                Result.NEED_PASSWORD -> {
                    sawPassword = true
                    stage?.at("mat-khau-sai")
                    ArchiveExtractor.clearExtractTarget(target, stage)
                }
                is Result.Error -> {
                    ArchiveExtractor.clearExtractTarget(target, stage)
                    throw r.error
                }
            }
        }
        throw ArchiveExtractor.PasswordException(
            if (sawPassword && candidates.size > 1) "Sai mật khẩu file nén. Hãy nhập đúng mật khẩu${FlavorText.PASSWORD_AT_END}."
            else "File nén có mật khẩu. Hãy nhập mật khẩu${FlavorText.PASSWORD_AT_END}."
        )
    }

    /**
     * Danh sách (tên, cỡ sau giải nén) trong [file] mà không giải ra. Null = không đọc được danh sách
     * (mã hóa tên mà không mật khẩu nào đúng, tệp hỏng).
     */
    fun entries(file: File, passwords: List<String>): List<Pair<String, Long>>? {
        init()
        for (pw in listOf<String?>(null) + passwords.filter { it.isNotEmpty() }.distinct()) {
            val volumes = VolumeCallback(listOf(file), pw)
            try {
                val first = volumes.getStream(file.name) ?: return null
                SevenZip.openInArchive(null, first, volumes).use { a ->
                    return (0 until a.numberOfItems).filter { a.getProperty(it, PropID.IS_FOLDER) != true }.map {
                        (a.getProperty(it, PropID.PATH) as? String).orEmpty() to (a.getProperty(it, PropID.SIZE) as? Long ?: -1L)
                    }
                }
            } catch (_: SevenZipException) { // diag: bỏ qua — thử mật khẩu kế, hết thì trả null cho nơi gọi tự quyết.
            } finally {
                volumes.close()
            }
        }
        return null
    }

    private sealed class Result {
        object OK : Result()
        object NEED_PASSWORD : Result()
        class Error(val error: IOException) : Result()
    }

    private fun tryOnce(parts: List<File>, target: File, password: String?, progress: ExtractProgress?, stage: ExtractStage?): Result {
        // Kiểm lại ở đây: tải gói 7-Zip lần đầu có thể mất nhiều phút trước khi mở tệp.
        ArchiveExtractor.requireSources(parts, stage)
        stage?.at("mo-tep")
        target.mkdirs()
        val root = target.canonicalPath + File.separator
        val volumes = VolumeCallback(parts, password)
        try {
            val first = volumes.first() ?: return Result.Error(UserFacingIOException("Không mở được file nén. Hãy tải lại file rồi thử."))
            if (volumes.zipEndMissing()) return Result.Error(ArchiveExtractor.MissingPartException())
            val archive = try {
                SevenZip.openInArchive(null, first, volumes)
            } catch (e: SevenZipException) { // diag: bỏ qua — lỗi mở tệp trả về trong Result.Error, Importer lập báo cáo.
                // Mã hóa cả tên file (rar -hp) mà sai/thiếu mật khẩu → không mở được.
                return when {
                    volumes.askedPassword -> Result.NEED_PASSWORD
                    // Bộ cắt đều thiếu phần cuối thì phần mục lục của tệp nén không có → không mở được.
                    volumes.missingPart || volumes.joined -> Result.Error(ArchiveExtractor.MissingPartException(e))
                    else -> Result.Error(UserFacingIOException("Không đọc được file nén (tệp hỏng hoặc chưa tải xong). Hãy tải lại file rồi thử.", e))
                }
            }
            archive.use { a ->
                stage?.at("doc-danh-sach")
                val need = (0 until a.numberOfItems).filter { a.getProperty(it, PropID.IS_FOLDER) != true }
                    .sumOf { a.getProperty(it, PropID.SIZE) as? Long ?: 0L }
                // Có tệp còn nối sang phần kế mà phần đó không có: chắc chắn thiếu, thử mật khẩu nào cũng vô ích.
                if (volumes.missingPart && (0 until a.numberOfItems).any { a.getProperty(it, PropID.SPLIT_AFTER) == true })
                    return Result.Error(ArchiveExtractor.MissingPartException())
                ArchiveExtractor.requireSpace(target, need, stage)
                val tracker = ArchiveExtractor.Tracker(progress)
                val cb = ExtractCallback(a, target, root, password, tracker)
                stage?.at("ghi-ra-dich")
                try {
                    a.extract(null, false, cb)
                } catch (e: SevenZipException) { // diag: bỏ qua — lỗi giữ trong cb.failure rồi trả về, Importer lập báo cáo.
                    if (cb.failure == null) cb.failure = UserFacingIOException("Không giải nén được file này. Hãy tải lại file rồi thử.", e)
                } finally {
                    cb.closeCurrent()
                }
                // Ghi ra đĩa hỏng thì 7-Zip cũng báo lỗi dữ liệu, giống hệt sai mật khẩu → xét trước.
                cb.writeError?.let { return Result.Error(it) }
                if (cb.wrongPassword) return Result.NEED_PASSWORD
                cb.failure?.let { return Result.Error(if (volumes.missingPart) ArchiveExtractor.MissingPartException(it) else it) }
                tracker.set(100)
                return Result.OK
            }
        } finally {
            volumes.close()
        }
    }

    /** Mở các phần tiếp theo (part2.rar…) khi 7-Zip yêu cầu, và đưa mật khẩu khi mở file mã hóa tên. */
    private class VolumeCallback(private val parts: List<File>, private val password: String?) :
        IArchiveOpenVolumeCallback, IArchiveOpenCallback, ICryptoGetTextPassword {
        private val dir = parts.first().parentFile
        private val byName = parts.associateBy { it.name }
        private val opened = mutableMapOf<String, RandomAccessFile>()
        private var current: String? = null
        var askedPassword = false

        /**
         * 7-Zip hỏi một phần không có trên máy. Chưa chắc là bộ thiếu: bộ RAR cũ không có khối kết thúc thì 7-Zip
         * luôn hỏi thêm một phần sau phần cuối, nên chỉ kết luận thiếu khi còn dấu hiệu khác (tệp nối tiếp, giải lỗi).
         */
        var missingPart = false
            private set

        /** Kể cả khi mới có phần 1: mở riêng tệp `.001` thì 7-Zip chỉ chép lại nửa tệp nén rồi coi là giải xong. */
        val joined = numbered.containsMatchIn(parts.first().name)

        /**
         * Luồng để mở. Bộ cắt đều kiểu `Game.7z.001` không phải định dạng nén riêng: mở từng phần thì 7-Zip chỉ
         * ghép ra lại `Game.7z` chứ không giải ra game, nên nối các phần thành một luồng rồi mở như một tệp.
         */
        fun first(): IInStream? {
            if (!joined) return getStream(parts.first().name)
            current = parts.first().name.substringBeforeLast('.')
            return JoinedInStream(parts.map { f -> opened.getOrPut(f.name) { RandomAccessFile(f, "r") } })
        }

        /**
         * Zip cắt đều chưa có phần cuối. Mục lục của zip nằm ở cuối tệp, nhưng thiếu nó 7-Zip vẫn mở được và giải những gì
         * thấy: cắt đúng ranh giới hai tệp thì mất hẳn tệp sau mà không báo lỗi nào.
         */
        fun zipEndMissing(): Boolean {
            if (!joined || !parts.first().name.contains(".zip.", ignoreCase = true)) return false
            val size = parts.sumOf { it.length() }
            val tail = ByteArray(minOf(size, ZIP_END_MAX).toInt())
            JoinedInStream(parts.map { f -> opened.getOrPut(f.name) { RandomAccessFile(f, "r") } }).apply {
                seek(size - tail.size, IInStream.SEEK_SET)
                read(tail)
            }
            return (0..tail.size - ZIP_END.size).none { at -> ZIP_END.indices.all { tail[at + it] == ZIP_END[it] } }
        }

        override fun getProperty(propID: PropID): Any? = if (propID == PropID.NAME) current else null

        override fun getStream(filename: String): IInStream? {
            val f = byName[filename] ?: File(dir, File(filename).name).takeIf { it.exists() } ?: run {
                missingPart = true
                return null
            }
            current = f.name
            val raf = opened.getOrPut(f.name) { RandomAccessFile(f, "r") }
            raf.seek(0)
            return RandomAccessFileInStream(raf)
        }

        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}

        override fun cryptoGetTextPassword(): String {
            askedPassword = true
            return password ?: ""
        }

        fun close() = opened.values.forEach { runCatching { it.close() } }

        private companion object {
            /** Khối kết thúc zip: 22 byte cộng ghi chú tối đa 65535 byte. */
            const val ZIP_END_MAX = 22L + 65_535
            val ZIP_END = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
            val numbered = Regex("""(?i)\.(?:7z|zip|rar)\.\d{3}$""")
        }
    }

    /** Nối các phần cắt đều thành một luồng liền; không chép ra đĩa nên không tốn thêm chỗ trống. */
    private class JoinedInStream(private val files: List<RandomAccessFile>) : IInStream {
        private val starts = files.runningFold(0L) { sum, f -> sum + f.length() }
        private var position = 0L

        override fun seek(offset: Long, seekOrigin: Int): Long {
            val base = when (seekOrigin) {
                IInStream.SEEK_SET -> 0L
                IInStream.SEEK_CUR -> position
                IInStream.SEEK_END -> starts.last()
                else -> throw SevenZipException("seekOrigin không hợp lệ: $seekOrigin")
            }
            if (base + offset < 0) throw SevenZipException("Vị trí đọc âm")
            position = base + offset
            return position
        }

        override fun read(data: ByteArray): Int {
            var filled = 0
            while (filled < data.size && position < starts.last()) {
                val i = starts.indexOfLast { it <= position }.coerceAtMost(files.lastIndex)
                files[i].seek(position - starts[i])
                val n = files[i].read(data, filled, data.size - filled)
                if (n <= 0) break
                filled += n
                position += n
            }
            return filled
        }

        // Nơi mở ([VolumeCallback]) giữ và đóng các tệp.
        override fun close() {}
    }

    private class ExtractCallback(
        private val archive: net.sf.sevenzipjbinding.IInArchive,
        private val target: File,
        private val root: String,
        private val password: String?,
        private val tracker: ArchiveExtractor.Tracker,
    ) : IArchiveExtractCallback, ICryptoGetTextPassword {
        private var out: FileOutputStream? = null
        private var total = 1L
        var wrongPassword = false
        var failure: IOException? = null

        /** Lỗi ghi ra đĩa (hết chỗ, mất quyền): giữ nguyên ngoại lệ gốc vì 7-Zip chỉ trả về "lỗi dữ liệu". */
        var writeError: IOException? = null
            private set

        override fun setTotal(total: Long) { this.total = total.coerceAtLeast(1) }
        override fun setCompleted(complete: Long) { tracker.set(complete * 100 / total) }

        private var currentIndex = -1

        override fun getStream(index: Int, mode: ExtractAskMode): ISequentialOutStream? {
            closeCurrent()
            currentIndex = index
            if (mode != ExtractAskMode.EXTRACT) return null
            val path = (archive.getProperty(index, PropID.PATH) as? String)?.replace('\\', '/') ?: return null
            val file = File(target, path).canonicalFile
            if (!file.path.startsWith(root)) throw SevenZipException("File nén không hợp lệ: $path")
            if (archive.getProperty(index, PropID.IS_FOLDER) == true) { file.mkdirs(); return null }
            file.parentFile?.mkdirs()
            val stream = writing { FileOutputStream(file) }.also { out = it }
            return ISequentialOutStream { data -> writing { stream.write(data) }; data.size }
        }

        private fun <T> writing(block: () -> T): T = try {
            block()
        } catch (e: IOException) { // diag: bỏ qua — lỗi ghi giữ trong writeError rồi trả về, Importer lập báo cáo.
            if (writeError == null) writeError = e
            throw SevenZipException("Không ghi được ra đĩa", e)
        }

        override fun prepareOperation(mode: ExtractAskMode) {}

        override fun setOperationResult(result: ExtractOperationResult) {
            closeCurrent()
            when (result) {
                ExtractOperationResult.OK -> {}
                ExtractOperationResult.WRONG_PASSWORD, ExtractOperationResult.CRCERROR,
                ExtractOperationResult.DATAERROR -> if (isEncrypted()) wrongPassword = true else if (failure == null) {
                    failure = UserFacingIOException("File nén bị hỏng. Hãy tải lại file rồi thử.", SevenZipException(result.name))
                }
                else -> if (failure == null) {
                    failure = UserFacingIOException("File nén dùng kiểu nén chưa hỗ trợ. Hãy giải nén trên máy tính rồi thêm lại game.", SevenZipException(result.name))
                }
            }
        }

        /** File đang giải có mã hóa không → lỗi dữ liệu nghĩa là sai mật khẩu, không phải file hỏng. */
        private fun isEncrypted() = currentIndex >= 0 && runCatching { archive.getProperty(currentIndex, PropID.ENCRYPTED) == true }.getOrDefault(true)

        override fun cryptoGetTextPassword(): String = password ?: ""

        fun closeCurrent() {
            val stream = out ?: return
            out = null
            // Bộ nhớ chung ghi trễ: hết chỗ có thể chỉ lộ ra lúc đóng tệp. Bỏ qua lỗi này là game thiếu dữ liệu mà vẫn báo xong.
            try {
                stream.close()
            } catch (e: IOException) { // diag: bỏ qua — lỗi ghi giữ trong writeError rồi trả về, Importer lập báo cáo.
                if (writeError == null) writeError = e
            }
        }
    }
}
