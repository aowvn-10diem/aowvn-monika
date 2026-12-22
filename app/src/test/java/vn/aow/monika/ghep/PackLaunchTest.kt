package vn.aow.monika.ghep

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.ui.TestApp

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PackLaunchTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val entry = PatchEntry(id = "a", title = "Game A", system = "gba", romCrc32 = "0000abcd", version = "1.0")
    private val launcher get() = Intent(Intent.ACTION_MAIN)

    @Before fun reset() { GhepRequests.pending.value = null }

    private fun start(intent: Intent?, vararg packed: PatchEntry) {
        GhepRequests.pending.value = null
        PackLaunch.onLauncherStart(app, intent) { packed.toList() }
    }

    @Test fun `mo tu icon thi vao thang man ghep, mo lai cho toi khi ghep xong`() {
        start(launcher, entry)
        assertEquals(GhepRequest.Entry(entry), GhepRequests.pending.value)
        start(launcher, entry)
        assertEquals(GhepRequest.Entry(entry), GhepRequests.pending.value)
        PackLaunch.markDone(app, entry.id, entry.version)
        start(launcher, entry)
        assertNull(GhepRequests.pending.value)
    }

    @Test fun `phien ban moi trong goi thi moi lai, goi nhieu muc thi sang muc chua ghep`() {
        PackLaunch.markDone(app, entry.id, entry.version)
        val newer = entry.copy(version = "1.1")
        start(launcher, newer)
        assertEquals(GhepRequest.Entry(newer), GhepRequests.pending.value)
        val second = entry.copy(id = "b")
        start(launcher, entry, second)
        assertEquals(GhepRequest.Entry(second), GhepRequests.pending.value)
    }

    @Test fun `he thong tat app giua chung thi mo lai van vao man ghep, xoay man hinh thi khong`() {
        PackLaunch.startedInProcess = false
        PackLaunch.onActivityCreated(app, launcher, restored = true) { listOf(entry) }
        assertEquals(GhepRequest.Entry(entry), GhepRequests.pending.value)
        GhepRequests.pending.value = null
        PackLaunch.onActivityCreated(app, launcher, restored = true) { listOf(entry) }
        assertNull(GhepRequests.pending.value)
        PackLaunch.onActivityCreated(app, launcher, restored = false) { listOf(entry) }
        assertEquals(GhepRequest.Entry(entry), GhepRequests.pending.value)
    }

    @Test fun `APK thuong va mo tu tep hay thong bao thi khong lam gi`() {
        start(launcher)
        assertNull(GhepRequests.pending.value)
        start(Intent(Intent.ACTION_VIEW), entry)
        assertNull(GhepRequests.pending.value)
        start(null, entry)
        assertNull(GhepRequests.pending.value)
        val other = GhepRequest.Entry(entry.copy(id = "tu-thong-bao"))
        GhepRequests.pending.value = other
        PackLaunch.onLauncherStart(app, launcher) { listOf(entry) }
        assertEquals(other, GhepRequests.pending.value)
    }

    @Test fun `APK Monika Pack thi khong hien man chao, ca sau khi ghep xong`() {
        GhepRequests.pending.value = null
        assertTrue(PackLaunch.skipsOnboarding(app) { listOf(entry) })
        PackLaunch.markDone(app, entry.id, entry.version)
        assertTrue("ghép xong mở lại vẫn vào thẳng app", PackLaunch.skipsOnboarding(app) { listOf(entry) })
    }

    @Test fun `APK thuong chi bo man chao khi dang co yeu cau ghep`() {
        GhepRequests.pending.value = null
        assertFalse(PackLaunch.skipsOnboarding(app) { emptyList() })
        assertFalse("đọc gói lỗi coi như APK thường", PackLaunch.skipsOnboarding(app) { error("hỏng") })
        GhepRequests.pending.value = GhepRequest.Entry(entry)
        assertTrue(PackLaunch.skipsOnboarding(app) { emptyList() })
        assertFalse("APK test không có assets/monika-pack.json", run { GhepRequests.pending.value = null; PackLaunch.skipsOnboarding(app) })
    }
}
