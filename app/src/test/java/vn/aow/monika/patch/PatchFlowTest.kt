package vn.aow.monika.patch

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameStorage
import java.io.File
import java.io.RandomAccessFile

/** Luồng vá Việt hóa: ghi bản đã vá vào thư mục riêng cạnh ROM gốc, đặt tên không đè, báo lỗi bằng tiếng Việt. Bản vá IPS và xdelta tự sinh. */
@RunWith(RobolectricTestRunner::class)
@Config(application = vn.aow.monika.ui.TestApp::class, sdk = [34])
class PatchFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun cleanLibrary() {
        GameStorage.games(context).listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    /** IPS tối thiểu: "PATCH" + (offset 3 byte, độ dài 2 byte, dữ liệu) + "EOF". */
    private fun ips(offset: Int, data: ByteArray): ByteArray =
        "PATCH".toByteArray() +
            byteArrayOf((offset shr 16).toByte(), (offset shr 8).toByte(), offset.toByte()) +
            byteArrayOf((data.size shr 8).toByte(), data.size.toByte()) + data + "EOF".toByteArray()

    private fun rom(folderName: String = "Pokemon"): File {
        val dir = File(GameStorage.games(context), folderName).apply { mkdirs() }
        GameMeta.write(dir, GameMeta(title = folderName, postUrl = "https://aow.vn/p/x"))
        return File(dir, "game.gba").apply { writeBytes(ByteArray(16) { it.toByte() }) }
    }

    private fun patchFile(bytes: ByteArray): Uri = Uri.fromFile(File(tmp.newFolder(), "fix.bin").apply { writeBytes(bytes) })

    private fun run(rom: File, patch: Uri) = runBlocking { PatchFlow.run(context, rom, patch) }

    @Test fun patchedCopyGoesToItsOwnFolderAndOriginalRomIsUntouched() {
        val rom = rom()
        val original = rom.readBytes()

        val message = run(rom, patchFile(ips(2, byteArrayOf(0x7F, 0x7E))))

        assertTrue(message, message.startsWith("Đã vá (IPS)"))
        assertTrue(message.contains("\"Pokemon (Việt hóa)\""))
        val patched = File(GameStorage.games(context), "Pokemon (Việt hóa)/game.gba")
        val expected = original.copyOf().also { it[2] = 0x7F; it[3] = 0x7E }
        assertArrayEquals(expected, patched.readBytes())
        assertArrayEquals(original, rom.readBytes())
        assertFalse(File(patched.parentFile, "game.gba.part").exists())
        // Tên hiển thị của game đã vá kế thừa từ bài viết gốc + hậu tố.
        assertEquals("Pokemon (Việt hóa)", GameMeta.read(patched.parentFile!!)?.title)
    }

    @Test fun secondPatchGetsNumberedFolderInsteadOfOverwriting() {
        val rom = rom()
        val patch = patchFile(ips(0, byteArrayOf(9)))

        run(rom, patch)
        val message = run(rom, patch)

        assertTrue(message, message.contains("\"Pokemon (Việt hóa 2)\""))
        assertTrue(File(GameStorage.games(context), "Pokemon (Việt hóa)/game.gba").isFile)
        assertTrue(File(GameStorage.games(context), "Pokemon (Việt hóa 2)/game.gba").isFile)
    }

    @Test fun romOutsideTheLibraryIsNamedAfterItsFileNotItsFolder() {
        val download = tmp.newFolder("Download")
        val rom = File(download, "Plants vs Zombies.nds").apply { writeBytes(ByteArray(16) { it.toByte() }) }
        val patch = patchFile(ips(0, byteArrayOf(9)))

        val first = run(rom, patch)
        val second = run(rom, patch)

        assertTrue(first, first.contains("\"Plants vs Zombies (Việt hóa)\""))
        assertTrue(second, second.contains("\"Plants vs Zombies (Việt hóa 2)\""))
        assertTrue(File(GameStorage.games(context), "Plants vs Zombies (Việt hóa)/Plants vs Zombies.nds").isFile)
        assertEquals(listOf("Plants vs Zombies.nds"), download.list().orEmpty().toList())
    }

