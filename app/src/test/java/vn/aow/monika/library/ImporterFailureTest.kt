package vn.aow.monika.library

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.ui.TestApp
import vn.aow.monika.ui.UserErrorText
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Nhập game hỏng giữa chừng (hết chỗ, thẻ nhớ rút ra, tệp trên mây đứt mạng) không được để lại nửa tệp game hay
 * một "game" rỗng trong Thư viện (#731 #740 #742 #775).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ImporterFailureTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        AppGraph.init(app)
        GameStorage.games(app).listFiles().orEmpty().forEach { it.deleteRecursively() }
        GameStorage.downloads(app).listFiles().orEmpty().forEach { it.deleteRecursively() }
        File(app.filesDir, "diag").deleteRecursively()
        Diagnostics.resetOpThrottle()
        Diagnostics.opSender = { _, _ -> }
    }

    @After fun tearDown() {
        Diagnostics.opSender = null
        Diagnostics.resetOpThrottle()
    }

    private fun opFails() = Diagnostics.list(app).count { it.kind == "op-fail" }

    private fun library() = GameStorage.games(app).listFiles().orEmpty().map { it.name }

    /** Đọc được một đoạn rồi lỗi, như lúc đứt giữa chừng. */
    private fun broken(message: String) = object : InputStream() {
        private var sent = 0
        override fun read(): Int = if (sent++ < 5_000) 7 else throw IOException(message)
    }

    @Test fun chepDutGiuaChungKhongDeLaiGameDo() {
        val uri = Uri.parse("content://thu/game")
        shadowOf(app.contentResolver).registerInputStream(uri, broken("write failed: ENOSPC (No space left on device)"))

        val e = runCatching { Importer.importUri(app, uri, emptyList()) }.exceptionOrNull()

        assertTrue("lỗi phải tới giao diện: $e", e is IOException)
        assertEquals("không được có thư mục game rỗng hay nửa tệp", emptyList<String>(), library())
        assertEquals("máy hết chỗ không phải lỗi app", 0, opFails())
        assertTrue(UserErrorText.of(e, UserErrorText.Action.ADD_GAME).startsWith("Máy hết chỗ trống"))
    }

    /** Lỗi đọc khác (thẻ nhớ hỏng, tệp trên mây lỗi) vẫn phải có báo cáo như trước. */
    @Test fun chepHongKhongPhaiViHetChoVanBaoLoi() {
        val uri = Uri.parse("content://thu/hong")
        shadowOf(app.contentResolver).registerInputStream(uri, broken("read failed: EIO (I/O error)"))

        assertTrue(runCatching { Importer.importUri(app, uri, emptyList()) }.isFailure)
        assertEquals(1, opFails())
    }

    /** #742: máy đầy thì kho tệp của Android ném lỗi cơ sở dữ liệu thay cho ENOSPC. */
    @Test fun khoTepAndroidBaoDayThiKhongThanhLoiApp() {
        val full = android.database.sqlite.SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)")

        assertNull(Diagnostics.opFail(app, Diagnostics.Op.IMPORT, "mo-file", full))
        assertEquals(0, opFails())
        assertEquals(UserErrorText.Kind.NO_SPACE, UserErrorText.classify(full).first)
    }

    /** #731: không tạo được thư mục game mà cứ chép tiếp thì báo cáo chỉ còn "ENOENT", mất nguyên nhân thật. */
    @Test fun khongTaoDuocThuMucGameThiBaoDungBuoc() {
        val games = GameStorage.games(app)
        games.deleteRecursively()
        games.writeText("tệp chắn chỗ thư mục Game")
        try {
            val src = File(tmp.root, "Game.gba").apply { writeText("rom") }
            val e = runCatching { Importer.importFile(app, src, deleteSource = false, passwords = emptyList()) }.exceptionOrNull()

            assertTrue("$e", e is IOException)
            assertTrue("không được là lỗi mở tệp đích: $e", e !is java.io.FileNotFoundException)
            assertEquals("nhap-game/tao-thu-muc", Diagnostics.list(app).single { it.kind == "op-fail" }.reason.substringBefore(':'))
        } finally {
            games.delete()
        }
    }

    /** #980: tệp đuôi .zip nhưng bên trong không phải file nén (trang web lưu nhầm, tệp lỗi). */
    @Test fun tepDuoiZipKhongPhaiFileNenThiNoiRoVaKhongBaoLoi() {
        val src = File(tmp.root, "Game.jar.zip").apply { writeText("<html>Không tìm thấy trang</html>") }

        val r = Importer.importFile(app, src, deleteSource = false, passwords = emptyList())

        assertTrue(r.error.orEmpty(), r.error.orEmpty().contains("không phải file nén"))
        assertEquals(0, opFails())
    }

    /** Zip thật nhưng bị cụt: có thể do app tải thiếu nên vẫn báo, kèm mã riêng để phân biệt. */
    @Test fun zipBiCutVanBaoLoiKemMaRieng() {
        val src = File(tmp.root, "Game.zip").apply { writeBytes(byteArrayOf(0x50, 0x4B, 3, 4) + ByteArray(500) { 1 }) }

        val r = Importer.importFile(app, src, deleteSource = false, passwords = emptyList())

        assertTrue(r.error.orEmpty(), r.error.orEmpty().contains("bị hỏng hoặc tải thiếu"))
        assertTrue(Diagnostics.list(app).single { it.kind == "op-fail" }.reason.endsWith("[zip-cut]"))
    }

    @Test fun chepLaiVaoBoDiaHongThiTepCuConNguyen() {
        val cue = File(tmp.root, "Game.cue").apply { writeText("FILE \"Game.bin\" BINARY\n") }
        val dir = Importer.importFile(app, cue, deleteSource = false, passwords = emptyList()).dir

        // Tệp nguồn không còn: nhập phần .bin hỏng nhưng thư mục đang có .cue phải giữ nguyên.
        val e = runCatching { Importer.importFile(app, File(tmp.root, "Game.bin"), deleteSource = false, passwords = emptyList()) }.exceptionOrNull()

        assertTrue("$e", e is IOException)
        assertEquals(listOf("Game.cue"), dir.listFiles()!!.map { it.name })
        assertArrayEquals(cue.readBytes(), File(dir, "Game.cue").readBytes())
    }

    /** #775: file nén biến mất trước khi giải. Trước đây lỗi chép lại file nén che mất câu báo và để lại thư mục rỗng. */
    @Test fun fileNenBienMatThiBaoDungCauVaKhongDeThuMucRong() {
        val e = runCatching { Importer.importFile(app, File(tmp.root, "mat.rar"), deleteSource = true, passwords = emptyList()) }.exceptionOrNull()

        assertTrue("$e", e?.message.orEmpty().contains("không còn trên máy"))
        assertEquals(emptyList<String>(), library())
    }

    /** Máy ảo Android 14: vừa dọn chỗ xong, bộ nhớ dùng chung còn từ chối tạo tệp một lát rồi mới nhận lại. */
    @Test fun boNhoTuChoiThoangQuaThiChoRoiGiaiNenTiep() {
        var tries = 0; var waits = 0
        Importer.awaitWritable(tmp.root, pause = { waits++ }) { if (++tries < 3) throw java.nio.file.NoSuchFileException("x") }
        assertEquals(3, tries)
        assertEquals(2, waits)
    }

    @Test fun boNhoTuChoiMaiThiNemDungLyDo() {
        val e = runCatching { Importer.awaitWritable(tmp.root, pause = {}) { throw java.nio.file.AccessDeniedException("x") } }.exceptionOrNull()
        assertTrue("$e", e is java.nio.file.AccessDeniedException)
    }

    @Test fun hetChoThiKhongChoVoIch() {
        var waits = 0
        val e = runCatching { Importer.awaitWritable(tmp.root, pause = { waits++ }) { throw IOException("ENOSPC (No space left on device)") } }.exceptionOrNull()
        assertTrue("$e", e is IOException)
        assertEquals(0, waits)
    }

    @Test fun thuMucTamThatTaoDuocVaKhongDeLaiTepThu() {
        val work = File(tmp.root, "a/b")
        Importer.awaitWritable(work)
        assertEquals(0, work.listFiles()!!.size)
    }

    @Test fun boThieuPhanVaThieuGoiKhongThanhBaoCaoLoi() {
        for (error in listOf(ArchiveExtractor.MissingPartException(), ArchiveExtractor.NoSpaceException(5_000_000, 1_000_000))) {
            Importer.extractOp(app, "Bo.rar") { throw error }
        }
        assertEquals(0, Diagnostics.list(app).count { it.kind == "op-fail" })
    }

    @Test fun cauBaoKhongNhacNutGiaiNenHaiLan() {
        val dir = File("x")
        assertEquals("Hỏng.\nBấm \"Giải nén\".", ImportResult(dir, "Hỏng.").extractFailureText("Bấm \"Giải nén\"."))
        assertEquals("Lỗi, bấm \"Giải nén\" lại.", ImportResult(dir, "Lỗi, bấm \"Giải nén\" lại.").extractFailureText("Bấm \"Giải nén\"."))
    }
}
