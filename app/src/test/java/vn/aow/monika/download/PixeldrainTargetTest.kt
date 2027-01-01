package vn.aow.monika.download

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.aow.monika.config.DownloadHost
import vn.aow.monika.download.PixeldrainHost.Target

/** [A109] Link Pixeldrain nào tải thẳng được, đổi sang địa chỉ API nào. */
class PixeldrainTargetTest {
    private val hosts = listOf(
        DownloadHost("Pixeldrain", "pixeldrain.com", "direct", """/u/([A-Za-z0-9]+)""", "https://pixeldrain.com/api/file/$1?download"),
        DownloadHost("Pixeldrain", "pixeldrain.com", "direct", """/d/([A-Za-z0-9]+)""", "https://pixeldrain.com/api/filesystem/$1?attach"),
        DownloadHost("Pixeldrain", "pixeldrain.com", "browser"),
    )

    private fun of(url: String) = PixeldrainHost.target(url, hosts)

    @Test fun cacDangLink() {
        assertEquals(Target.Single("https://pixeldrain.com/api/file/abc123?download", "abc123"), of("https://pixeldrain.com/u/abc123"))
        assertEquals(Target.Single("https://pixeldrain.com/api/filesystem/xy9?attach", null), of("https://pixeldrain.com/d/xy9"))
        assertEquals(Target.Listing("L8bhwx"), of("https://pixeldrain.com/l/L8bhwx#item=2"))
        assertEquals(Target.Single("https://pixeldrain.com/api/file/a_b-c?download", "a_b-c"), of("https://pixeldrain.com/api/file/a_b-c"))
        assertEquals(Target.Listing("L1"), of("https://www.pixeldrain.com/api/list/L1"))
        assertEquals(Target.Unsupported, of("https://pixeldrain.com/"))
        assertEquals(Target.Unsupported, of("https://pixeldrain.com/user/files"))
        assertEquals(Target.Unsupported, of("https://pixeldrain.com.evil.test/u/abc123"))
        assertEquals(Target.Unsupported, of("https://pixeldrain.com@evil.test/u/abc123"))
    }

    @Test fun chiTrangXemMoiDoiSangApi() {
        assertEquals(true, PixeldrainHost.isViewerPage("https://pixeldrain.com/u/abc"))
        assertEquals(false, PixeldrainHost.isViewerPage("https://pixeldrain.com/api/file/abc?download&x=1"))
        assertEquals("máy chủ phát tệp thì đi theo nguyên địa chỉ", false, PixeldrainHost.isViewerPage("https://cdn.pixeldrain.com/abc"))
    }

    @Test fun trangDeMoBangTrinhDuyetNgoai() {
        assertEquals("https://pixeldrain.com/u/abc", PixeldrainHost.pageUrl("https://pixeldrain.com/api/file/abc?download"))
        assertEquals("https://pixeldrain.com/d/abc", PixeldrainHost.pageUrl("https://pixeldrain.com/api/filesystem/abc?attach"))
        assertEquals("https://pixeldrain.com/l/abc", PixeldrainHost.pageUrl("https://pixeldrain.com/l/abc"))
    }
}