    @Test fun romDeepInsideAGameFolderKeepsTheGameFolderName() {
        val disc = File(rom().parentFile, "disc1").apply { mkdirs() }
        val rom = File(disc, "track.bin").apply { writeBytes(ByteArray(16)) }

        val message = run(rom, patchFile(ips(0, byteArrayOf(9))))

        assertTrue(message, message.contains("\"Pokemon (Việt hóa)\""))
    }

    @Test fun romLooseInTheLibraryFolderIsNamedAfterItsFile() {
        val rom = File(GameStorage.games(context), "Le.gba").apply { writeBytes(ByteArray(16)) }

        val message = run(rom, patchFile(ips(0, byteArrayOf(9))))

        assertTrue(message, message.contains("\"Le (Việt hóa)\""))
    }

    @Test fun discIndexAndCompressedImagesAreRefusedBeforeAnyFolderIsMade() {
        val dir = rom().parentFile!!
        // PPF1 không có khối kiểm tra: áp nhầm vào .cue sẽ ra tệp rác mà vẫn báo thành công.
        val ppf1 = "PPF10".toByteArray() + byteArrayOf(0) + ByteArray(50) + byteArrayOf(0, 0, 0, 0, 1, 9)
        for (name in listOf("game.cue", "game.M3U", "game.chd", "game.pbp", "game.cso")) {
            val disc = File(dir, name).apply { writeText("FILE \"game.bin\" BINARY\n") }

            val message = run(disc, patchFile(ppf1))

            assertTrue(message, message.startsWith("Chưa vá được game dạng .${disc.extension.lowercase()}"))
        }
        assertEquals(listOf("Pokemon"), folders())
        assertEquals(emptyList<String>(), leftoverPatches())
    }

    @Test fun unknownPatchFormatIsRejectedWithoutCreatingFolders() {
        val rom = rom()

        val message = run(rom, patchFile("không phải bản vá".toByteArray()))

        assertEquals("Không nhận ra định dạng bản vá (hỗ trợ IPS, BPS, UPS, xdelta, PPF, APS, RUP).", message)
        assertEquals(listOf("Pokemon"), GameStorage.games(context).list().orEmpty().toList())
    }

    @Test fun truncatedIpsReportsMissingEofAndWritesNothing() {
        val rom = rom()
        val broken = "PATCH".toByteArray() + byteArrayOf(0, 0, 1, 0, 1, 5) // thiếu EOF

        val message = run(rom, patchFile(broken))

        assertTrue(message, message.contains("EOF") || message.contains("cắt cụt"))
        assertEquals(listOf("Pokemon"), GameStorage.games(context).list().orEmpty().toList())
    }

    @Test fun missingPatchFileIsReportedAsFailure() {
        val rom = rom()

        val message = run(rom, Uri.fromFile(File(tmp.root, "khong-ton-tai.ips")))

        assertTrue(message, message.startsWith("Không vá được:") || message == "Không đọc được file bản vá.")
        assertEquals(listOf("Pokemon"), GameStorage.games(context).list().orEmpty().toList())
    }

    @Test fun hugeRomIsRefusedBeforeAnythingIsRead() {
        val rom = rom()
        RandomAccessFile(rom, "rw").use { it.setLength(257L * 1024 * 1024) } // thưa, không tốn dung lượng thật

        val message = run(rom, patchFile(ips(0, byteArrayOf(1))))

        assertEquals("File game quá lớn để vá trong app (257 MB).", message)
        assertEquals(listOf("Pokemon"), GameStorage.games(context).list().orEmpty().toList())
    }

    /** Số nguyên VCDIFF: 7 bit mỗi byte, byte cao đứng trước. */
    private fun vint(value: Int): ByteArray {
        val out = mutableListOf((value and 0x7F).toByte())
        var rest = value shr 7
        while (rest > 0) { out.add(0, ((rest and 0x7F) or 0x80).toByte()); rest = rest shr 7 }
        return out.toByteArray()
    }

