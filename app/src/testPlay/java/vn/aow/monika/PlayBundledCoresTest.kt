package vn.aow.monika

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.azahar.AzaharModule
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.pack.PackManager
import vn.aow.monika.pack.SimpleModule
import vn.aow.monika.runner.CoreManager
import vn.aow.monika.runner.RuffleSource
import java.io.File
import java.io.IOException

/**
 * V212: bản Play không tải/nạp mã thực thi từ mạng. Lõi libretro đóng sẵn trong APK (jniLibs, tên
 * `lib<id>_libretro_android.so`), thiếu lõi thì báo lời thường; các lớp tải của bản GitHub không có mặt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class PlayBundledCoresTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @get:Rule val temp = TemporaryFolder()
    private lateinit var libDir: File

    @Before fun setUp() {
        libDir = temp.newFolder("arm64")
        app.applicationInfo.nativeLibraryDir = libDir.absolutePath
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() { Dispatchers.resetMain() }

    private fun config() = ConfigRepository(app, OkHttpClient())
    private fun manager() = CoreManager(app, config())
    private fun bundle(id: String) = File(libDir, CoreManager.bundledName(id)).apply { writeBytes(ByteArray(64) { 1 }) }

    @Test fun bundledCoreIsReturnedFromNativeLibraryDir() = runBlocking {
        val so = bundle("mgba")
        val cores = manager()
        assertEquals("libmgba_libretro_android.so", so.name)
        assertTrue(cores.supports("mgba"))
        assertTrue(cores.isReady("mgba"))
        assertEquals(so, cores.ensureCore("mgba"))
        assertEquals(config().current.cores.getValue("mgba").version, cores.installedVersion("mgba"))
        assertTrue("Bản Play không có lõi nào phải tải", cores.missing(listOf("mgba", "ppsspp")).isEmpty())
        assertEquals(0, cores.prefetchWithProgress(listOf("mgba")) { _, _, _, _ -> })
        assertTrue(cores.info("mgba").contains("Google Play"))
    }

    @Test fun missingCoreIsUnsupportedWithPlainMessage() = runBlocking {
        val cores = manager()
        assertFalse(cores.supports("ppsspp"))
        assertFalse(cores.isReady("ppsspp"))
        assertNull(cores.installedVersion("ppsspp"))
        val error = runCatching { cores.ensureCore("ppsspp") }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(CoreManager.UNSUPPORTED, error!!.message)
        val text = cores.failureText(error)
        assertEquals("Bản Google Play chưa hỗ trợ hệ máy này.", text)
        assertFalse("Bản Play không khuyên kiểm tra mạng", text.contains("mạng"))
    }

    @Test fun emptyOrUncataloguedCoreFileIsNotSupported() {
        File(libDir, CoreManager.bundledName("ppsspp")).writeBytes(ByteArray(0))
        bundle("snes9x") // có tệp nhưng catalog Play không giữ lõi Non-commercial
        val cores = manager()
        assertFalse(cores.supports("ppsspp"))
        assertFalse(cores.supports("snes9x"))
        assertFalse("Lõi nằm trong APK, không xóa được", cores.delete("mgba"))
    }

    @Test fun downloadPacksAndEnginesAreUnsupported() = runBlocking {
        val repo = config()
        val packs = SimpleModule(app, repo)
        for (id in listOf(PackManager.KIRIKIRI, PackManager.RGSS, PackManager.ONSYURI, PackManager.SEVENZIP, PackManager.RENPY8)) {
            assertFalse(packs.supported(id))
            assertFalse(PackManager.needed(id))
            assertTrue(runCatching { PackManager.install(id) {} }.exceptionOrNull() is IOException)
            assertTrue(runCatching { packs.ensure(id, "x") }.exceptionOrNull() is IOException)
        }
        val azahar = AzaharModule(app, repo)
        assertFalse(azahar.available())
        assertFalse(azahar.ready())
        assertThrows(UnsatisfiedLinkError::class.java) { azahar.load() }
        assertTrue(PackManager.prefetch(app, listOf(PackManager.KIRIKIRI)).isSuccess)
    }

    @Test fun githubOnlyDownloadClassesAreNotInPlay() {
        for (name in listOf("vn.aow.monika.pack.PackWorker", "vn.aow.monika.pack.PackChoiceReceiver")) {
            assertThrows(ClassNotFoundException::class.java) { Class.forName(name) }
        }
    }

    @Test fun ruffleIsServedOnlyAsFlatBundledAssets() {
        assertEquals("application/wasm", RuffleSource.mimeOf("ruffle_web_bg.ABC.wasm"))
        assertEquals("text/javascript", RuffleSource.mimeOf("ruffle.js"))
        for (bad in listOf("../monika-config.json", "sub/ruffle.js", ".hidden", "", "a..b.js")) {
            assertNull(bad, RuffleSource.serve(app.assets, bad))
        }
        assertEquals("ruffle/", RuffleSource.LOCAL_PREFIX)
    }

    /** Thư mục module `app`, không phụ thuộc thư mục làm việc của Gradle. */
    private fun appModule(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "src/play").isDirectory) dir = dir.parentFile
        return dir ?: error("Không tìm thấy thư mục app/src/play từ ${File("").absolutePath}")
    }

    /** Quét nguồn bản Play của các lớp thay thế: không có HTTP hay nạp thư viện từ tệp tải về. */
    @Test fun playReplacementsHaveNoNetworkOrDynamicLoading() {
        val files = listOf(
            "runner/CoreManager.kt", "runner/RuffleSource.kt", "pack/SimpleModule.kt", "pack/PackManager.kt",
            "azahar/AzaharModule.kt", "library/SevenZipPack.kt",
            // V212 PR 2b: module lõi do Google Play tải và cài, app không tự tải hay nạp tệp tải về.
            "runner/CoreModules.kt", "runner/PlayCoreModules.kt", "runner/CoreModuleConfirmActivity.kt",
        ).map { File(appModule(), "src/play/java/vn/aow/monika/$it") }
        val banned = listOf("okhttp3", "System.load(", "System.loadLibrary(", "Request.Builder", "HttpURLConnection", "DexClassLoader")
        val hits = files.flatMap { file ->
            assertTrue("Thiếu bản Play: $file", file.isFile)
            val text = file.readText()
            banned.filter { text.contains(it) }.map { "${file.name}: $it" }
        }
        assertTrue("Bản Play còn mã tải/nạp từ mạng:\n" + hits.joinToString("\n"), hits.isEmpty())
        // Các lớp tải thật chỉ còn ở bản GitHub, không quay lại mã chung.
        for (path in listOf("runner/CoreManager.kt", "pack/SimpleModule.kt", "pack/PackManager.kt", "azahar/AzaharModule.kt")) {
            assertFalse("$path không được nằm ở src/main", File(appModule(), "src/main/java/vn/aow/monika/$path").exists())
            assertTrue("$path bản GitHub phải còn", File(appModule(), "src/github/java/vn/aow/monika/$path").isFile)
        }
        assertNotNull(PlayBundledCoresTest::class.java)
    }
}
