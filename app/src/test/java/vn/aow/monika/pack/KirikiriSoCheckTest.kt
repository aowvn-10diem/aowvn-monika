package vn.aow.monika.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Kiểm [KirikiriSoCheck] / [KirikiriLibLoader]: .so lõi hỏng phải bị chặn trước khi `System.load`. */
class KirikiriSoCheckTest {
    private fun dir() = Files.createTempDirectory("so-check").toFile()

    /** ELF tối thiểu: đúng magic, [elfClass] ở byte 4, little-endian ở byte 5, `e_machine` ở byte 18-19. */
    private fun elf(machine: Int, elfClass: Int = if (machine == 183) 2 else 1, extra: Int = 4096): File {
        val bytes = ByteArray(20 + extra)
        bytes[0] = 0x7f
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = elfClass.toByte()
        bytes[5] = 1
        bytes[16] = 3 // ET_DYN
        bytes[18] = (machine and 0xff).toByte()
        bytes[19] = ((machine shr 8) and 0xff).toByte()
        return File(dir(), "lib.so").apply { writeBytes(bytes) }
    }

    private fun file(name: String, text: String) = File(dir(), name).apply { writeText(text) }

    @Test fun validArm64LibraryPasses() {
        assertNull(KirikiriSoCheck.check(elf(183)))
    }

    @Test fun validArmLibraryPasses() {
        assertNull(KirikiriSoCheck.check(elf(40)))
    }

    @Test fun missingFileIsRejected() {
        val problem = KirikiriSoCheck.check(File(dir(), "khong-co.so"))
        assertEquals("thieu-tep", problem?.code)
        assertEquals(KirikiriSoCheck.PLAYER_HINT, problem?.message)
    }

    @Test fun emptyFileIsRejected() {
        val empty = File(dir(), "rong.so").apply { writeBytes(ByteArray(0)) }
        assertEquals("tep-rong", KirikiriSoCheck.check(empty)?.code)
    }

    @Test fun textFileIsRejected() {
        assertEquals("khong-phai-elf", KirikiriSoCheck.check(file("gia.so", "day khong phai thu vien dong"))?.code)
    }

    @Test fun truncatedHeaderIsRejected() {
        val cut = File(dir(), "cut.so").apply { writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1)) }
        assertEquals("tep-cut", KirikiriSoCheck.check(cut)?.code)
    }

    @Test fun wrongArchitectureIsRejected() {
        assertEquals("sai-kien-truc", KirikiriSoCheck.check(elf(62))?.code) // x86_64
    }

    @Test fun classNotMatchingMachineIsRejected() {
        assertEquals("sai-kien-truc", KirikiriSoCheck.check(elf(183, elfClass = 1))?.code)
    }

    @Test fun expectedSha256IsEnforced() {
        val lib = elf(183)
        val real = java.security.MessageDigest.getInstance("SHA-256")
            .digest(lib.readBytes()).joinToString("") { "%02x".format(it) }
        assertNull(KirikiriSoCheck.check(lib, real.uppercase()))
        assertEquals("sai-sha256", KirikiriSoCheck.check(lib, "0".repeat(64))?.code)
    }

    @Test fun manifestSha256IsReadWhenDeclared() {
        val manifest = file("manifest.json", """{"files":{"libkrkr2yuri.so":{"size":4116,"sha256":"abc123"}}}""")
        assertEquals("abc123", KirikiriSoCheck.sha256InManifest(manifest, "libkrkr2yuri.so"))
        assertNull(KirikiriSoCheck.sha256InManifest(manifest, "khac.so"))
        assertNull(KirikiriSoCheck.sha256InManifest(File(dir(), "khong-co.json"), "libkrkr2yuri.so"))
        assertNull(KirikiriSoCheck.sha256InManifest(file("hong.json", "{khong-phai-json"), "libkrkr2yuri.so"))
    }

    @Test fun loaderDoesNotLoadBrokenLibrary() {
        var loaded = false
        val problem = KirikiriLibLoader.load(file("hong.so", "khong phai elf"), null) { loaded = true }
        assertNotNull(problem)
        assertFalse("kiểm hỏng thì không được gọi System.load", loaded)
    }

    @Test fun loaderLoadsValidLibraryOnce() {
        val lib = elf(183)
        val seen = mutableListOf<File>()
        val problem = KirikiriLibLoader.load(lib, null) { seen += it }
        assertNull(problem)
        assertEquals(listOf(lib), seen)
        assertTrue(seen.single().isFile)
    }
}
