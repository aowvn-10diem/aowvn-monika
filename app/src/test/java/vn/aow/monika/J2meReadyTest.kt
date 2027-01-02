package vn.aow.monika

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.playsoftware.j2meloader.MonikaReady
import java.io.File

/** Game Java đã chuẩn bị xong thì vào thẳng màn chơi; có gì khác đi thì phải quay về màn chuẩn bị. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class J2meReadyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val jar by lazy { tmp.newFile("game.jar").apply { writeBytes(ByteArray(40)) } }
    private val installed by lazy { File(tmp.root, "j2me/converted/Game_1").apply { mkdirs() } }
    private val config by lazy { File(tmp.root, "j2me/configs/Game_1/config.json") }

    private fun prepare() {
        File(installed, "converted.dex").writeText("dex")
        File(installed, "converted.dex.conf").writeText("MIDlet-Name: Game")
        config.apply { parentFile!!.mkdirs(); writeText("{}") }
        MonikaReady.remember(context, jar.path, "Game", installed.path)
    }

    @Test fun preparedGameOpensThePlayScreen() {
        assertNull(MonikaReady.intentFor(context, jar))
        prepare()
        val intent = MonikaReady.intentFor(context, jar)!!
        assertEquals("javax.microedition.shell.MicroActivity", intent.component!!.className)
        assertEquals(installed.path, intent.dataString)
    }

    @Test fun changedOrIncompleteGameGoesBackToPreparing() {
        prepare()
        File(installed, "converted.dex").delete()
        assertNull(MonikaReady.intentFor(context, jar))
        prepare()
        config.delete()
        assertNull(MonikaReady.intentFor(context, jar))
        prepare()
        assertNotNull(MonikaReady.intentFor(context, jar))
        jar.writeBytes(ByteArray(41))
        assertNull(MonikaReady.intentFor(context, jar))
    }
}
