package vn.aow.monika.cheats

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp
import java.io.File
import java.io.IOException

/**
 * #714 (phòng ngừa): bộ nhớ đệm .cht hỏng (bị thay bằng thư mục, mất quyền) không được ném ra ngoài —
 * trước đây IOException thoát khỏi coroutine CheatController.prepare() và giết tiến trình khi mở game.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class CheatDbCacheTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val candidate = CheatDb.Candidate("Nintendo - Game Boy Advance", "Pokemon Emerald (USA).cht")
    private val cht = """
        cheats = 1

        cheat0_desc = "Vô hạn tiền"
        cheat0_code = "94000130 00000001"
        cheat0_enable = false
    """.trimIndent()

    /** Đường dẫn đệm y như CheatDb.fetch dựng. */
    private fun cacheFile(): File =
        File(app.filesDir, "cheats-db/" + (candidate.repo + "_" + candidate.file).replace(Regex("[^A-Za-z0-9._-]+"), "_") + ".cht")

    /** [body] null = không có mạng (mọi yêu cầu ném IOException). */
    private fun client(body: String?): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val text = body ?: throw IOException("không có mạng")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
            .body(text.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun dirCache(): File = cacheFile().apply { parentFile?.mkdirs(); mkdirs() }

    @Test fun directoryCacheFallsBackToDownload() {
        dirCache()
        val got = CheatDb(app, client(cht)).fetch(candidate)
        assertEquals(listOf("Vô hạn tiền"), got?.map { it.name })
    }

    @Test fun directoryCacheWithoutNetworkReturnsNullInsteadOfCrashing() {
        dirCache()
        assertNull(CheatDb(app, client(null)).fetch(candidate))
    }

    @Test fun cacheHelperReadsFileAndRejectsDirectory() {
        dirCache()
        assertNull(CheatCache.read(cacheFile()))
        val ok = File(app.filesDir, "cheats-db/ok.cht").apply { writeText("cheats = 0") }
        assertEquals("cheats = 0", CheatCache.read(ok))
        assertNull(CheatCache.read(File(app.filesDir, "cheats-db/khong-co.cht")))
    }
}
