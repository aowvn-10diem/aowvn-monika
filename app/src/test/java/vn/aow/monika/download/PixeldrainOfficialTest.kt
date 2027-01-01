package vn.aow.monika.download

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.Prefs
import vn.aow.monika.browser.InAppBrowserActivity
import vn.aow.monika.ui.TestApp
import vn.aow.monika.ui.screens.downloadsInApp
import vn.aow.monika.ui.screens.handleLink
import vn.aow.monika.ui.screens.linkSubtitle
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** [A109] APK chính chủ tải Pixeldrain trong app từ mọi đường vào; bản khác giữ luật V193. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PixeldrainOfficialTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val link = "https://pixeldrain.com/u/abc123"

    @Before fun init() {
        AppGraph.init(app)
        AppGraph.prefs.feedEnabled = null
    }

    @After fun reset() {
        AppGraph.officialBuildOverride = null
        AppGraph.prefs.feedEnabled = null
    }

    private fun official(on: Boolean) { AppGraph.officialBuildOverride = on }

    private fun started(): String? {
        val next: Intent = shadowOf(app).nextStartedActivity ?: return null
        return next.component?.className?.substringAfterLast('.')
    }

    // ---- Link trong bài viết (bấm trong bài, nút Tải game, danh sách link) ----

    @Test fun linkTrongBai_chinhChu_moBangTai() {
        official(true)
        handleLink(app, CoroutineScope(Dispatchers.Unconfined), link)
        assertEquals("PixeldrainActivity", started())
        assertNull("không mở thêm trình duyệt", started())
    }

    @Test fun linkTrongBai_khongChinhChu_moTrinhDuyetNhuCu() {
        official(false)
        handleLink(app, CoroutineScope(Dispatchers.Unconfined), link)
        assertEquals("InAppBrowserActivity", started())
    }

    @Test fun nutTaiTrongBai_chiChinhChuTaiTrongApp() {
        val found = LinkResolver.extract("<a href=\"$link\">TẢI VỀ</a>", AppGraph.config.current.downloadHosts).single()
        official(true)
        assertTrue(downloadsInApp(found))
        assertTrue("ghi rõ bên thứ ba", linkSubtitle(found).endsWith("(bên thứ ba)"))
        official(false)
        assertFalse(downloadsInApp(found))
    }

    // ---- Trình duyệt trong app ----

    @Test fun moThang_chinhChu_khongMoTrinhDuyet() {
        official(true)
        InAppBrowserActivity.start(app, link)
        assertEquals("PixeldrainActivity", started())
        assertNull(started())
    }

    @Test fun moThang_khongChinhChu_moTrinhDuyet() {
        official(false)
        InAppBrowserActivity.start(app, link)
        assertEquals("InAppBrowserActivity", started())
    }

    @Test fun trinhDuyetDuocMoVoiLinkPixeldrain_chinhChu_dongNgay() {
        official(true)
        val browser = Robolectric.buildActivity(InAppBrowserActivity::class.java, Intent().putExtra(InAppBrowserActivity.EXTRA_URL, link)).create().get()
        assertTrue(browser.isFinishing)
        assertEquals("PixeldrainActivity", started())
    }

    private fun browser(): Pair<InAppBrowserActivity, WebView> {
        val activity = Robolectric.buildActivity(InAppBrowserActivity::class.java, Intent().putExtra(InAppBrowserActivity.EXTRA_URL, "https://example.test/")).create().start().resume().visible().get()
        // Gắn vào cửa sổ thì `view.post` của cửa sổ mới chạy như trên máy thật.
        val web = activity.createWebView(activity)
        activity.addContentView(web, android.view.ViewGroup.LayoutParams(100, 100))
        shadowOf(Looper.getMainLooper()).idle()
        return activity to web
    }

    private fun request(url: String, redirect: Boolean = false) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = redirect
        override fun hasGesture() = !redirect
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun bamLink_chinhChuChan_khongChinhChuDeTrangTuTai() {
        val (_, web) = browser()
        official(false)
        assertFalse(web.webViewClient.shouldOverrideUrlLoading(web, request(link)))
        assertNull(started())
        official(true)
        assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, request(link)))
        assertEquals("PixeldrainActivity", started())
    }

    @Test fun chuyenHuongTuTrangDau_chinhChu_dongTrinhDuyetTrang() {
        official(true)
        val (activity, web) = browser()
        assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, request(link, redirect = true)))
        assertTrue("không để màn trắng", activity.isFinishing)
        assertEquals("PixeldrainActivity", started())
    }

    @Test fun trangBatDauNap_luoiCuoi() {
        val (_, web) = browser()
        official(false)
        web.webViewClient.onPageStarted(web, link, null)
        assertNull(started())
        official(true)
        web.webViewClient.onPageStarted(web, link, null)
        assertEquals("PixeldrainActivity", started())
    }

    private fun popup(web: WebView): WebView {
        val transport = web.WebViewTransport()
        val msg = Message.obtain(android.os.Handler(Looper.getMainLooper())).apply { obj = transport }
        web.webChromeClient!!.onCreateWindow(web, false, true, msg)
        return transport.webView!!
    }

    @Test fun cuaSoMoi_chinhChuMoBangTai() {
        official(true)
        val (_, web) = browser()
        val tmp = popup(web)
        tmp.webViewClient.shouldOverrideUrlLoading(tmp, request(link))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("PixeldrainActivity", started())
        assertFalse("trang đang xem không bị thay bằng Pixeldrain", shadowOf(web).lastLoadedUrl == link)
    }

    @Test fun cuaSoMoi_khongChinhChuNapTrangNhuCu() {
        official(false)
        val (_, web) = browser()
        val tmp = popup(web)
        tmp.webViewClient.shouldOverrideUrlLoading(tmp, request(link))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(started())
        assertEquals(link, shadowOf(web).lastLoadedUrl)
    }

    @Test fun nutTaiCuaTrang_chiChinhChuNhan() {
        val (_, web) = browser()
        val api = "https://pixeldrain.com/api/file/abc123?download"
        official(false)
        shadowOf(web).downloadListener.onDownloadStart(api, "ua", null, null, 0)
        assertNull(started())
        assertTrue(AppGraph.browserDownloads.jobs.none { it.url == api })
        official(true)
        shadowOf(web).downloadListener.onDownloadStart(api, "ua", null, null, 0)
        assertEquals("PixeldrainActivity", started())
    }

    // ---- Chuyển hướng của một lượt tải + lỗi Pixeldrain ----

    @Test fun luotTaiChuyenHuongSangPixeldrain_chinhChu_doiSangApi_baoLoiThuong() {
        val urls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val done = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            urls += url.toString()
            val reply = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x")
            if (url.host == "example.test") reply.code(302).header("Location", link).body("".toResponseBody()).build()
            else reply.code(403).body("""{"success":false,"value":"ip_download_limited_captcha_required"}""".toResponseBody()).build()
        }.build()
        val downloads = BrowserDownloads(app, client, Prefs(app), { true }, { AppGraph.config.current.downloadHosts })
        downloads.onJobFinished = { done.countDown() }
        val job = downloads.start("https://example.test/file", null, null, null, null)
        assertTrue(done.await(10, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("https://example.test/file", "https://pixeldrain.com/api/file/abc123?download"), urls.toList())
        assertEquals(DlState.FAILED, job.state)
        assertTrue(job.viaPixeldrain)
        assertEquals("https://pixeldrain.com/u/abc123", job.pixeldrainPage)
        assertEquals(PixeldrainHost.errorText("ip_download_limited_captcha_required", 403), job.error)
    }

    // ---- API công khai ----

    private fun api(code: Int, body: String, seen: MutableList<String> = mutableListOf()) = PixeldrainApi(
        OkHttpClient.Builder().addInterceptor { chain ->
            seen += chain.request().url.toString()
            assertNull("không gửi khóa API", chain.request().header("Authorization"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody()).build()
        }.build(),
    )

    @Test fun docDanhSach() = runBlocking {
        val seen = mutableListOf<String>()
        val list = api(200, """{"success":true,"title":"Bộ 2 phần","files":[{"id":"a1","name":"p1.rar","size":10,"views":3},{"id":"b_2","name":"p2.rar","size":20}]}""", seen).list("L1")
        assertEquals("https://pixeldrain.com/api/list/L1", seen.single())
        assertEquals("Bộ 2 phần", list.title)
        assertEquals(listOf("a1", "b_2"), list.files.map { it.id })
    }

    @Test fun tepDaXoaThiBaoLoiThuong() = runBlocking {
        val error = runCatching { api(404, """{"success":false,"value":"not_found","message":"x"}""").info("abc") }.exceptionOrNull()
        assertTrue(error is PixeldrainApi.Refused)
        assertEquals("Tệp này đã bị xóa hoặc link sai.", error!!.message)
    }

    // ---- Bài viết bật sẵn ----

    @Test fun baiViet_chinhChuBatSan_aiDaTatThiGiuTat_banKhacVanTat() {
        official(true)
        assertTrue(AppGraph.feedEnabled)
        AppGraph.prefs.feedEnabled = false
        assertFalse(AppGraph.feedEnabled)
        AppGraph.prefs.feedEnabled = null
        official(false)
        assertFalse(AppGraph.feedEnabled)
    }

    @Test fun khongCoKetLuanChungThuThiKhongPhaiChinhChu() {
        AppGraph.officialBuildOverride = null
        assertFalse("Robolectric/bản debug không khớp chứng thư phát hành", AppGraph.officialBuild)
    }
}
