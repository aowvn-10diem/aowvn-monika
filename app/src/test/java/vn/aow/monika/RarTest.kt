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

    /**
     * Bộ RAR4 tự dựng, không có khối kết thúc (bộ cũ hay gặp): 7-Zip luôn hỏi thêm một phần sau phần cuối.
     * [encrypted]: đánh dấu có mật khẩu nhưng nội dung là byte vô nghĩa, nên mật khẩu nào cũng sai.
     */
    private fun oldRarSet(names: List<String>, encrypted: Boolean = false): List<File> {
        val data = ByteArray(names.size * 3_008) { (it * 31 + it / 251).toByte() }
        fun crc(bytes: ByteArray) = java.util.zip.CRC32().apply { update(bytes) }.value.toInt()
        fun block(type: Int, flags: Int, body: (java.nio.ByteBuffer) -> Unit): ByteArray {
            val b = java.nio.ByteBuffer.allocate(200).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.position(2)
            b.put(type.toByte()).putShort(flags.toShort()).putShort(0)
            body(b)
            val out = b.array().copyOf(b.position())
            java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN).putShort(5, out.size.toShort())
            val sum = crc(out.copyOfRange(2, out.size))
            out[0] = sum.toByte(); out[1] = (sum shr 8).toByte()
            return out
        }
        val dir = tmp.newFolder()
        return names.mapIndexed { i, name ->
            val piece = data.copyOfRange(i * 3_008, (i + 1) * 3_008)
            val last = i == names.lastIndex
            val newNames = if (names[0].contains(".part")) 0x10 else 0
            val main = block(0x73, 0x01 or newNames or (if (i == 0) 0x100 else 0)) { it.putShort(0).putInt(0) }
            val flags = 0x8000 or (if (i > 0) 1 else 0) or (if (last) 0 else 2) or (if (encrypted) 0x404 else 0)
            val file = block(0x74, flags) {
                it.putInt(piece.size).putInt(data.size).put(2).putInt(crc(if (last) data else piece)).putInt(0x5A21_0000)
                    .put(29).put(0x30).putShort(8).putInt(0x20).put("game.gba".toByteArray())
                if (encrypted) it.putLong(0x1122334455667788)
            }
            File(dir, name).apply { writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00) + main + file + piece) }
        }
    }

    private val oldNames = listOf(listOf("Bo.rar", "Bo.r00", "Bo.r01"), listOf("Bo.part1.rar", "Bo.part2.rar", "Bo.part3.rar"))

    @Test fun boRarCuDuPhanGiaiRaGameDuKhongCoKhoiKetThuc() {
        for (names in oldNames) {
            val out = tmp.newFolder()
            SevenZipNative.extract(oldRarSet(names), out, listOf("aowvn.org"))
            assertEquals(names[1], 9_024L, File(out, "game.gba").length())
        }
    }

    @Test fun boRarCuThieuPhanCuoiVanBaoThieuPhan() {
        for (encrypted in listOf(false, true)) for (names in oldNames) {
            val parts = oldRarSet(names, encrypted)
            parts.last().delete()
            val e = runCatching { SevenZipNative.extract(parts.dropLast(1), tmp.newFolder(), listOf("aowvn.org")) }.exceptionOrNull()
            assertTrue("${names[1]} $encrypted: $e", e is ArchiveExtractor.MissingPartException)
        }
    }

    /** Đủ phần mà sai mật khẩu: hỏi mật khẩu, không bảo người chơi tải thêm phần không có thật. */
    @Test fun boRarCuDuPhanSaiMatKhauThiHoiMatKhau() {
        for (names in oldNames) {
            val e = runCatching { SevenZipNative.extract(oldRarSet(names, encrypted = true), tmp.newFolder(), listOf("sai-1", "sai-2")) }.exceptionOrNull()
            assertTrue("${names[1]}: $e", e is ArchiveExtractor.PasswordException)
        }
    }

    @Test fun bo7zCatDeuThieuPhanCuoiBaoThieuPhan() {
        val parts = only(res7z("split.7z.001"), res7z("split.7z.002"))
        // Phần cuối giữ mục lục của tệp nén: cụt phần này thì không mở được.
        parts[1].writeBytes(parts[1].readBytes().copyOf(1_000))
        val e = runCatching { SevenZipNative.extract(parts, tmp.newFolder(), listOf("aowvn.org")) }.exceptionOrNull()
        assertTrue("$e", e is ArchiveExtractor.MissingPartException)
    }

    /** Phần 1 về trước: từng chép ra nửa tệp `Game.7z` rồi báo xong, thư mục chờ bị xoá nên phần 2 về không ghép được nữa. */
    @Test fun moiCoPhan1CuaBoCatDeuThiBaoThieuPhan() {
        val out = tmp.newFolder()
        val e = runCatching { SevenZipNative.extract(only(res7z("split.7z.001")), out, listOf("aowvn.org")) }.exceptionOrNull()
        assertTrue("$e", e is ArchiveExtractor.MissingPartException)
        assertEquals("không để lại tệp nào", emptyList<File>(), out.walk().filter { it.isFile }.toList())
    }

    /** Zip cắt đều: cắt giữa tệp hay đúng ranh giới hai tệp thì thiếu phần nào cũng phải báo thiếu, đủ phần thì ra đủ game. */
    @Test fun boZipCatDeuThieuPhanNaoCungBaoThieu() {
        val names = listOf("a.nds", "b.nds", "c.nds")
        val whole = java.io.ByteArrayOutputStream()
        val starts = mutableListOf<Int>()
        java.util.zip.ZipOutputStream(whole).use { zip ->
            zip.setMethod(java.util.zip.ZipOutputStream.STORED)
            for (name in names) {
                val data = ByteArray(5_000) { (it * 7 + name[0].code).toByte() }
                starts += whole.size()
                zip.putNextEntry(java.util.zip.ZipEntry(name).apply {
                    size = data.size.toLong(); crc = java.util.zip.CRC32().apply { update(data) }.value
                })
                zip.write(data); zip.closeEntry(); zip.flush()
            }
        }
        val bytes = whole.toByteArray()
        for (cuts in listOf(listOf(4_000, 9_000), listOf(starts[1], starts[2]), listOf(starts[1], bytes.size - 30))) {
            val dir = tmp.newFolder()
            val edges = listOf(0) + cuts + bytes.size
            val parts = edges.zipWithNext().mapIndexed { i, (from, to) -> File(dir, "bo.zip.00${i + 1}").apply { writeBytes(bytes.copyOfRange(from, to)) } }
            for (have in 1..2) {
                val out = tmp.newFolder()
                val some = only(*parts.take(have).toTypedArray())
                val e = runCatching { SevenZipNative.extract(some, out, emptyList()) }.exceptionOrNull()
                assertTrue("cắt $cuts, có $have phần: $e, ra ${out.list()?.toList()}", e is ArchiveExtractor.MissingPartException)
            }
            val out = tmp.newFolder()
            SevenZipNative.extract(parts, out, emptyList())
            assertEquals(names, out.list()!!.sorted())
        }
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
