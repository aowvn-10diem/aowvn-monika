package vn.aow.monika.ui.ghep

import android.net.Uri
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp

/** G2: máy trạng thái luồng ghép, chạy trên JVM với lõi giả (G1 ở thư mục patch do OpenCode làm). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GhepControllerTest {
    private val info = PatchInfo(
        id = "aow-a-vi", game = "Game A", system = "snes", version = "1.0",
        wanted = listOf(WantedRom("Game A (USA).sfc", crc32 = "a1b2c3d4", size = 1024)),
    )
    private val romA = FoundRom("content://rom/a", "a.sfc", 1024)
    private val romB = FoundRom("content://rom/b", "b.sfc", 1024)

    private class Fake(
        var open: () -> PatchInfo,
        var find: (List<Uri>) -> List<FoundRom>,
        var apply: (FoundRom) -> String = { "ok" },
    ) : GhepEngine {
        val rootsSeen = mutableListOf<List<Uri>>()
        var applyCalls = 0
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var wrong: List<WrongRom> = emptyList()
        override fun wrongRoms() = wrong
        override suspend fun open(source: Uri) = open()
        override suspend fun openEntry(entry: vn.aow.monika.config.PatchEntry) = open()
        override suspend fun findRoms(info: PatchInfo, extraRoots: List<Uri>, onProgress: (Int) -> Unit): List<FoundRom> {
            rootsSeen += extraRoots
            onProgress(50)
            gate?.await()
            return find(extraRoots)
        }
        override suspend fun apply(info: PatchInfo, rom: FoundRom): String { applyCalls++; return apply(rom) }
    }

    private fun TestScope.ctl(f: Fake) = GhepController(f, this)
    private val src = Uri.parse("content://patch/x.monikapatch")

    @Test fun `ghep xong thi bao de Thu vien quet lai, ghep loi thi khong`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val before = vn.aow.monika.ghep.GhepRequests.completed.value
        val f = Fake({ info }, { listOf(romA) }, apply = { error("hong") })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.apply(); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.Failed)
        assertEquals(before, vn.aow.monika.ghep.GhepRequests.completed.value)
        f.apply = { "ok" }
        c.open(src); advanceUntilIdle()
        c.apply(); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.Done)
        assertEquals(before + 1, vn.aow.monika.ghep.GhepRequests.completed.value)
    }

    @Test fun `mot ROM khop thi vao Ready va chua tu ghi`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val f = Fake({ info }, { listOf(romA) })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        assertEquals(GhepState.Ready(info, romA), c.state.value)
        assertEquals(0, f.applyCalls)
    }

    @Test fun `khong thay ROM thi NeedRom giu nguyen thong tin hash`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val c = ctl(Fake({ info }, { emptyList() }))
        c.open(src); advanceUntilIdle()
        val s = c.state.value as GhepState.NeedRom
        assertEquals("a1b2c3d4", s.info.wanted.single().crc32)
    }

    @Test fun `chon tep khong khop hoac hong thi o lai NeedRom kem ly do, khong giu tep do`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val bad = Uri.parse("content://rom/nen.zip")
        val f = Fake({ info }, { emptyList() })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.addFileAndRescan(bad); advanceUntilIdle()
        assertEquals(GhepState.NeedRom(info, GhepController.PICKED_NOT_MATCH), c.state.value)
        f.find = { roots -> if (bad in roots) throw GhepException("Tệp nén hỏng.") else emptyList() }
        c.addFileAndRescan(bad); advanceUntilIdle()
        assertEquals(GhepState.NeedRom(info, "Tệp nén hỏng."), c.state.value)
        c.rescan(); advanceUntilIdle()
        assertEquals(GhepState.NeedRom(info), c.state.value)
        assertTrue(f.rootsSeen.last().isEmpty())
    }

    @Test fun `nhieu ROM trung hash thi Choose roi chon sang Ready`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val c = ctl(Fake({ info }, { listOf(romA, romB) }))
        c.open(src); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.Choose)
        c.choose(romB)
        assertEquals(GhepState.Ready(info, romB), c.state.value)
    }

    @Test fun `chon them thu muc thi quet lai kem thu muc do`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val folder = Uri.parse("content://tree/roms")
        val f = Fake({ info }, { roots -> if (folder in roots) listOf(romA) else emptyList() })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.NeedRom)
        c.addFolderAndRescan(folder); advanceUntilIdle()
        assertEquals(GhepState.Ready(info, romA), c.state.value)
        assertEquals(listOf(folder), f.rootsSeen.last())
    }

    @Test fun `mo goi moi thi xoa thu muc cu`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val folder = Uri.parse("content://tree/roms")
        val f = Fake({ info }, { emptyList() })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.addFolderAndRescan(folder); advanceUntilIdle()
        c.open(src); advanceUntilIdle()
        assertTrue(f.rootsSeen.last().isEmpty())
    }

    @Test fun `bam Ghep chay dung 1 lan, bam dup khong ghi hai lan`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val f = Fake({ info }, { listOf(romA) }, { "Đã ghép" })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.apply(); c.apply(); advanceUntilIdle()
        assertEquals(1, f.applyCalls)
        assertEquals(GhepState.Done(info, "Đã ghép"), c.state.value)
    }

    @Test fun `apply khi chua Ready bi bo qua`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val f = Fake({ info }, { emptyList() })
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.apply(); advanceUntilIdle()
        assertEquals(0, f.applyCalls)
        assertTrue(c.state.value is GhepState.NeedRom)
    }

    @Test fun `goi hong thi Invalid kem loi tieng Viet`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val c = ctl(Fake({ throw GhepException("Gói patch bị hỏng.") }, { emptyList() }))
        c.open(src); advanceUntilIdle()
        assertEquals(GhepState.Invalid("Gói patch bị hỏng."), c.state.value)
    }

    @Test fun `goi Pack loi mang thi Thu lai mo duoc, goi tu tep thi khong co Thu lai`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        var offline = true
        val c = ctl(Fake({ if (offline) throw GhepException("Không tải được bản vá.") else info }, { emptyList() }))
        c.openEntry(vn.aow.monika.config.PatchEntry(id = "a", title = "Game A", system = "gba", romCrc32 = "0000abcd", version = "1.0"))
        advanceUntilIdle()
        assertEquals(GhepState.Invalid("Không tải được bản vá.", retry = true), c.state.value)
        offline = false
        c.retry(); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.NeedRom)
        offline = true
        c.open(src); advanceUntilIdle()
        assertEquals(GhepState.Invalid("Không tải được bản vá."), c.state.value)
    }

    @Test fun `loi ghep thi Failed giu thong tin, loi la khong lo chi tiet ky thuat`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val c = ctl(Fake({ info }, { listOf(romA) }, { throw GhepException("Sai ROM.") }))
        c.open(src); advanceUntilIdle(); c.apply(); advanceUntilIdle()
        assertEquals(GhepState.Failed(info, "Sai ROM."), c.state.value)

        val c2 = ctl(Fake({ info }, { listOf(romA) }, { throw IllegalStateException("/data/user/0/secret/path") }))
        c2.open(src); advanceUntilIdle(); c2.apply(); advanceUntilIdle()
        val msg = (c2.state.value as GhepState.Failed).message
        assertTrue(!msg.contains("/data"))
    }

    @Test fun `dung quet thi ve NeedRom, ket qua muon khong ghi de`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val f = Fake({ info }, { listOf(romA) }).apply { gate = kotlinx.coroutines.CompletableDeferred() }
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.Scanning)
        c.stopScan(); advanceUntilIdle()
        assertEquals(GhepState.NeedRom(info, GhepController.SCAN_STOPPED), c.state.value)
        f.gate!!.complete(Unit); advanceUntilIdle()
        assertTrue(c.state.value is GhepState.NeedRom)
        f.gate = null
        c.rescan(); advanceUntilIdle()
        assertEquals(GhepState.Ready(info, romA), c.state.value)
    }

    @Test fun `vua cap quyen luc dang quet thi quet lai tu dau, ban sai duoc mang theo`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val f = Fake({ info }, { emptyList() }).apply { gate = kotlinx.coroutines.CompletableDeferred(); wrong = listOf(WrongRom("x.sfc", WrongRom.Reason.HASH)) }
        val c = ctl(f)
        c.open(src); advanceUntilIdle()
        c.rescan(); advanceUntilIdle()
        assertEquals(2, f.rootsSeen.size)
        f.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(f.wrong, (c.state.value as GhepState.NeedRom).wrong)
    }

    @Test fun `close ve Idle`() = kotlinx.coroutines.test.runTest(StandardTestDispatcher()) {
        val c = ctl(Fake({ info }, { listOf(romA) }))
        c.open(src); advanceUntilIdle(); c.close()
        assertEquals(GhepState.Idle, c.state.value)
    }
}
