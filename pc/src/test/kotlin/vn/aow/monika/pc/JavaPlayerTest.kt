package vn.aow.monika.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.event.KeyEvent
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.swing.JPanel

class JavaPlayerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val systems = PcCatalog.systems(java = true)
    private val java = systems.single { it.isJava }
    private val code = byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte(), 0, 0)
    private val data by lazy { PcData(tmp.newFolder("dữ liệu")) }

    private fun zip(path: String, vararg entries: Pair<String, ByteArray>) = File(tmp.root, path).also { f ->
        f.parentFile.mkdirs()
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    private fun jar(path: String, midlet: String = "MIDlet-1: Game, /icon.png, game.Main", vararg more: Pair<String, ByteArray>) =
        zip(path, "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\r\n$midlet\r\n".toByteArray(), "game/Main.class" to code, *more)

    private fun game(file: File) = PcGame(file.nameWithoutExtension, java, file)

    @Test fun javaIsOfferedOnlyWhenTheRunnerIsPackaged() {
        assertEquals(12, PcCatalog.systems(java = false).size)
        assertEquals(13, systems.size)
        assertEquals(listOf("jar"), java.extensions)
    }

    @Test fun scanShowsPhoneGamesButNotComputerPrograms() {
        jar("kho/Ninja.jar")
        jar("kho/cong-cu.jar", midlet = "Main-Class: game.Main")
        jar("kho/Có tờ khai.jar", midlet = "Main-Class: game.Main").resolveSibling("Có tờ khai.jad").writeText("MIDlet-1: a,,b")
        File(tmp.root, "kho/Hỏng.jar").writeText("tải dở")
        zip("kho/Nén.zip", "doc.txt" to code, "Rồng.jar" to code)
        zip("kho/Máy khác.zip", "cong-cu.jar" to code, "Zelda.nds" to code)
        val found = GameScanner.scan(File(tmp.root, "kho"), systems)
        assertEquals(mapOf("Ninja.jar" to "java", "Có tờ khai.jar" to "java", "Hỏng.jar" to "java", "Nén.zip" to "java", "Máy khác.zip" to "nds"), found.associate { it.file.name to it.system.id })
    }

    @Test fun brokenGamesAreExplainedBeforeTheyStart() {
        val player = JavaPlayer(data)
        assertNull(player.problem(jar("tốt.jar")))
        assertNull("dòng dài bị ngắt giữa chừng", player.problem(jar("ngắt.jar", midlet = "midlet-1: Tên rất dài, /icon.png, game.\r\n Main")))
        val whole = jar("đủ.jar").readBytes()
        val broken = listOf(
            File(tmp.root, "cụt.jar").apply { writeBytes(whole.copyOf(whole.size - 30)) },
            jar("thiếu mã.jar", midlet = "MIDlet-1: a,,game.Khac"),
            zip("mã hỏng.jar", "META-INF/MANIFEST.MF" to "MIDlet-1: a,,M\n".toByteArray(), "M.class" to ByteArray(9)),
        )
        for (file in broken) assertTrue(file.name, player.problem(file).orEmpty().contains("${file.name} bị hỏng"))
        assertTrue(player.problem(jar("khác.jar", midlet = "Main-Class: a"))!!.contains("không phải game Java"))
    }

    @Test fun exitCodesBecomeVietnameseMessages() {
        val player = JavaPlayer(data)
        val log = tmp.newFile("log.txt")
        fun message(code: Int) = (player.result(game(jar("Ninja.jar")), code, log) as? RetroArch.Result.Failed)?.message
        assertNull(message(0))
        assertTrue(message(JavaPlayer.NO_FENCE)!!.contains("không bật được lớp bảo vệ"))
        assertTrue(message(JavaPlayer.NOT_LOADED)!!.startsWith("Không mở được Ninja"))
        assertTrue(message(-1073741819)!!.startsWith("Game dừng đột ngột"))
        log.writeText("[ERROR] org.recompile.mobile.MIDletLoader: Can't invoke startApp Method: null\n")
        assertTrue(message(0)!!.contains("lỗi ngay lúc khởi động"))
    }

    private fun save(dir: File, text: String, file: String = "rms/Game/diem.rms") = File(dir, file).apply { parentFile.mkdirs(); writeText(text) }

    @Test fun sameNamedGamesKeepSeparateSaveFolders() {
        val a = game(jar("A/Rồng.jar"))
        val b = game(jar("B/rồng.JAR", more = arrayOf("khac.txt" to code)))
        val library = listOf(a, b)
        val slots = SaveSlots(data)
        val dirs = library.map { slots.javaDir(it, library) }
        assertEquals("nằm trong chỗ save của Monika", File(data.saves, "Java/Rồng"), dirs[0])
        assertTrue(dirs[1].startsWith(data.saves))
        assertTrue(dirs[0] != dirs[1])
        save(dirs[0], "của A")
        assertEquals("của A", slots.filesOf(a).single().readText())
        assertEquals(emptyList<File>(), slots.filesOf(b))
        assertEquals("mở lại vẫn đúng chỗ", dirs, library.map { SaveSlots(data).javaDir(it, library) })
    }

    /** Mở sẵn lúc mới xem trang game thì không được giữ chỗ save: game nào chơi trước mới được chỗ cũ. */
    @Test fun lookingAtAGameDoesNotClaimItsSaves() {
        val a = game(jar("A/Rồng.jar"))
        val b = game(jar("B/rồng.JAR", more = arrayOf("khac.txt" to code)))
        val slots = SaveSlots(data)
        assertEquals(File(data.saves, "Java/Rồng"), slots.knownJavaDir(a, listOf(a)))
        assertNull("trùng tên, chưa biết game nào chơi trước", slots.knownJavaDir(a, listOf(a, b)))
        val dir = slots.javaDir(b, listOf(a, b))
        assertEquals(dir, slots.knownJavaDir(b, listOf(a, b)))
        assertNull(slots.knownJavaDir(a, listOf(a)))
    }

    @Test fun identicalJavaGameBringsItsSavesAlong() {
        val a = game(jar("A/Rồng.jar"))
        val slots = SaveSlots(data)
        val from = slots.javaDir(a, listOf(a))
        save(from, "đang chơi")
        save(from, "cấu hình", "config/Game/game.conf")
        val b = game(jar("B/Rồng.jar"))
        val to = slots.javaDir(b, listOf(a, b))
        assertTrue(from != to)
        assertEquals("đang chơi", File(to, "rms/Game/diem.rms").readText())
        assertEquals("cấu hình", File(to, "config/Game/game.conf").readText())
        assertEquals("đang chơi", File(from, "rms/Game/diem.rms").readText())
    }

    /** Tên mà Windows hay rào không nhận được đổi đi; đổi xong mà trùng nhau thì vẫn không chung save. */
    @Test fun awkwardNamesGetUsableSaveFolders() {
        val games = listOf("Game.jar", "Game .jar", "x.dll.jar", "...jar", "${"dài ".repeat(40)}1.jar", "${"dài ".repeat(40)}2.jar").map { game(jar("kho/$it")) }
        // Hai tệp cùng nội dung thì là bản chép của nhau, ở đây cần sáu game khác nhau.
        games.forEachIndexed { i, g -> g.file.appendBytes(ByteArray(i + 1)) }
        val slots = SaveSlots(data)
        val dirs = games.map { slots.javaDir(it, games) }
        assertEquals(dirs.size, dirs.map { it.path.lowercase() }.toSet().size)
        for (dir in dirs) for (part in dir.relativeTo(data.saves).path.split(File.separator)) {
            assertTrue(part, part.isNotEmpty() && part.length <= 90 && '.' !in part && !part.endsWith(" "))
        }
    }

    @Test fun numberRowWorksLikeThePhoneKeypad() {
        val panel = JPanel()
        fun typed(key: Int) = KeyEvent(panel, KeyEvent.KEY_PRESSED, 0, 0, key, KeyEvent.CHAR_UNDEFINED).also { JavaKeys().dispatchKeyEvent(it) }.keyCode
        assertEquals("phím 1 của điện thoại nằm ở phím 7 của bàn phím số", KeyEvent.VK_NUMPAD7, typed(KeyEvent.VK_1))
        assertEquals(KeyEvent.VK_NUMPAD5, typed(KeyEvent.VK_5))
        assertEquals(KeyEvent.VK_NUMPAD3, typed(KeyEvent.VK_9))
        assertEquals(KeyEvent.VK_NUMPAD0, typed(KeyEvent.VK_0))
        assertEquals(KeyEvent.VK_UP, typed(KeyEvent.VK_UP))
    }

    @Test fun triggersCountAsButtons() {
        assertEquals(setOf(Pad.LT, Pad.START), PadState(0x0010, 0, 0, lt = 200).held)
        assertEquals(emptySet<Pad>(), PadState(0, 0, 0, lt = 20, rt = 20).held)
    }
}
