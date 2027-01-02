package vn.aow.monika.ui

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.R

/**
 * Hết màn chờ, androidx.core.splashscreen đặt lại thanh hệ thống theo Theme.Monika (sau enableEdgeToEdge).
 * Theme phải trong suốt và chọn đúng màu biểu tượng, không thì đầu app có dải xám, giờ và pin khó đọc.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class SystemBarThemeTest {
    private fun attr(id: Int): Int {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val theme = context.resources.newTheme().apply { applyStyle(R.style.Theme_Monika, true) }
        return TypedValue().also { assertEquals(true, theme.resolveAttribute(id, it, true)) }.data
    }

    private fun check(lightBars: Boolean) {
        assertEquals(Color.TRANSPARENT, attr(android.R.attr.statusBarColor))
        assertEquals(Color.TRANSPARENT, attr(android.R.attr.navigationBarColor))
        assertEquals(lightBars, attr(android.R.attr.windowLightStatusBar) != 0)
        assertEquals(lightBars, attr(android.R.attr.windowLightNavigationBar) != 0)
    }

    @Test @Config(qualifiers = "notnight") fun darkIconsOnTheLightTheme() = check(lightBars = true)

    @Test @Config(qualifiers = "night") fun lightIconsOnTheDarkTheme() = check(lightBars = false)
}
