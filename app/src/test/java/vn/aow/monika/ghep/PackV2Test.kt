package vn.aow.monika.ghep

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.PackRom
import vn.aow.monika.config.PatchEntry
import vn.aow.monika.library.GameStorage
import vn.aow.monika.patch.PatchPack
import vn.aow.monika.patch.PatchPackException
import vn.aow.monika.ui.TestApp
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.GhepText
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** V214: một gói nhận nhiều bản ROM, mỗi bản một tệp vá, cùng một kết quả. ROM giả sinh ngay trong test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PackV2Test {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private val target = ByteArray(64) { it.toByte() }
    /** Ba "bản nước": mỗi bản khác kết quả đúng một byte, ở ba chỗ khác nhau. */
    private val spots = listOf(10, 20, 30)
    private val roms = spots.map { spot -> target.copyOf().also { it[spot] = 0x7F } }

    /** IPS ghi đúng một byte; áp tệp của bản khác thì kết quả còn sai một byte. */
    private fun ips(spot: Int, value: Byte = target[spot]) =
        "PATCH".toByteArray() + byteArrayOf(0, 0, spot.toByte(), 0, 1, value) + "EOF".toByteArray()

    private val patches = spots.map { ips(it) }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    private fun crc(b: ByteArray) = "%08x".format(CRC32().also { it.update(b) }.value)

    private fun engine(packed: List<ByteArray> = emptyList()) = GhepEngineImpl(
        app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false,
        packedPatch = { sha -> packed.firstOrNull { sha256(it) == sha }?.inputStream() },
    )

    /** manifest dạng 2: `patches.bin` là các tệp vá nối liền. */
    private fun manifest(
        parts: List<ByteArray> = patches, output: String? = sha1(target), format: Int = 2, extraOffset: Long = 0, romSize: Int = 64,
    ): Pair<String, ByteArray> {
        val blob = parts.fold(ByteArray(0)) { a, b -> a + b }
        var at = 0L
        val sources = parts.indices.joinToString(",") { i ->
            val offset = at + if (i == parts.lastIndex) extraOffset else 0
            at += parts[i].size
            """{"crc32":"${crc(roms[i])}","size":$romSize,"nameHint":"Game ($i).gba","offset":$offset,"length":${parts[i].size}}"""
        }
        val out = output?.let { """"outputSha1":"$it","outputSize":64,""" }.orEmpty()
        return """{"formatVersion":$format,"id":"thu-vi","game":"Game thu","system":"gba","patchFormat":"IPS",
            "patchFile":"patches.bin","patchSha256":"${sha256(blob)}",$out"version":"1.0","outputName":"game.gba",
            "sources":[$sources]}""" to blob
    }

    private fun zip(m: Pair<String, ByteArray>, name: String = "v2.monikapatch"): File {
        val f = File(app.cacheDir, name)
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(m.first.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("patches.bin")); z.write(m.second); z.closeEntry()
        }
        return f
    }

    private fun entry(output: String = sha1(target), parts: List<ByteArray> = patches) = PatchEntry(
        id = "thu-vi", title = "Game thu", system = "gba", romCrc32 = crc(roms[0]), romSize = 64,
        patchSha256 = sha256(parts[0]), version = "1.0", outputSha1 = output, outputSize = 64,
        otherRoms = (1..2).map { PackRom(romCrc32 = crc(roms[it]), romSize = 64, patchSha256 = sha256(parts[it])) },
    )

    private fun put(rom: ByteArray) {
        val dir = File(GameStorage.games(app), "Game goc").apply { deleteRecursively(); mkdirs() }
        File(dir, "goc.gba").writeBytes(rom)
    }

    private fun outputs() = GameStorage.games(app).listFiles().orEmpty().filter { "Việt hóa" in it.name }

    @Test fun `goi dang 2 - ROM nao cung duoc va bang dung tep cua no va ra cung mot tep`() = runBlocking {
        for (rom in roms) {
            outputs().forEach { it.deleteRecursively() }
            put(rom)
            val e = engine()
            val info = e.open(Uri.fromFile(zip(manifest())))
            assertEquals(3, info.wanted.size)
            e.apply(info, e.findRoms(info, emptyList()) {}.single())
            assertArrayEquals(target, File(outputs().single(), "game.gba").readBytes())
        }
    }

    @Test fun `Monika Pack dang 2 - tep va nam san trong APK, ROM nao cung ghep dung`() = runBlocking {
        for (rom in roms) {
            outputs().forEach { it.deleteRecursively() }
            put(rom)
            val e = engine(patches)
            val info = e.openEntry(entry())
            e.apply(info, e.findRoms(info, emptyList()) {}.single())
            assertArrayEquals(target, File(outputs().single(), "Game thu.gba").readBytes())
        }
    }

    @Test fun `ROM sai hash khong duoc nhan`() = runBlocking {
        put(ByteArray(64) { 1 })
        val e = engine(patches)
        val info = e.openEntry(entry())
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
    }

    @Test fun `ket qua sai thi bao loi va khong de lai thu muc game`() = runBlocking {
        put(roms[1])
        val bad = listOf(patches[0], ips(20, 0x55), patches[2])
        // Hai bộ nối dùng chung thư mục tạm: mở và ghép xong lần này rồi mới mở lần sau.
        for (fromApk in listOf(true, false)) {
            val e = engine(if (fromApk) bad else emptyList())
            val info = if (fromApk) e.openEntry(entry(parts = bad)) else e.open(Uri.fromFile(zip(manifest(bad))))
            val rom = e.findRoms(info, emptyList()) {}.single()
            try { e.apply(info, rom); fail("phải báo lỗi") } catch (x: GhepException) { assertEquals(GhepText.WRONG_OUTPUT, x.message) }
            assertTrue(outputs().isEmpty())
        }
    }

    private fun rejected(m: Pair<String, ByteArray>) {
        try {
            PatchPack.readManifest(zip(m, "hong.monikapatch"))
            fail("phải từ chối")
        } catch (x: PatchPackException) {
            assertTrue(x.message!!.isNotBlank())
        }
    }

    @Test fun `thieu outputSha1, doan va ngoai tep hoac qua lon thi tu choi goi`() = runBlocking {
        rejected(manifest(output = null))
        rejected(manifest(format = 1)) // dạng 1 không nhận trường của dạng 2
        rejected(manifest(listOf(patches[0], patches[1], ByteArray(9 * 1024 * 1024))))
        // Khai cỡ ROM bằng 0 cũng không lách được: khi đó tính theo outputSize.
        rejected(manifest(listOf(patches[0], patches[1], ByteArray(9 * 1024 * 1024)), romSize = 0))
        put(roms[2])
        val e = engine()
        try {
            val info = e.open(Uri.fromFile(zip(manifest(extraOffset = 1000))))
            e.apply(info, e.findRoms(info, emptyList()) {}.single())
            fail("phải báo lỗi")
        } catch (x: GhepException) {
            assertTrue(outputs().isEmpty())
        }
    }

    /** Gói dạng 1 có bản vá vượt ngưỡng vẫn mở như cũ: app chỉ chặn gói dạng 2. */
    @Test fun `goi dang 1 ban va lon van mo duoc`() = runBlocking {
        val big = ips(10) + ByteArray(9 * 1024 * 1024)
        val m = """{"formatVersion":1,"id":"to-vi","game":"To","system":"gba","patchFormat":"IPS","patchFile":"patches.bin",
            "patchSha256":"${sha256(big)}","version":"1.0","outputName":"game.gba","sources":[{"crc32":"${crc(roms[0])}","size":64}]}"""
        assertEquals("To", engine().open(Uri.fromFile(zip(m to big))).game)
        val one = entry(output = "").copy(otherRoms = emptyList(), outputSize = 0, patchSha256 = sha256(big))
        assertEquals("Game thu", engine(listOf(big)).openEntry(one).game)
    }

    @Test fun `tep goi dang 2 doc du truong, dang 1 bo qua truong moi`() {
        fun json(version: Int, output: String) = """{"formatVersion":$version,"patches":[{"id":"a","title":"A","romCrc32":"a1b2c3d4",
            "patchSha256":"${"a".repeat(64)}","outputSha1":"$output","outputSize":64,
            "otherRoms":[{"romCrc32":"11223344","patchSha256":"${"b".repeat(64)}","romRegion":"Europe"}]}]}"""
        val two = PackFile.parse(json(2, "c".repeat(40))).single()
        assertEquals("11223344", two.otherRoms.single().romCrc32)
        val one = PackFile.parse(json(1, "c".repeat(40))).single()
        assertTrue(one.otherRoms.isEmpty() && one.outputSha1.isEmpty())
        assertTrue(PackFile.parse(json(2, "")).isEmpty())
    }
}
