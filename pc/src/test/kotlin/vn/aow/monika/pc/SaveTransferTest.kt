package vn.aow.monika.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.library.GameSaveManifest
import vn.aow.monika.library.SaveFormats
import vn.aow.monika.library.SavePack
import vn.aow.monika.library.SaveTransferException
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** Tệp mẫu trong `app/src/test/resources/save`: `GameSaveTransferTest` của Android đọc và tạo lại đúng những tệp này. */
class SaveTransferTest {
    @get:Rule val tmp = TemporaryFolder()

    private val data by lazy { PcData(tmp.newFolder("Bình Minh")) }
    private val home by lazy { tmp.newFolder("ra") }
    private val retroArch by lazy { RetroArch(home, data) }
    private val transfer by lazy { SaveTransfer(data, retroArch) }

    private fun fixture(name: String) = File(System.getProperty("saveMau"), "$name.zip")
    private fun entries(zip: File) = zip.inputStream().use { SavePack.read(zip.name, it) }
    private fun game(system: String, name: String = "Fixture", ext: String = if (system == "ps1") "cue" else system, rom: String = ROM) =
        File(tmp.root, "Game/$name.$ext").let { it.parentFile.mkdirs(); it.writeText(rom); PcGame(name, PcCatalog.systems.first { s -> s.id == system }, it) }
    private fun PcGame.ram() = File(data.saves, "${system.coreFolder}/${file.nameWithoutExtension}.srm").apply { parentFile.mkdirs() }
    private fun pack(files: Map<String, ByteArray>, manifest: GameSaveManifest) =
        tmp.newFile().also { SavePack.write(it.outputStream(), files, manifest) }
    private fun refused(says: String, block: () -> Unit) {
        val e = assertThrows(SaveTransferException::class.java) { block() }
        assertTrue(e.message, says in e.message!!)
    }

    @Test fun readsWhatAndroidWritesByteForByte() {
        for ((id, size) in SIZES) {
            val game = game(id)
            val done = transfer.import(game, listOf(game), fixture("android-$id"))
            assertArrayEquals(id, ram(id, size), retroArch.slots.ramOf(game)!!.readBytes())
            assertNull("chưa có save thì không có gì để sao lưu", done.backup)
            assertTrue(done.message, "Save nhanh của điện thoại" in done.message)
            assertEquals("không ghi save nhanh của điện thoại", emptyList<File>(), data.states.walk().filter { it.isFile }.toList())
        }
    }

    @Test fun writesExactlyWhatTheAndroidTestReads() {
        for ((id, size) in SIZES) {
            val game = game(id)
            game.ram().writeBytes(ram(id, size))
            val out = File(tmp.root, "$id.zip")
            transfer.export(game, out)
            val (mine, sample) = entries(out) to entries(fixture("pc-$id"))
            assertEquals(sample.keys.toList(), mine.keys.toList())
            sample.forEach { (name, bytes) -> assertArrayEquals("$id $name", bytes, mine[name]) }
        }
    }

