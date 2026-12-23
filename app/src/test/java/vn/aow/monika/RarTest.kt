package vn.aow.monika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.ghep.RomArchive
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.SevenZipNative
import java.io.File

/** RAR có mật khẩu (lỗi thật trên máy: "kiểu mã hóa chưa hỗ trợ") → 7-Zip native. */
class RarTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun res(name: String) = File(javaClass.getResource("/rar/$name")!!.toURI())

    private fun check(dir: File) {
        assertEquals("Xin chào AowVN", File(dir, "đọc tôi.txt").readText())
        assertEquals(220000L, File(dir, "Trò chơi/game.nds").length())
    }

    @Test fun rar5Password() {
        val out = tmp.newFolder()
        val seen = mutableListOf<Int>()
        SevenZipNative.extract(listOf(res("pass5.rar")), out, listOf("sai", "aowvn.org"), progress = { seen += it })
        check(out)
        assertEquals(100, seen.last())
    }

    @Test fun encryptedHeaders() {
        val out = tmp.newFolder()
        SevenZipNative.extract(listOf(res("header.rar")), out, listOf("aowvn.org"))
        check(out)
    }

    @Test fun multiVolume() {
        val out = tmp.newFolder()
        SevenZipNative.extract(listOf("multi.part1.rar", "multi.part2.rar", "multi.part3.rar").map(::res), out, listOf("aowvn.org"))
        check(out)
    }

    @Test fun plain() {
        val out = tmp.newFolder()
        SevenZipNative.extract(listOf(res("plain.rar")), out, emptyList())
        check(out)
    }

    @Test fun wrongPassword() {
        val out = tmp.newFolder()
        try {
            SevenZipNative.extract(listOf(res("pass5.rar")), out, listOf("sai-1"))
            fail()
        } catch (e: ArchiveExtractor.PasswordException) {
            assertTrue(e.message, e.message!!.contains("mật khẩu"))
        }
        assertEquals(0, out.listFiles()!!.size)
    }

    /** Màn Ghép xem danh sách trước khi giải: đúng cỡ thì mới giải; không đọc được thì null. */
    @Test fun ghepXemTruocTepNen() {
        val nds = { _: String, size: Long -> size == 220000L }
        for (f in listOf(res("plain.rar"), File(javaClass.getResource("/7z/plain.7z")!!.toURI()))) {
            assertEquals(f.name, true, RomArchive.mayContain(f, emptyList(), nds))
            assertEquals(f.name, false, RomArchive.mayContain(f, emptyList()) { _, size -> size == 1L })
        }
        assertEquals(null, RomArchive.mayContain(res("header.rar"), emptyList(), nds))
        assertEquals(true, RomArchive.mayContain(res("header.rar"), listOf("aowvn.org"), nds))
    }

    @Test fun headerWithoutPassword() {
        try {
            SevenZipNative.extract(listOf(res("header.rar")), tmp.newFolder(), emptyList())
            fail()
        } catch (e: ArchiveExtractor.PasswordException) {
            assertTrue(e.message!!.contains("có mật khẩu"))
        }
    }

    private fun res7z(name: String) = File(javaClass.getResource("/7z/$name")!!.toURI())

    /** Bộ `Game.7z.001` từng chỉ ghép lại thành `Game.7z` rồi báo xong: người chơi thấy "Đã thêm" mà không có game. */
    @Test fun bo7zCatDeuGiaiRaGameChuKhongGhepLaiTepNen() {
        val out = tmp.newFolder()
        SevenZipNative.extract(listOf(res7z("split.7z.001"), res7z("split.7z.002")), out, listOf("aowvn.org"))
        check(out)
        assertEquals("không được để lại tệp nén ghép", emptyList<File>(), out.walk().filter { it.extension == "7z" }.toList())
    }

    /** Chỉ có [names] trong một thư mục riêng: 7-Zip tự tìm phần kế bên cạnh nên không được để đủ bộ ở đó. */
    private fun only(vararg names: File): List<File> {
        val dir = tmp.newFolder()
        return names.map { it.copyTo(File(dir, it.name)) }
    }

    /** Tải mới được 2/3 phần: từng báo "Sai mật khẩu file nén", người chơi đi tìm mật khẩu trong khi chỉ cần tải tiếp. */
    @Test fun boThieuPhanBaoThieuPhanChuKhongBaoSaiMatKhau() {
        val parts = only(res("multi.part1.rar"), res("multi.part2.rar"))
        val e = runCatching { SevenZipNative.extract(parts, tmp.newFolder(), listOf("aowvn.org")) }.exceptionOrNull()
        assertTrue("$e", e is ArchiveExtractor.MissingPartException)
    }

    @Test fun bo7zCatDeuThieuPhanCuoiBaoThieuPhan() {
        val parts = only(res7z("split.7z.001"), res7z("split.7z.002"))
        // Phần cuối giữ mục lục của tệp nén: cụt phần này thì không mở được.
        parts[1].writeBytes(parts[1].readBytes().copyOf(1_000))
        val e = runCatching { SevenZipNative.extract(parts, tmp.newFolder(), listOf("aowvn.org")) }.exceptionOrNull()
        assertTrue("$e", e is ArchiveExtractor.MissingPartException)
    }

    /** 7-Zip gộp lỗi ghi đĩa vào "lỗi dữ liệu": phải trả đúng lỗi ghi, không báo tệp hỏng hay sai mật khẩu. */
    @Test fun khongGhiDuocRaDiaThiGiuNguyenLoiGhi() {
        for (name in listOf("plain.rar", "pass5.rar")) {
            val out = tmp.newFolder()
            File(out, "đọc tôi.txt/chan").mkdirs() // chỗ của tệp đã là một thư mục có nội dung → mở để ghi là lỗi
            val e = runCatching { SevenZipNative.extract(listOf(res(name)), out, listOf("aowvn.org")) }.exceptionOrNull()
            assertTrue("$name: $e", e is java.io.FileNotFoundException)
        }
    }

    @Test fun khongDuChoThiDungTruocKhiGhi() {
        val dir = tmp.newFolder()
        val almostFull = object : File(dir.path) { override fun getUsableSpace() = 100_000L }
        val e = runCatching { SevenZipNative.extract(listOf(res("plain.rar")), almostFull, emptyList()) }.exceptionOrNull()
        assertTrue("$e", e is ArchiveExtractor.NoSpaceException)
        assertEquals(0, dir.listFiles()!!.size)
    }
}
