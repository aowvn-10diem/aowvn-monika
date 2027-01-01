package vn.aow.monika

import android.Manifest
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import vn.aow.monika.library.SaveVaultFlow
import vn.aow.monika.ui.TestApp
import java.io.File

/** Android 10 trở xuống chưa cấp quyền bộ nhớ thì không được coi là đọc/ghi được save Java. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [29], shadows = [SaveVaultJavaPermissionTest.SharedDataDir::class])
class SaveVaultJavaPermissionTest {
    @Implements(value = ru.playsoftware.j2meloader.config.Config::class, isInAndroidSdk = false)
    class SharedDataDir {
        companion object {
            val dir: File get() = File(Environment.getExternalStorageDirectory(), "AowVN Monika/data")
            @JvmStatic @Implementation fun __staticInitializer__() = Unit
            @JvmStatic @Implementation fun getDataDir(): String = dir.absolutePath + File.separator
        }
    }

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun sharedJavaFolderNeedsTheStoragePermissionBelowAndroid11() {
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertNull(SaveVaultFlow.javaData(app))
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertEquals(SharedDataDir.dir, SaveVaultFlow.javaData(app))
    }
}
