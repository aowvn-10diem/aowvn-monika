package vn.aow.monika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.SevenZipExtractor
import java.io.File

/** 7z có mật khẩu (libarchive không giải được) → SevenZipExtractor. */
class SevenZipTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun res(name: String) = File(javaClass.getResource("/7z/$name")!!.toURI())

    private fun check(dir: File) {
        assertEquals("Xin chào AowVN", File(dir, "đọc tôi.txt").readText())
        assertEquals(220000L, File(dir, "Trò chơi/game.nds").length())
    }

    @Test fun passwordFromList() {
        val out = tmp.newFolder()
        val seen = mutableListOf<Int>()
        SevenZipExtractor.extract(listOf(res("pass.7z")), out, listOf("sai", "aowvn.org"), progress = { seen += it })
        check(out)
        assertEquals(100, seen.last())
        assertTrue("% phải tăng dần", seen.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun encryptedHeader() {
        val out = tmp.newFolder()
        SevenZipExtractor.extract(listOf(res("pass-header.7z")), out, listOf("aowvn.org"))
        check(out)
    }

    @Test fun plainWithoutPassword() {
        val out = tmp.newFolder()
        SevenZipExtractor.extract(listOf(res("plain.7z")), out, emptyList())
        check(out)
    }

    @Test fun splitVolumes() {
        val out = tmp.newFolder()
        SevenZipExtractor.extract(listOf(res("split.7z.001"), res("split.7z.002")), out, listOf("aowvn.org"))
        check(out)
    }

    @Test fun wrongPasswordLeavesNothing() {
        val out = tmp.newFolder()
        try {
            SevenZipExtractor.extract(listOf(res("pass.7z")), out, listOf("sai-1", "sai-2"))
            fail("phải báo sai mật khẩu")
        } catch (e: ArchiveExtractor.PasswordException) {
            assertTrue(e.message!!.contains("mật khẩu"))
        }
        assertEquals(0, out.listFiles()!!.size)
    }

    @Test fun missingPassword() {
        try {
            SevenZipExtractor.extract(listOf(res("pass.7z")), tmp.newFolder(), emptyList())
            fail()
        } catch (e: ArchiveExtractor.PasswordException) {
            assertTrue(e.message!!.contains("có mật khẩu"))
        }
    }

    // V207: báo cáo chỉ giữ bước cuối; bước đó phải là bước đang hỏng thật, không phải bước dọn/ghi hộ.
    @Test fun successfulExtractEndsOnTheWritingStage() {
        val out = tmp.newFolder()
        val stages = mutableListOf<String>()

        SevenZipExtractor.extract(listOf(res("plain.7z")), out, emptyList(), stage = { stages += it })

        check(out)
        assertEquals("bước cuối của lần giải nén thành công: $stages", "ghi-ra-dich", stages.last())
    }

    @Test fun brokenArchiveStopsAtOpeningOrListing() {
        val broken = File(tmp.newFolder(), "hong.7z").apply { writeBytes("day khong phai file 7z".toByteArray()) }
        val stages = mutableListOf<String>()

        val e = runCatching {
            SevenZipExtractor.extract(listOf(broken), tmp.newFolder(), emptyList(), stage = { stages += it })
        }.exceptionOrNull()

        assertTrue("tệp rác phải hỏng: $e", e is java.io.IOException)
        assertTrue(
            "bước cuối phải là mở tệp hoặc đọc danh sách: $stages",
            stages.last() == "mo-tep" || stages.last() == "doc-danh-sach",
        )
    }

    @Test fun pathTraversalEntryStopsAtNameCheck() {
        val archive = File(tmp.newFolder(), "thoat.7z")
        val src = File(tmp.newFolder(), "x.txt").apply { writeText("x") }
        org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(archive).use { z ->
            z.putArchiveEntry(z.createArchiveEntry(src, "../thoat.txt"))
            z.write("x".toByteArray())
            z.closeArchiveEntry()
        }
        val stages = mutableListOf<String>()

        val e = runCatching {
            SevenZipExtractor.extract(listOf(archive), tmp.newFolder(), emptyList(), stage = { stages += it })
        }.exceptionOrNull()

        assertTrue("tên thoát thư mục phải bị chặn: $e", e is java.io.IOException)
        assertEquals("bước cuối phải là kiểm tên, không phải ghi: $stages", "kiem-ten-tep", stages.last())
    }

    // Khoá **thứ tự**: hỏng giữa chừng (khối dữ liệu đầu không giải được vì sai mật khẩu) phải dừng ở bước
    // đọc danh sách, không được báo bước ghi. Đảo `ghi-ra-dich` lên trước `zip.read` là ca này đỏ.
    @Test fun wrongPasswordStopsAtListingNotWriting() {
        val stages = mutableListOf<String>()

        val e = runCatching {
            SevenZipExtractor.extract(listOf(res("pass.7z")), tmp.newFolder(), listOf("sai-1"), stage = { stages += it })
        }.exceptionOrNull()

        assertTrue("sai mật khẩu vẫn là luồng báo người chơi nhập lại: $e", e is ArchiveExtractor.PasswordException)
        assertEquals("hỏng giữa chừng phải dừng ở bước đọc: $stages", "doc-danh-sach", stages.last())
        assertTrue("không được báo bước ghi: $stages", "ghi-ra-dich" !in stages)
    }

    @Test fun detect7z() {
        assertTrue(ArchiveExtractor.is7z(File("Game.7z")))
        assertTrue(ArchiveExtractor.is7z(File("Game.7Z.001")))
        assertTrue(!ArchiveExtractor.is7z(File("Game.part1.rar")))
    }
}
