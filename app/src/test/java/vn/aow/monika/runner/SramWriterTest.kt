package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** V202 PR3: ghi SRAM nguyên tử; lỗi giữa chừng không làm hỏng tệp save cũ. */
class SramWriterTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun writesNewContentAndLeavesNoTempFile() {
        val dir = tmp.newFolder("sram")
        val file = File(dir, "game.srm").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertTrue(SramWriter.writeAtomic(file, byteArrayOf(9, 9)))
        assertEquals(listOf<Byte>(9, 9), file.readBytes().toList())
        assertFalse(File(dir, "game.srm.tmp").exists())
    }

    @Test fun failureKeepsOldSave() {
        val dir = tmp.newFolder("sram-bad")
        val file = File(dir, "game.srm").apply { writeBytes(byteArrayOf(7, 7, 7)) }
        // Tạo sẵn ".tmp" là thư mục → FileOutputStream không mở được, mô phỏng lỗi giữa chừng.
        File(dir, "game.srm.tmp").mkdirs()
        assertFalse(SramWriter.writeAtomic(file, byteArrayOf(1)))
        assertEquals(listOf<Byte>(7, 7, 7), file.readBytes().toList())
    }

    private val old = byteArrayOf(5, 6, 7)
    private fun save(dir: String) = File(tmp.newFolder(dir), "game.srm").apply { writeBytes(old) }
    private fun names(file: File) = file.parentFile!!.listFiles()!!.map { it.name }.sorted()

    /** Lõi từ chối tệp đọc được (dài hơn SRAM của lõi): ghi định kỳ nội dung mới không được làm mất tệp cũ. */
    @Test fun saveBiLoiTuChoiThiGhiDinhKyVanGiuTepCu() {
        val file = save("tu-choi")
        // Đúng thứ tự của RetroActivity: đọc được tệp, rồi lõi báo không nhận.
        val sink = SramFile(file).apply { loaded(old); unread = true }

        repeat(2) { assertTrue(sink.autoSave(ByteArray(8))) }
        assertEquals("save trống không được đè", old.toList(), file.readBytes().toList())

        val fresh = byteArrayOf(9, 8, 7)
        repeat(2) { assertTrue(sink.autoSave(fresh)) }

        assertEquals(fresh.toList(), file.readBytes().toList())
        assertEquals(listOf("game.srm", "game.srm.giu-lai"), names(file))
        assertEquals(old.toList(), File(file.parentFile, "game.srm.giu-lai").readBytes().toList())
    }

    /** Mở game mà không đọc được `.srm`: lõi chạy với save trống, thoát ra từng ghi đè mất save thật. */
    @Test fun khongDocDuocSaveCuThiSaveTrongKhongGhiDe() {
        val file = save("trong")
        val sink = SramFile(file).apply { unread = true }

        assertTrue(sink.write(ByteArray(8) { -1 }))
        assertTrue(sink.write(ByteArray(8)))

        assertEquals(old.toList(), file.readBytes().toList())
        assertEquals(listOf("game.srm"), names(file))
    }

    @Test fun khongDocDuocSaveCuThiDoiSangTenKhacDungMotLan() {
        val file = save("moi")
        val sink = SramFile(file).apply { unread = true }

        assertTrue(sink.write(byteArrayOf(1, 2)))
        assertTrue(sink.write(byteArrayOf(3, 4)))

        assertEquals(listOf<Byte>(3, 4), file.readBytes().toList())
        assertEquals(listOf("game.srm", "game.srm.giu-lai"), names(file))
        assertEquals(old.toList(), File(file.path + ".giu-lai").readBytes().toList())
    }

    @Test fun banGiuLaiTruocDoKhongBiDe() {
        val file = save("nhieu-lan")
        File(file.path + ".giu-lai").writeBytes(byteArrayOf(9))
        assertTrue(SramFile(file).apply { unread = true }.write(byteArrayOf(1, 2)))
        assertEquals(listOf("game.srm", "game.srm.giu-lai", "game.srm.giu-lai-2"), names(file))
        assertEquals(listOf<Byte>(9), File(file.path + ".giu-lai").readBytes().toList())
    }

    @Test fun phienBinhThuongGhiDeNhuCu() {
        val file = save("thuong")
        assertTrue(SramFile(file).write(ByteArray(3)))
        assertEquals(listOf<Byte>(0, 0, 0), file.readBytes().toList())
    }

    @Test fun ghiDinhKyChoNoiDungDungYenRoiMoiGhi() {
        val file = save("dinh-ky")
        val sink = SramFile(file).apply { loaded(old) }

        sink.autoSave(byteArrayOf(8, 6, 7)) // game đang ghi dở
        sink.autoSave(byteArrayOf(8, 9, 7))
        assertEquals(old.toList(), file.readBytes().toList())
        assertTrue(sink.autoSave(byteArrayOf(8, 9, 7)))
        assertEquals(listOf<Byte>(8, 9, 7), file.readBytes().toList())
    }

    @Test fun ghiDinhKyKhongDungDiaKhiKhongDoiHoacSaveTrong() {
        val file = save("khong-doi")
        val sink = SramFile(file).apply { loaded(old) }
        file.setLastModified(1_000_000L)

        repeat(3) { assertTrue(sink.autoSave(old.copyOf())) }
        repeat(3) { assertTrue(sink.autoSave(ByteArray(3) { -1 })) }
        assertTrue(sink.autoSave(ByteArray(0)))

        assertEquals(1_000_000L, file.lastModified())
        assertEquals(old.toList(), file.readBytes().toList())
    }

    @Test fun banChupCuToiMuonKhongDeBanMoi() {
        val file = save("thu-tu")
        val sink = SramFile(file)
        val first = sink.ticket()
        val late = sink.ticket()
        sink.autoSave(byteArrayOf(1, 2), first)

        assertTrue(sink.write(byteArrayOf(3, 4))) // lượt lưu lúc rời game
        assertTrue(sink.autoSave(byteArrayOf(1, 2), late))
        assertTrue(sink.write(byteArrayOf(1, 2), late))

        assertEquals(listOf<Byte>(3, 4), file.readBytes().toList())
    }

    @Test fun ghiDinhKyHongThiBaoVaGiuSaveCu() {
        val file = save("hong")
        File(file.path + ".tmp").mkdirs()
        val sink = SramFile(file)
        assertTrue(sink.autoSave(byteArrayOf(1, 2)))
        assertFalse(sink.autoSave(byteArrayOf(1, 2)))
        assertEquals(old.toList(), file.readBytes().toList())
    }

    @Test fun oStateHongKhiGhiThiGiuOCuVaNoiDungNguyenNhan() {
        val file = File(tmp.newFolder("state"), "game.state").apply { writeBytes(old) }
        assertEquals(StateWrite.UNSUPPORTED, StateWrite.store(file, ByteArray(0)))
        File(file.path + ".tmp").mkdirs() // không mở được tệp tạm, như lúc máy hết chỗ
        assertEquals(StateWrite.NOT_WRITTEN, StateWrite.store(file, byteArrayOf(1)))
        assertEquals(old.toList(), file.readBytes().toList())
        File(file.path + ".tmp").delete()
        assertEquals(StateWrite.SAVED, StateWrite.store(file, byteArrayOf(1)))
        assertEquals(listOf<Byte>(1), file.readBytes().toList())
    }
}
