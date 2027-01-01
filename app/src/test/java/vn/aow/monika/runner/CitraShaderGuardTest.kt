package vn.aow.monika.runner

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp

/** #760: chỉ máy đã sập vì shader 3DS mới đổi sang cách vẽ an toàn, và người chơi vẫn bật lại được. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class CitraShaderGuardTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val crash = listOf(
        "E Libretro Core: Render.OpenGL <Error> gl_shader_util.cpp:LoadProgram:106: Error linking shader:",
        "E Libretro Core: Geometry shader is not compiled.",
        "E Libretro Core: Shader not linked",
    )

    @After fun clean() {
        app.getSharedPreferences("citra-shader-guard", 0).edit().clear().commit()
        CoreOptions.reset(app, "citra")
    }

    private fun option() = CoreOptions.initial(app, "citra", CitraShaderGuard.defaults(app, "citra"))[CitraShaderGuard.OPTION]

    @Test fun healthyDeviceKeepsTheCoreDefault() {
        assertFalse(CitraShaderGuard.learn(app, "citra", listOf("E Libretro Core: Service.FS <Error> thiếu tệp")))
        assertEquals(null, option())
    }

    @Test fun shaderCrashTurnsHardwareShadersOffNextTime() {
        CoreOptions.save(app, "citra", CitraShaderGuard.OPTION, "enabled")
        assertTrue(CitraShaderGuard.learn(app, "citra", crash))
        assertEquals("disabled", option())
        // Người chơi tự bật lại sau đó: lựa chọn của họ thắng.
        CoreOptions.save(app, "citra", CitraShaderGuard.OPTION, "enabled")
        assertEquals("enabled", option())
    }

    @Test fun otherCoresAreNeverTouched() {
        assertFalse(CitraShaderGuard.learn(app, "ppsspp", crash))
        assertTrue(CitraShaderGuard.defaults(app, "ppsspp").isEmpty())
    }
}
