package vn.aow.monika

import android.Manifest
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment
import ru.playsoftware.j2meloader.config.MonikaWorkDir
import vn.aow.monika.library.SaveVaultFlow
import vn.aow.monika.ui.TestApp
import java.io.File

/** Chưa cho quyền tệp (và bản Google Play) vẫn chơi được game Java; cấp quyền sau đó không làm mất save. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30], shadows = [MonikaWorkDirTest.PrivateDataDir::class])
class MonikaWorkDirTest {
    @Implements(value = ru.playsoftware.j2meloader.config.Config::class, isInAndroidSdk = false)
    class PrivateDataDir {
        companion object {
            @JvmStatic @Implementation fun __staticInitializer__() = Unit
            @JvmStatic @Implementation
            fun getDataDir(): String =
                File(ApplicationProvider.getApplicationContext<android.app.Application>().getExternalFilesDir("j2me"), "data/").path
        }
    }

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val shared get() = File(Environment.getExternalStorageDirectory(), "AowVN Monika")
    private val own get() = app.getExternalFilesDir("j2me")!!
    private fun pick() = MonikaWorkDir.pick(app, "AowVN Monika")
    private fun game(dir: File) = assertTrue(File(dir, "converted/Game").mkdirs())

    @After fun clean() {
        shared.deleteRecursively()
        own.deleteRecursively()
    }

    @Test fun withoutAllFilesAccessJavaGamesUseTheAppsOwnFolder() {
        ShadowEnvironment.setIsExternalStorageManager(false)
        assertEquals(own, pick())
        assertTrue("save phải nằm trên bộ nhớ chung để MicroLoader cắt được đường dẫn", own.path.startsWith(Environment.getExternalStorageDirectory().path))
        ShadowEnvironment.setIsExternalStorageManager(true)
        assertEquals(shared, pick())
    }

    @Test fun grantingAccessLaterKeepsTheGamesAlreadyPlayed() {
        game(own)
        ShadowEnvironment.setIsExternalStorageManager(true)
        assertEquals(own, pick())
        game(shared)
        assertEquals("thư mục chung của bản cũ luôn được ưu tiên", shared, pick())
    }

    @Test @Config(sdk = [29]) fun belowAndroid11TheWritePermissionDecides() {
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertEquals(own, pick())
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertEquals(shared, pick())
    }

    @Test fun savesInTheAppsOwnFolderCanBeExportedWithoutAccess() {
        ShadowEnvironment.setIsExternalStorageManager(false)
        assertEquals(File(own, "data"), SaveVaultFlow.javaData(app))
    }
}
