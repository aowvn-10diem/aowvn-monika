package vn.aow.monika.library

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
        assertEquals(1, Diagnostics.list(app).count { it.kind == "op-fail" && it.component == "op:nhap-game" })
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
