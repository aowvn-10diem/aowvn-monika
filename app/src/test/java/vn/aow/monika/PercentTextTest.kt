package vn.aow.monika

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp
import vn.aow.monika.util.PercentText

/** Hàm thuần Kotlin phải cho đúng kết quả của `android.net.Uri`, vì link ảnh bìa đã lưu trong máy dựng bằng hàm cũ. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PercentTextTest {
    private fun list(n: String) = javaClass.getResource("/boxarts-$n.txt")!!.readText().lines().filter { it.isNotBlank() }

    @Test fun sameAsAndroidUri() {
        val ascii = (0..127).map(Int::toChar).joinToString("")
        val texts = list("nds") + list("gba") + listOf("", ascii, "Pokémon – Đen & Trắng", "ポケモン", "game 😀", "a+b c", "100%")
        for (t in texts) {
            val encoded = Uri.encode(t)
            assertEquals(encoded, PercentText.encode(t))
            assertEquals(Uri.decode(encoded), PercentText.decode(encoded))
            assertEquals(t, PercentText.decode(encoded))
        }
        for (t in listOf("a+b", "%c3%A9", "không mã hóa")) assertEquals(Uri.decode(t), PercentText.decode(t))
    }

    @Test fun brokenEscapesStayAsTheyAre() {
        for (t in listOf("100%", "%", "%4", "%zz", "50% off")) assertEquals(t, PercentText.decode(t))
    }
}
