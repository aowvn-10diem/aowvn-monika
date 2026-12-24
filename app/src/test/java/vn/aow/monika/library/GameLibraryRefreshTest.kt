package vn.aow.monika.library

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.feed.FeedRepository
import vn.aow.monika.ui.TestApp
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Tra được tên/ảnh thì gắn vào danh sách đang có, không đọc lại cả thư viện từ đĩa. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GameLibraryRefreshTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val folders = listOf("d2-lam-moi-a", "d2-lam-moi-b").map { File(GameStorage.games(app), it) }
    private val resolver = OkHttpClient().let { http ->
        GameInfoResolver(app, FeedRepository(http, ConfigRepository(app, http), enabled = { false }))
    }
    private val library = GameLibrary(app, AppGraph.config, resolver)

    @After fun clean() { folders.forEach { it.deleteRecursively() } }

    private fun addJavaGame(dir: File, title: String) {
        dir.mkdirs()
        ZipOutputStream(File(dir, "game.jar").outputStream()).use { z ->
            z.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            z.write("Manifest-Version: 1.0\r\nMIDlet-Name: $title\r\n".toByteArray())
        }
    }

    private fun List<Game>?.mine() = orEmpty().filter { it.dir in folders }

    @Test fun ganTenMoiMaKhongDocLaiDia() = runBlocking {
        assertNull("chưa quét lần nào thì chưa có gì để gắn", library.refreshInfo())
        addJavaGame(folders[0], "Ninja Mau")
        val before = library.list().mine()
        assertEquals(listOf("d2-lam-moi-a"), before.map { it.name })

        resolver.resolveAll(before)
        folders[0].deleteRecursively() // đọc lại đĩa thì game này biến mất
        assertEquals(listOf("Ninja Mau"), library.refreshInfo().mine().map { it.name })
        assertEquals(listOf("Ninja Mau"), library.cached.mine().map { it.name })
    }

    @Test fun gameVuaXoaKhongHienLai() {
        folders.forEach { addJavaGame(it, it.name) }
        val game = library.list().first { it.dir == folders[0] }
        val out = library.deleteWithBackup(game) { GameFolderBackup(file = null, complete = true, notes = emptyList()) }
        assertTrue(out.message, out.deleted)
        assertEquals(listOf(folders[1]), library.refreshInfo().mine().map { it.dir })
    }
}
