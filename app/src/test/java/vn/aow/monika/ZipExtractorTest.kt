package vn.aow.monika

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.ZipExtractor
import java.io.File

class ZipExtractorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun makeZip(method: EncryptionMethod?, password: String?): File {
        val src = tmp.newFolder().also { File(it, "sub").mkdirs() }
        File(src, "game.nds").writeText("rom-bytes")
        File(src, "sub/Tiếng Việt.txt").writeText("xin chào")
        val zip = File(tmp.newFolder(), "g.zip")
        val zf = if (password != null) ZipFile(zip, password.toCharArray()) else ZipFile(zip)
        val p = ZipParameters().apply {
            compressionMethod = CompressionMethod.DEFLATE
            if (method != null) { isEncryptFiles = true; encryptionMethod = method; if (method == EncryptionMethod.AES) aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256 }
        }
        zf.addFolder(File(src, "sub"), p)
        zf.addFile(File(src, "game.nds"), p)
        return zip
    }

    private fun check(out: File) {
        assertEquals("rom-bytes", File(out, "game.nds").readText())
        assertEquals("xin chào", File(out, "sub/Tiếng Việt.txt").readText())
    }

    @Test fun plain() { val out = tmp.newFolder(); val seen = mutableListOf<Int>(); ZipExtractor.extract(makeZip(null, null), out, emptyList(), progress = { seen += it }); check(out); assertEquals(100, seen.last()) }
    @Test fun zipCryptoPasswordFromList() { val out = tmp.newFolder(); ZipExtractor.extract(makeZip(EncryptionMethod.ZIP_STANDARD, "aowvn.org"), out, listOf("sai", "aowvn.org")); check(out) }
    @Test fun aesPasswordFromList() { val out = tmp.newFolder(); ZipExtractor.extract(makeZip(EncryptionMethod.AES, "1"), out, listOf("x", "1")); check(out) }

    @Test fun needsPassword() {
        val out = tmp.newFolder()
        try { ZipExtractor.extract(makeZip(EncryptionMethod.AES, "1"), out, emptyList()); fail() }
        catch (e: ArchiveExtractor.PasswordException) { assertTrue(e.message, e.message!!.contains("có mật khẩu")) }
    }

    @Test fun wrongPasswordLeavesNothing() {
        val out = tmp.newFolder()
        try { ZipExtractor.extract(makeZip(EncryptionMethod.ZIP_STANDARD, "đúng"), out, listOf("sai-1")); fail() }
        catch (e: ArchiveExtractor.PasswordException) { assertTrue(e.message, e.message!!.contains("mật khẩu")) }
        assertEquals(0, out.listFiles()!!.size)
    }

    @Test fun viaArchiveExtractor() { val out = tmp.newFolder(); ArchiveExtractor.extract(makeZip(null, null), out, emptyList()); check(out) }

    // V207: báo cáo `op-fail` chỉ giữ **một** bước — bước cuối trước khi lỗi. Thiếu bước nhỏ thì báo cáo chỉ nói
    // "giai-nen:zip", không biết hỏng ở mở tệp, đọc danh sách, mật khẩu hay ghi ra đích.
    @Test fun stageNamesWherePlainZipFailed() {
        val out = tmp.newFolder()
        val stages = mutableListOf<String>()
        val broken = File(tmp.newFolder(), "hong.zip").apply { writeBytes("day khong phai file zip".toByteArray()) }

        val e = runCatching { ZipExtractor.extract(broken, out, emptyList(), null) { stages += it } }.exceptionOrNull()

        assertTrue("tệp rác phải hỏng", e is java.io.IOException)
        assertTrue("phải ghi bước mở tệp: $stages", stages.contains("mo-tep"))
        assertEquals("bước cuối phải là bước đang hỏng: $stages", "doc-danh-sach", stages.last())
    }

    @Test fun stageNamesPasswordRetry() {
        val out = tmp.newFolder()
        val stages = mutableListOf<String>()

        val e = runCatching {
            ZipExtractor.extract(makeZip(EncryptionMethod.ZIP_STANDARD, "đúng"), out, listOf("sai-1"), null) { stages += it }
        }.exceptionOrNull()

        assertTrue("sai mật khẩu vẫn là luồng báo người chơi nhập lại", e is ArchiveExtractor.PasswordException)
        assertTrue("phải ghi bước thử mật khẩu: $stages", stages.contains("mat-khau-sai"))
    }

    // Đi qua đường thật (ArchiveExtractor → zip4j): bước dọn tạm không được đè bước hỏng. Trước đây mã gọi
    // at("don-tam") vô điều kiện ngay trước khi ném lỗi, nên báo cáo của ca sai mật khẩu chỉ còn "don-tam".
    @Test fun archiveExtractorKeepsPasswordStageInsteadOfCleanup() {
        val out = tmp.newFolder()
        val stages = mutableListOf<String>()

        val e = runCatching {
            ArchiveExtractor.extract(makeZip(EncryptionMethod.ZIP_STANDARD, "đúng"), out, listOf("sai-1"), null) { stages += it }
        }.exceptionOrNull()

        assertTrue("sai mật khẩu vẫn là luồng báo người chơi nhập lại", e is ArchiveExtractor.PasswordException)
        assertEquals("bước cuối phải là bước hỏng thật: $stages", "mat-khau-sai", stages.last())
        assertTrue("dọn tạm không được đè bước hỏng: $stages", "don-tam" !in stages)
    }

    // Entry thư mục không tạo được (chỗ đó đã bị một tệp chiếm): phải báo bước ghi, không phải bước kiểm tên.
    @Test fun failedDirectoryCreationEndsOnTheWritingStage() {
        val out = tmp.newFolder()
        File(out, "sub").writeText("da bi chiem")
        val stages = mutableListOf<String>()

        val e = runCatching { ZipExtractor.extract(makeZip(null, null), out, emptyList(), null) { stages += it } }.exceptionOrNull()

        assertTrue("tạo thư mục hỏng phải ném lỗi: $e", e is java.io.IOException)
        assertEquals("bước cuối phải là bước ghi: $stages", "ghi-ra-dich", stages.last())
    }

    @Test fun successfulExtractEndsOnTheWritingStage() {
        val out = tmp.newFolder()
        val stages = mutableListOf<String>()

        ZipExtractor.extract(makeZip(null, null), out, emptyList(), null) { stages += it }
        check(out)
        assertEquals("bước cuối của lần giải nén thành công phải là bước ghi: $stages", "ghi-ra-dich", stages.last())
    }

    // Đầy đĩa / mất quyền xảy ra bên trong vòng lặp ghi: bước cuối phải là ghi-ra-dich, không phải kiem-ten-tep
    // (trước đây ghi-ra-dich chỉ đặt một lần trước vòng lặp nên không bao giờ là bước cuối).
    @Test fun failedWriteEndsOnTheWritingStage() {
        val out = tmp.newFolder()
        // Chỗ của tệp đã bị một thư mục chiếm: mở luồng ghi ra đó hỏng trên mọi hệ điều hành.
        File(out, "game.nds").mkdirs()
        val stages = mutableListOf<String>()

        val e = runCatching { ZipExtractor.extract(makeZip(null, null), out, emptyList(), null) { stages += it } }.exceptionOrNull()

        assertTrue("ghi hỏng phải ném lỗi: $e", e is java.io.IOException)
        assertEquals("bước cuối phải là bước ghi: $stages", "ghi-ra-dich", stages.last())
    }

    /** zip nén trên Windows tiếng Việt (tên theo Windows-1258, không có cờ UTF-8) từng báo "local file header mismatch". */
    @Test fun tenTepWindows1258GiaiDuoc() {
        val zip = File(tmp.newFolder(), "cu.zip")
        java.util.zip.ZipOutputStream(zip.outputStream(), java.nio.charset.Charset.forName("windows-1258")).use {
            it.putNextEntry(java.util.zip.ZipEntry("Đô rê/bản đẹp.gba".let { n -> java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFC) }
                .replace("ả", "a\u0309").replace("ẹ", "e\u0323")))
            it.write("rom".toByteArray())
            it.closeEntry()
        }
        val out = tmp.newFolder()

        ZipExtractor.extract(zip, out, emptyList())

        val file = out.walk().single { it.isFile }
        assertEquals("rom", file.readText())
        assertEquals("Đô rê/bản đẹp.gba", java.text.Normalizer.normalize(file.relativeTo(out).invariantSeparatorsPath, java.text.Normalizer.Form.NFC))
    }

    @Test fun khongDuChoThiDungTruocKhiGhiVaNoiRo() {
        val dir = tmp.newFolder()
        val full = object : File(dir.path) { override fun getUsableSpace() = 3L }
        val stages = mutableListOf<String>()

        val e = runCatching { ArchiveExtractor.extract(makeZip(null, null), full, emptyList(), stage = { stages += it }) }.exceptionOrNull()

        assertTrue("$e", e is ArchiveExtractor.NoSpaceException)
        assertTrue(e!!.message, e.message!!.contains("Máy thiếu chỗ trống"))
        assertEquals("thieu-cho-trong", stages.last())
        assertEquals(0, dir.listFiles()!!.size)
    }
}
