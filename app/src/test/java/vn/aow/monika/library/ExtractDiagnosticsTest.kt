package vn.aow.monika.library

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #709: báo cáo `op:giai-nen` không nói được hỏng ở đâu (bộ giải nào, lý do gì).
 * Tệp 7z hỏng từng bị báo thành "file có mật khẩu" → người chơi nhập mật khẩu mãi, và vì là lỗi
 * "mong đợi" nên không có báo cáo nào để đọc.
 */
class ExtractDiagnosticsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun corrupt7z(): File = File(tmp.newFolder(), "hong.7z").apply {
        writeBytes(ByteArray(5000) { (it * 7).toByte() })
    }

    private fun truncated7z(): File {
        val all = File(javaClass.getResource("/7z/plain.7z")!!.toURI()).readBytes()
        return File(tmp.newFolder(), "cut.7z").apply { writeBytes(all.copyOf(all.size / 2)) }
    }

    @Test fun tep7zHongBaoHongChuKhongBaoCoMatKhau() {
        try {
            SevenZipExtractor.extract(listOf(corrupt7z()), tmp.newFolder(), emptyList())
            fail("file 7z hỏng phải báo lỗi")
        } catch (e: ArchiveExtractor.PasswordException) {
            fail("file hỏng không phải chuyện mật khẩu, nhưng báo: ${e.message}")
        } catch (e: java.io.IOException) {
            assertTrue("câu lỗi phải nói file hỏng: ${e.message}", e.message.orEmpty().contains("hỏng"))
        }
    }

    @Test fun tep7zTaiThieuBaoHongChuKhongBaoCoMatKhau() {
        try {
            SevenZipExtractor.extract(listOf(truncated7z()), tmp.newFolder(), emptyList())
            fail("file 7z tải thiếu phải báo lỗi")
        } catch (e: ArchiveExtractor.PasswordException) {
            fail("file tải thiếu không phải chuyện mật khẩu, nhưng báo: ${e.message}")
        } catch (e: java.io.IOException) {
            assertTrue("câu lỗi phải nói file hỏng: ${e.message}", e.message.orEmpty().contains("hỏng"))
        }
    }

    @Test fun baoCaoBietBoGiaiDangChay() {
        val zip = File(tmp.newFolder(), "game.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("game.nds"))
            z.write("rom".toByteArray())
            z.closeEntry()
        }
        val steps = mutableListOf<String>()
        ArchiveExtractor.extract(zip, tmp.newFolder(), emptyList(), null) { steps += it }
        org.junit.Assert.assertEquals("phải ghi tên bộ giải đang chạy", listOf("zip4j"), steps)
    }

    @Test fun tep7zCoMatKhauVanBaoDungLaMatKhau() {
        val zip = File(javaClass.getResource("/7z/pass.7z")!!.toURI())
        try {
            SevenZipExtractor.extract(listOf(zip), tmp.newFolder(), emptyList())
            fail("file có mật khẩu phải xin mật khẩu")
        } catch (e: ArchiveExtractor.PasswordException) {
            assertTrue("phải nói đúng là cần mật khẩu: ${e.message}", e.message.orEmpty().contains("mật khẩu"))
        }
    }
}
