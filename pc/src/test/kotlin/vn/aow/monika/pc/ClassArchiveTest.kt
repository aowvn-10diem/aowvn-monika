package vn.aow.monika.pc

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ClassArchiveTest {
    private val root = createTempDirectory("kho lớp").toFile()
    private val app = File(root, "app").apply { mkdirs() }
    private val jar = File(app, "monika-pc.jar").apply { writeText("jar") }

    init { for (name in listOf("monika", "game")) File(app, "lop-$name.txt").writeText("java/lang/Object") }

    @After fun clean() { root.deleteRecursively() }

    private fun archive(at: File = app, dump: (String) -> Boolean = { true }) = ClassArchive(at) { options, dir ->
        assertEquals(at, dir)
        assertTrue("đường dẫn có dấu cách sẽ bị cắt: $options", options.none { ' ' in it || root.path in it })
        val made = options.last().substringAfter('=')
        if (dump(made)) { File(dir, made).writeText("kho ${options[1]}"); true } else false
    }

    @Test fun `ghi đủ hai kho rồi thôi`() {
        assertTrue(archive().isMissing())
        assertTrue(archive().write())
        assertFalse(archive().isMissing())
        assertEquals(listOf("game.jsa", "monika.jsa"), app.list { _, n -> ".jsa" in n }!!.sorted())
    }

    @Test fun `dời thư mục, đổi tệp jar hay danh sách lớp thì ghi lại`() {
        archive().write()
        val moved = File(root, "chỗ khác").also { app.copyRecursively(it) }
        assertTrue(archive(moved).isMissing())
        jar.setLastModified(1_000_000_000_000)
        assertTrue(archive().isMissing())
        archive().write()
        File(app, "lop-game.txt").appendText("\njava/lang/String")
        assertTrue(archive().isMissing())
    }

    @Test fun `ghi hỏng thì giữ kho cũ và lần sau thử lại`() {
        archive().write()
        val old = File(app, "monika.jsa").readText()
        jar.writeText("jar mới")
        assertFalse(archive { false }.write())
        assertEquals(old, File(app, "monika.jsa").readText())
        assertTrue(archive().isMissing())
    }

    @Test fun `bản tự dựng không có danh sách lớp thì không làm gì`() {
        app.listFiles()!!.filter { it.name.startsWith("lop-") }.forEach { it.delete() }
        assertFalse(archive().isMissing())
    }
}
