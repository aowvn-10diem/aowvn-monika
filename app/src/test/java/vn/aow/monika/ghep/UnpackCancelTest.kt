package vn.aow.monika.ghep

import org.junit.Assert.assertThrows
import org.junit.Test
import vn.aow.monika.library.ArchiveExtractor
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException

/** "Dừng quét" lúc đang giải nén: hàm tiến độ ném lỗi hủy, bộ giải phải trả đúng lỗi đó chứ không thử bộ giải khác. */
class UnpackCancelTest {
    @Test fun `huy giua luc giai zip thi dung ngay`() {
        val dir = File.createTempFile("huy", "").apply { delete(); mkdirs() }
        val zip = File(dir, "a.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            repeat(3) { z.putNextEntry(ZipEntry("$it.bin")); z.write(ByteArray(1000)); z.closeEntry() }
        }
        assertThrows(CancellationException::class.java) {
            ArchiveExtractor.extract(zip, File(dir, "ra"), emptyList(), progress = { throw CancellationException("dung") })
        }
        dir.deleteRecursively()
    }
}
