package vn.aow.monika

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.cheats.CheatBackend
import vn.aow.monika.cheats.CheatController
import vn.aow.monika.cheats.CheatDb
import vn.aow.monika.cheats.CheatEntry
import vn.aow.monika.cheats.ChtFormat
import vn.aow.monika.cheats.LibretroCheats
import vn.aow.monika.ui.TestApp

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class CheatTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun chtRoundTrip() {
        val txt = """
            cheats = 2

            cheat0_desc = "Master Code"
            cheat0_code = "D8BAE4D9+4864DCE5"
            cheat0_enable = false

            cheat1_desc = "Vô hạn HP"
            cheat1_code = "82003884+0063"
            cheat1_enable = true
        """.trimIndent()
        val list = ChtFormat.parse(txt, "auto")
        assertEquals(2, list.size)
        assertEquals("Vô hạn HP", list[1].name)
        assertTrue(list[1].enabled && !list[0].enabled)
        assertEquals(list, ChtFormat.parse(ChtFormat.serialize(list), "auto"))
    }

    @Test fun matchesGameByName() {
        val db = CheatDb(app, OkHttpClient())
        val gba = db.match("gba", listOf("Pokemon Emerald"))
        assertTrue(gba.toString(), gba.isNotEmpty() && gba.first().file.contains("Emerald"))
        val snes = db.match("snes", listOf("Super Mario World"))
        assertTrue(snes.toString(), snes.isNotEmpty() && snes.first().file.contains("Super Mario World"))
        assertTrue(db.match("gba", listOf("Tên game không tồn tại xyz")).isEmpty())
        assertTrue(!db.supports("java") && db.supports("nds"))
    }

    @Test fun controllerTogglesAndPersists() = runBlocking {
        val calls = mutableListOf<Pair<List<CheatEntry>, List<CheatEntry>>>()
        val backend = object : CheatBackend { override fun apply(previous: List<CheatEntry>, list: List<CheatEntry>) { calls += previous to list } }
        val c = CheatController(app, "test-key", "java", listOf("x"), backend)
        c.prepare()
        assertEquals(null, c.add("Vô hạn HP", "82003884\n0063"))
        assertEquals("82003884+0063", c.items[0].code)
        c.toggle(0)
        assertTrue(c.items[0].enabled)
        assertTrue(calls.last().second[0].enabled)
        val again = CheatController(app, "test-key", "java", listOf("x"), backend)
        again.prepare()
        assertEquals(1, again.items.size)
        assertTrue(again.items[0].enabled)
        again.remove(0)
        assertTrue(again.items.isEmpty())
    }

    /** Gửi từng mã từ Main Thread thì mỗi mã chờ một lượt GLThread: vài trăm mã là treo (ANR) ở khung hình đầu. */
    @Test fun apMaCheatGopThanhMotLenhVaGiuDuIndex() {
        val posted = mutableListOf<Runnable>()
        val sent = mutableListOf<Triple<Int, Boolean, String>>()
        val cheats = LibretroCheats(post = { posted += it }, set = { i, on, code -> sent += Triple(i, on, code) })
        val all = List(500) { CheatEntry("ma $it", "C$it", enabled = it == 7) }

        cheats.apply(emptyList(), all)
        assertEquals(1, posted.size)
        assertTrue("chưa được gọi lõi trên luồng gọi", sent.isEmpty())
        posted.removeAt(0).run()
        // pcsx_rearmed cần đủ index liên tục từ 0, kể cả mã đang tắt.
        assertEquals((0 until 500).map { Triple(it, it == 7, "C$it") }, sent.toList())

        // Tắt mã 7: tắt mã đã áp trước, rồi gửi lại cả danh sách.
        sent.clear()
        cheats.apply(all, all.map { it.copy(enabled = false) })
        posted.single().run()
        assertEquals(Triple(7, false, "C7"), sent.first())
        assertEquals((0 until 500).map { Triple(it, false, "C$it") }, sent.drop(1))
    }

    @Test fun desmumeGetsOnlyEnabledCodesAfterResetAndNeverTooLongOnes() {
        val sent = mutableListOf<String>()
        var tooLong = 0
        val cheats = LibretroCheats(
            post = { it.run() }, set = { i, on, code -> sent += "$i $on $code" },
            desmume = true, reset = { sent += "reset" }, onTooLong = { tooLong += it },
        )
        val long = CheatEntry("dài", "0".repeat(1024), enabled = true)
        val edge = CheatEntry("vừa", "A".repeat(1023), enabled = true)
        cheats.apply(emptyList(), listOf(
            CheatEntry("tắt", "11111111 22222222", enabled = false),
            long,
            CheatEntry("bật", "02000000+00000001", enabled = true),
            edge,
        ))
        assertEquals(listOf("reset", "0 true 0200000000000001", "1 true " + edge.code), sent)
        assertEquals(1, tooLong)
    }

    /** #956: mỗi lần gọi lõi PSP là một lượt đọc ghi cả tệp mã → cả danh sách chỉ được là một lần xóa và một lần gửi. */
    @Test fun ppssppGetsAllEnabledCodesInOneCall() {
        val sent = mutableListOf<String>()
        val cheats = LibretroCheats(
            post = { it.run() }, set = { i, on, code -> sent += "$i $on $code" }, ppsspp = true, reset = { sent += "reset" },
        )
        val off = List(1_000) { CheatEntry("tắt $it", "_L 0x20000000 0x00000001", enabled = false) }
        cheats.apply(emptyList(), off)
        assertEquals("không mã nào bật thì chỉ xóa", listOf("reset"), sent)

        sent.clear()
        cheats.apply(off, off + listOf(
            CheatEntry("một", "_L 0x20111111 0x0000270F", enabled = true),
            CheatEntry("thiếu nửa cặp", "_L 0x20222222 0x00000001 _L 0x20333333", enabled = true),
            CheatEntry("nhiều dòng", "0x20444444+0x00000063+0x20555555+0x00000064", enabled = true),
        ))
        assertEquals(listOf("reset", "0 true 0x20111111+0x0000270F+0x20222222+0x00000001+" +
            "0x20444444+0x00000063+0x20555555+0x00000064"), sent)
    }

    /** Lõi PSP chỉ chạy mã liên tục khi `ppsspp_cheats` bật; không có mã nào bật thì tùy chọn phải tắt. */
    @Test fun ppssppKeepsCheatsRunningOnlyWhileOneIsEnabled() {
        val options = mutableListOf<String>()
        val cheats = LibretroCheats(
            post = { it.run() }, set = { _, _, _ -> }, ppsspp = true, setOption = { k, v -> options += "$k=$v" },
        )
        val off = listOf(CheatEntry("a", "_L 0x20111111 0x00000001", enabled = false))
        val on = off.map { it.copy(enabled = true) }
        cheats.apply(emptyList(), off)
        assertTrue("chưa bật mã nào thì không đụng tùy chọn lõi: $options", options.isEmpty())
        cheats.apply(off, on)
        cheats.apply(on, on + on)
        assertEquals("đã bật rồi thì không gửi lại", listOf("ppsspp_cheats=enabled"), options)
        cheats.apply(on + on, off)
        assertEquals("ppsspp_cheats=disabled", options.last())
    }

    @Test fun otherCoresNeverTouchOptions() {
        val options = mutableListOf<String>()
        LibretroCheats(post = { it.run() }, set = { _, _, _ -> }, setOption = { k, v -> options += "$k=$v" })
            .apply(emptyList(), listOf(CheatEntry("a", "C", enabled = true)))
        assertTrue(options.isEmpty())
    }

    @Test fun khongCoMaThiKhongLamPhienLoi() {
        val posted = mutableListOf<Runnable>()
        LibretroCheats(post = { posted += it }, set = { _, _, _ -> }).apply(emptyList(), emptyList())
        assertTrue(posted.isEmpty())
    }
}
