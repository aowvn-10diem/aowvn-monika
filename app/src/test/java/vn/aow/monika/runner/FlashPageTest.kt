package vn.aow.monika.runner

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = vn.aow.monika.ui.TestApp::class, sdk = [34])
class FlashPageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun gamePageStartsTheGameAndWaitingPageDoesNot() {
        val game = FlashPage.html("https://x/ruffle.js", "/game/Lái%20xe.swf")
        assertTrue(game.contains("""game="\/game\/Lái%20xe.swf"""") || game.contains("""game="/game/Lái%20xe.swf""""))
        assertTrue(FlashPage.html("https://x/ruffle.js", null).contains("game=null;"))
        for (page in listOf(game, FlashPage.html("s", null))) assertFalse("còn chỗ chưa điền: $page", page.contains("\${") && page.contains("\$NAME"))
    }

    /** Ruffle bỏ qua tệp có độ dài ghi trong đầu tệp không khớp, lúc đó trang chờ không bao giờ sẵn sàng. */
    @Test fun emptyMovieHasAValidHeader() {
        val bytes = Regex("""Uint8Array\(\[([\d,]+)]\)""").find(FlashPage.html("s", null))!!.groupValues[1].split(',').map(String::toInt)
        assertEquals("FWS", bytes.take(3).map(Int::toChar).joinToString(""))
        assertEquals(bytes.size, bytes[4])
        assertEquals(listOf(64, 0, 0, 0), bytes.takeLast(4)) // một khung hình rồi kết thúc
    }

    /** Chưa nạp xong thì màn chơi tự mở như thường, không dùng trang dở dang. */
    @Test fun unfinishedPageIsNotHandedOver() {
        FlashWarmup.prepare(context)
        assertNull(FlashWarmup.take(context))
        assertNull(FlashWarmup.take(context))
    }

    @Test fun onlyRecentFlashPlayersGetAWaitingPage() {
        assertFalse(FlashWarmup.wanted(context))
    }
}
