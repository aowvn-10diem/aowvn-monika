package vn.aow.monika.ghep

import android.content.Intent
import android.net.Uri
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

/** Định tuyến Intent: gói .monikapatch và thông báo "có bản Việt hóa" vào luồng ghép; tệp khác vẫn đi đường nhập game. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GhepRequestsTest {
    @Before fun reset() { GhepRequests.pending.value = null }

    @Test fun `tep monikapatch di vao luong ghep va khong nhap nhu game`() {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("content://x/tai/Game%20A.MONIKAPATCH"))
        assertTrue(GhepRequests.take(i) { null })
        val r = GhepRequests.pending.value as GhepRequest.Source
        assertEquals(i.data, r.uri)
        assertNull("action phải bị xóa để xoay màn hình không nhận lại", i.action)
    }

    @Test fun `mimetype rieng cung duoc nhan`() {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/1234"), GhepRequests.MIME)
        assertTrue(GhepRequests.take(i) { null })
    }

    @Test fun `zip hoac rom thuong khong bi chan`() {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("content://x/game.zip"))
        assertFalse(GhepRequests.take(i) { null })
        assertNull(GhepRequests.pending.value)
        assertFalse(GhepRequests.take(Intent(Intent.ACTION_SEND, Uri.parse("content://x/a.monikapatch")).also { }, { null }))
    }

    @Test fun `thong bao mo dung muc theo id va chi mo mot lan`() {
        val e = PatchEntry(id = "a", title = "A", romCrc32 = "11223344")
        val i = Intent().putExtra(GhepIntents.EXTRA_PATCH_ENTRY_ID, "a")
        assertTrue(GhepRequests.take(i) { id -> e.takeIf { id == "a" } })
        assertEquals(GhepRequest.Entry(e), GhepRequests.pending.value)
        assertFalse(i.hasExtra(GhepIntents.EXTRA_PATCH_ENTRY_ID))
    }

    @Test fun `id la thi nhan Intent nhung khong mo gi`() {
        val i = Intent().putExtra(GhepIntents.EXTRA_PATCH_ENTRY_ID, "khong-co")
        assertTrue(GhepRequests.take(i) { null })
        assertNull(GhepRequests.pending.value)
    }
}