    /** RetroArch đọc save theo tên tệp `.zip`, còn mã game phải là của ROM bên trong như trên điện thoại. */
    @Test fun zippedGameMatchesTheUnpackedRomOnThePhone() {
        val zip = File(tmp.root, "Tên Việt.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("trong/Fixture.gba")); it.write(ROM.toByteArray()) }
        val game = GameScanner.scan(tmp.root).single { it.file == zip }
        transfer.import(game, listOf(game), fixture("android-gba"))
        assertArrayEquals(ram("gba", 32768), File(data.saves, "mGBA/Tên Việt.srm").readBytes())
        val out = File(tmp.root, "ra.zip")
        transfer.export(game, out)
        assertArrayEquals(entries(fixture("pc-gba"))[SavePack.MANIFEST], entries(out)[SavePack.MANIFEST])
    }

    @Test fun oldSaveIsBackedUpAndCanBeImportedAgain() {
        val game = game("gba")
        val old = ByteArray(8192) { 9 }
        game.ram().writeBytes(old)
        val auto = File(data.states, "mGBA/Fixture.state.auto").apply { parentFile.mkdirs(); writeText("tự động") }
        val quick = File(data.states, "mGBA/Fixture.state1").apply { writeText("nhanh") }
        val first = transfer.import(game, listOf(game), fixture("android-gba")).backup!!
        assertArrayEquals(old, File(first, "Fixture.srm").readBytes())
        assertEquals("tự động", File(first, "Fixture.state.auto").readText())
        assertFalse("save tự động cũ sẽ che mất save vừa nhập", auto.exists())
        assertEquals("nhanh", quick.readText())

        val second = transfer.import(game, listOf(game), File(first, "Fixture.srm")).backup!!
        assertArrayEquals(old, game.ram().readBytes())
        assertArrayEquals("mỗi lần nhập một bản sao lưu riêng", ram("gba", 32768), File(second, "Fixture.srm").readBytes())
        assertArrayEquals(old, File(first, "Fixture.srm").readBytes())
    }

    @Test fun badFilesAreRefusedAndTheOldSaveStays() {
        val game = game("gba")
        val old = ByteArray(8192) { 9 }
        game.ram().writeBytes(old)
        val good = transfer.manifest(game)
        val ram = mapOf(SavePack.RAM to ram("gba", 32768))
        val android = fixture("android-gba").readBytes()
        fun file(name: String, bytes: ByteArray) = File(tmp.root, name).apply { writeBytes(bytes) }
        val cases = mapOf(
            "khớp hệ" to fixture("android-nds"),
            "khớp file game" to pack(ram, good.copy(gameSha256 = "0".repeat(64))),
            "lõi giả lập khác" to pack(ram, good.copy(core = "vba")),
            "Danh sách file" to pack(ram, good.copy(files = listOf(SavePack.RAM, "state/slot1.state"))),
            "kích thước" to pack(mapOf(SavePack.RAM to ByteArray(1000)), good),
            "chỉ có save nhanh" to pack(mapOf("state/slot1.state" to byteArrayOf(1)), good.copy(files = listOf("state/slot1.state"))),
            "Tên file save" to file("Game khác.sav", ByteArray(8192)),
            "quá ngắn" to file("Fixture.sav", ByteArray(0)),
            "hỏng" to file("cụt.zip", android.copyOf(android.size / 2)),
            "không có save" to file("Fixture.zip", "PK".toByteArray() + ByteArray(40) { 7 }),
            "tệp save" to File(tmp.root, "không có.zip"),
        )
        for ((says, from) in cases) {
            refused(says) { transfer.import(game, listOf(game), from) }
            assertArrayEquals(says, old, game.ram().readBytes())
        }
        assertFalse("bị từ chối thì không để lại bản sao lưu thừa", data.backups.exists())
    }

    @Test fun failureWhileWritingKeepsTheOldSave() {
        val game = game("gba")
        val old = ByteArray(8192) { 9 }
        game.ram().writeBytes(old)
        val auto = File(data.states, "mGBA/Fixture.state.auto").apply { parentFile.mkdirs(); writeText("tự động") }
        val broken = SaveTransfer(data, retroArch, write = { file, bytes -> file.writeBytes(bytes.copyOf(100)); throw IOException("đầy ổ") })
        assertThrows(IOException::class.java) { broken.import(game, listOf(game), fixture("android-gba")) }
        assertArrayEquals(old, game.ram().readBytes())
        assertEquals("tự động", auto.readText())
        assertEquals("không để lại tệp ghi dở", listOf("Fixture.srm"), game.ram().parentFile.list()!!.toList())
    }

    @Test fun exportRefusesMissingOrOddSave() {
        val game = game("gba")
        val out = File(tmp.root, "ra.zip").apply { writeText("tệp cũ của người dùng") }
        refused("chưa có save") { transfer.export(game, out) }
        game.ram().writeBytes(ByteArray(1000))
        refused("kích thước") { transfer.export(game, out) }
        assertEquals("tệp cũ của người dùng", out.readText())
    }

    @Test fun nothingMovesWhileAGameIsOpen() {
        // Game mở từ cửa sổ Monika khác: chỉ còn thấy qua tiến trình retroarch.exe của chính bản này.
        val sleep = File("/bin/sleep")
        assumeTrue(sleep.canExecute())
        val game = game("gba")
        val exe = sleep.copyTo(File(home, "retroarch.exe")).apply { setExecutable(true) }
        val running = ProcessBuilder(exe.path, "30").start()
        try {
            refused("thoát game") { transfer.import(game, listOf(game), fixture("android-gba")) }
            assertFalse(game.ram().exists())
        } finally { running.destroyForcibly().waitFor() }
        transfer.import(game, listOf(game), fixture("android-gba"))
        assertTrue(game.ram().exists())
        // Game mở từ chính cửa sổ này.
        retroArch.whileIdle { thread { refused("thoát game") { transfer.export(game, File(tmp.root, "x.zip")) } }.join() }
        assertFalse(File(tmp.root, "x.zip").exists())
    }

    /** Hai game trùng tên: save nhập vào phải nằm đúng chỗ của game đang mở trang. */
    @Test fun sameNamedGamesDoNotShareTheImportedSave() {
        val a = game("gba")
        val b = File(tmp.root, "B/Fixture.gba").let { it.parentFile.mkdirs(); it.writeText("$ROM 2"); PcGame("Fixture", a.system, it) }
        val library = listOf(a, b)
        retroArch.slots.slotOf(a, library)
        a.ram().writeBytes(ByteArray(8192) { 1 })
        val from = pack(mapOf(SavePack.RAM to ByteArray(8192) { 2 }), transfer.manifest(b))
        transfer.import(b, library, from)
        assertTrue(a.ram().readBytes().all { it == 1.toByte() })
        assertTrue(retroArch.slots.ramOf(b)!!.readBytes().all { it == 2.toByte() })
    }

    @Test fun onlySystemsWithTheSameSaveShowTheButtons() {
        val shown = PcCatalog.systems.filter { transfer.supports(PcGame("x", it, File("x"))) }.map { it.id }.toSet()
        assertEquals(setOf("gba", "nds", "ps1"), shown)
        PcCatalog.config.saveTransfer.validate()
        assertTrue("mọi hệ phải biết thư mục save của lõi", PcCatalog.systems.all { it.coreFolder.isNotEmpty() })
        assertTrue(SaveFormats.safePath(SavePack.RAM))
    }

    companion object {
        private const val ROM = "synthetic ROM identity fixture, not a playable ROM"
        private val SIZES = mapOf("gba" to 32768, "nds" to 524288, "ps1" to 131072)

        /** Cùng công thức với bên Android; PS1 cần thêm phần đầu của thẻ nhớ. */
        private fun ram(system: String, size: Int) = ByteArray(size) { (it * 31 + it / 256).toByte() }.also {
            if (system != "ps1") return@also
            it[0] = 'M'.code.toByte(); it[1] = 'C'.code.toByte()
            it[127] = it.take(127).fold(0) { sum, b -> sum xor b.toInt() }.toByte()
        }
    }
}
