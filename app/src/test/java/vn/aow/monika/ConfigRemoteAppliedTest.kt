package vn.aow.monika

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.ui.TestApp
import java.io.File

/** V157: cờ "cấu hình đến từ máy chủ" — chỉ khi có cờ này mới được chặn bản cũ. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ConfigRemoteAppliedTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val cache get() = File(app.filesDir, ConfigRepository.ASSET_NAME)
    private val bundled get() = ConfigRepository.parse(app.assets.open(ConfigRepository.ASSET_NAME).bufferedReader().use { it.readText() }).configVersion
    private var reply = ""
    private fun repo() = ConfigRepository(app, OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(reply.toResponseBody("application/json".toMediaType())).build()
    }.build(), configPublicKeyHex = "")
    private fun valid(version: Int) = """{"configVersion":$version,"feed":{"url":"https://example.test/feed"}}"""

    @Before fun clean() {
        listOf(cache, File(cache.path + ".new"), File(cache.path + ".bak"), File(app.filesDir, "config.checked"), File(app.filesDir, "diag"))
            .forEach { it.deleteRecursively() }
    }

    @Test fun freshInstallWithBundledConfigOnlyIsNotServerSourced() {
        assertFalse(repo().remoteApplied.value)
    }

    @Test fun cachedConfigFromEarlierDownloadCountsAsServerSourced() {
        cache.writeText(valid(bundled + 5))
        assertTrue(repo().remoteApplied.value)
    }

    @Test fun invalidCacheFallsBackToBundledAndIsNotServerSourced() {
        cache.writeText("""{"configVersion":${bundled + 5},"feed":{"url":"javascript:alert(1)"}}""")
        val r = repo()
        assertFalse(r.remoteApplied.value)
        assertFalse(r.current.configVersion == bundled + 5)
    }

    /** #904: vừa cập nhật app thì bản cấu hình đã tải trước đó thấp hơn bản đóng trong APK: bình thường, không phải lỗi. */
    @Test fun cacheOlderThanTheUpdatedApkIsSkippedWithoutAnErrorReport() {
        cache.writeText(valid(bundled - 1))
        val r = repo()
        assertTrue(r.current.configVersion == bundled)
        assertFalse(r.remoteApplied.value)
        assertTrue(vn.aow.monika.diag.Diagnostics.list(app).none { it.component == "app:config" })
    }

    /** Bản đã tải bị hỏng thật thì vẫn phải có báo cáo. */
    @Test fun brokenCacheStillLeavesAReport() {
        cache.writeText("""{"configVersion":${bundled + 5},"feed":{"url":"javascript:alert(1)"}}""")
        repo()
        assertTrue(vn.aow.monika.diag.Diagnostics.list(app).any { it.component == "app:config" })
    }

    @Test fun successfulRefreshFlipsTheFlag() = runBlocking {
        val r = repo()
        assertFalse(r.remoteApplied.value)
        reply = valid(bundled + 10)
        assertTrue(r.refresh(force = true).isSuccess)
        assertTrue(r.remoteApplied.value)
    }

    /** Tiến trình game dựng sẵn từ trước phải thấy cấu hình mà app vừa tải, nếu không nó chạy theo phiên bản lõi cũ. */
    @Test fun aWaitingProcessPicksUpTheConfigAnotherProcessJustSaved() = runBlocking {
        val waiting = repo()
        waiting.rereadIfChanged()
        assertTrue(waiting.current.configVersion == bundled)
        reply = valid(bundled + 7)
        assertTrue(repo().refresh(force = true).isSuccess)
        waiting.rereadIfChanged()
        assertTrue(waiting.current.configVersion == bundled + 7)
        assertTrue(waiting.remoteApplied.value)
    }

    @Test fun theVersionIsReadWithoutBuildingTheConfig() {
        val text = app.assets.open(ConfigRepository.ASSET_NAME).bufferedReader().use { it.readText() }
        assertTrue(ConfigRepository.versionOf(text) == bundled)
        assertTrue(ConfigRepository.versionOf("{}") == null)
    }

    /** Cùng lý do với cấu hình: người chơi sửa Cài đặt sau khi tiến trình game đã được dựng sẵn. */
    @Test fun aWaitingProcessPicksUpChangedSettings() {
        val waiting = Prefs(app)
        waiting.emuPerf = "lite"
        app.getSharedPreferences("monika", android.content.Context.MODE_PRIVATE).edit().commit()
        val file = File(app.dataDir, "shared_prefs/monika.xml")
        file.writeText(file.readText().replace(">lite<", ">toi-da<"))
        assertTrue(waiting.emuPerf == "lite")
        waiting.reread()
        assertTrue(waiting.emuPerf == "toi-da")
    }
}
