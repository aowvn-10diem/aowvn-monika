package vn.aow.monika.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.HexFormat

class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()

    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val publicHex = HexFormat.of().formatHex(keys.public.encoded).takeLast(64)
    private val releases = "https://github.com/aowvn-10diem/aowvn-monika/releases"
    private var clock = 1_800_000_000_000L
    private var reads = 0

    private fun signed(json: String): ByteArray {
        val signature = Signature.getInstance("Ed25519").run { initSign(keys.private); update(json.toByteArray()); sign() }
        return "v1:${HexFormat.of().formatHex(signature)}\n$json".toByteArray()
    }

    private fun config(code: Int = 2, url: String = "$releases/tag/pc-v0.2.0", name: String = "0.2.0") =
        """{"configVersion":90,"pcApp":{"latestVersionCode":$code,"latestVersionName":"$name","url":"$url","changelog":"Thêm máy mới"}}"""

    private fun check(served: () -> ByteArray, installed: Int = 1, official: Boolean = true) =
        UpdateCheck(tmp.root, installed, official, publicKey = publicHex, now = { clock }, read = { reads++; served() })

    @Test fun reportsANewerVersionOnly() {
        assertEquals("0.2.0", check({ signed(config()) }).find()?.latestVersionName)
        assertNull(check({ signed(config()) }, installed = 2).find())
        assertNull(check({ signed(config()) }, installed = 3).find())
    }

    @Test fun staysSilentWhenTheConfigHasNoPcApp() = assertNull(check({ signed("""{"configVersion":85}""") }).find())

    @Test fun asksTheServerOnceADay() {
        val check = check({ signed(config()) })
        repeat(3) { assertNotNull(check.find()) }
        assertEquals(1, reads)
        clock += 25 * 60 * 60 * 1000L
        assertNotNull(check.find())
        assertEquals(2, reads)
    }

    @Test fun wrongSignatureOrNoNetworkIsIgnored() {
        val good = signed(config())
        for (bad in listOf(good.copyOf().also { it[it.size - 3] = 'x'.code.toByte() }, config().toByteArray(), "v1:abc\n{}".toByteArray(), ByteArray(0))) assertNull(check({ bad }).find())
        assertNull(check({ throw IOException("mất mạng") }).find())
        assertNull(UpdateCheck(tmp.root, 1, true, now = { clock }, read = { good }).find()) // khóa thật không nhận chữ ký của khóa thử
    }

    @Test fun editedCacheFileCannotBringInALink() {
        assertNotNull(check({ signed(config()) }).find())
        File(tmp.root, "config-da-ky.json").apply { val at = lastModified(); writeText(readText().replace("Thêm máy mới", "Bản giả")); setLastModified(at) }
        assertNull(check({ throw IOException() }).find())
    }

    @Test fun selfBuiltAppNeverAsks() {
        assertNull(check({ signed(config()) }, official = false).find())
        assertNull(check({ signed(config()) }, installed = 0).find())
        assertEquals(0, reads)
    }

    @Test fun onlyOfficialDownloadPagesAreTrusted() {
        val check = check({ ByteArray(0) })
        for (good in listOf(releases, "$releases/tag/pc-v0.2.0", "https://monika.aow.vn/", "https://monika.aow.vn/pc/")) assertTrue(good, check.trusted(good))
        for (bad in listOf(
            "http://monika.aow.vn/", "https://github.com/ke-xau/monika/releases", "$releases-gia/x", "$releases/../../../ke-xau", "$releases/%2E%2e/x",
            "https://monika.aow.vn.ke-xau.com/", "https://monika.aow.vn@ke-xau.com/", "https://ke-xau.com/?https://monika.aow.vn/", "file:///C:/x.exe", "",
        )) assertFalse(bad, check.trusted(bad))
        assertNull(check({ signed(config(url = "https://ke-xau.com/monika.zip")) }).find())
    }

    /** Khóa và địa chỉ phải trùng với app Android. */
    @Test fun usesTheSameKeyAndAddressAsAndroid() {
        val config = File("../app/src/main/java/vn/aow/monika/config")
        assertTrue(File(config, "ConfigSignature.kt").readText().contains("PUBKEY_HEX = \"${UpdateCheck.PUBLIC_KEY}\""))
        val pages = Regex("PAGES_CONFIG_URL = \"([^\"]+)\"").find(File(config, "ConfigEndpoints.kt").readText())!!.groupValues[1]
        assertEquals(UpdateCheck.URL, pages.replace("config.json", "config.signed.json"))
    }
}