    /**
     * Tệp xdelta trần như `xdelta3 -e -S none`: có phần đầu ứng dụng, một cửa sổ có Adler-32.
     * Kết quả = 8 byte đầu của ROM gốc + [added].
     */
    private fun xdelta(romBefore: ByteArray, added: ByteArray): ByteArray {
        val target = romBefore.copyOf(8) + added
        val adler = java.util.zip.Adler32().also { it.update(target) }.value
        val check = ByteArray(4) { (adler shr (24 - 8 * it)).toByte() }
        // COPY 8 byte từ ROM (mã 19, địa chỉ 0), rồi ADD phần mới (mã 1).
        val inst = byteArrayOf(19) + vint(8) + byteArrayOf(1) + vint(added.size)
        val addr = vint(0)
        val body = vint(target.size) + byteArrayOf(0) + vint(added.size) + vint(inst.size) + vint(addr.size) + check + added + inst + addr
        return byteArrayOf(0xD6.toByte(), 0xC3.toByte(), 0xC4.toByte(), 0, 0x04) + vint(3) + "app".toByteArray() +
            byteArrayOf(0x05) + vint(16) + vint(0) + vint(body.size) + body
    }

    private fun folders() = GameStorage.games(context).list().orEmpty().toList()

    private fun leftoverPatches() = context.cacheDir.list().orEmpty().filter { it.startsWith("va-ban-va-") }

    @Test fun bareXdeltaIsRecognisedBySignatureWhateverTheFileName() {
        val rom = rom()
        val original = rom.readBytes()

        val message = run(rom, patchFile(xdelta(original, "Việt".toByteArray()))) // tên tệp "fix.bin"

        assertTrue(message, message.startsWith("Đã vá (xdelta)"))
        val patched = File(GameStorage.games(context), "Pokemon (Việt hóa)/game.gba")
        assertArrayEquals(original.copyOf(8) + "Việt".toByteArray(), patched.readBytes())
        assertArrayEquals(original, rom.readBytes())
        assertEquals("Pokemon (Việt hóa)", GameMeta.read(patched.parentFile!!)?.title)
        assertEquals(emptyList<String>(), leftoverPatches())
    }

    @Test fun xdeltaForAnotherRomExplainsAndLeavesNoFolder() {
        val rom = rom()
        val patch = xdelta(ByteArray(16) { (it + 1).toByte() }, byteArrayOf(1, 2)) // tạo từ ROM khác

        val message = run(rom, patchFile(patch))

        assertTrue(message, message.contains("ROM không đúng bản"))
        assertEquals(listOf("Pokemon"), folders())
        assertEquals(emptyList<String>(), leftoverPatches())
    }

    @Test fun xdeltaIsNotHeldToTheInMemorySizeLimit() {
        val rom = rom()
        val original = rom.readBytes()
        RandomAccessFile(rom, "rw").use { it.setLength(257L * 1024 * 1024) } // thưa, không tốn dung lượng thật

        val message = run(rom, patchFile(xdelta(original, byteArrayOf(7))))

        assertTrue(message, message.startsWith("Đã vá (xdelta)"))
        assertEquals(9L, File(GameStorage.games(context), "Pokemon (Việt hóa)/game.gba").length())
    }

    @Test fun `goi monikapatch o menu va thi chuyen sang man Ghep, ban va tran thi khong`() {
        val requests = vn.aow.monika.ghep.GhepRequests
        requests.pending.value = null
        assertFalse(PatchFlow.handOffToGhep(context, Uri.parse("file:///sdcard/Download/ban.ips")))
        assertEquals(null, requests.pending.value)
        val pack = Uri.parse("file:///sdcard/Download/Game.MonikaPatch")
        assertTrue(PatchFlow.handOffToGhep(context, pack))
        assertEquals(vn.aow.monika.ghep.GhepRequest.Source(pack, "Game.MonikaPatch"), requests.pending.value)
        requests.pending.value = null
    }
}
