package vn.aow.monika.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.MessageDigest
import java.security.Security
import kotlin.random.Random

class WindowsSha1Test {
    private val onWindows = System.getProperty("os.name").startsWith("Windows")

    @Test fun otherSystemsKeepTheirOwn() {
        assumeTrue(!onWindows)
        assertFalse(WindowsSha1.install())
        assertFalse(MessageDigest.getInstance("SHA-1").provider.name == "MonikaCng")
    }

    @Test fun givesTheSameAnswerAsJava() {
        assumeTrue(onWindows)
        val java = Security.getProvider("SUN")
        assertTrue(WindowsSha1.install())
        try {
            val mine = MessageDigest.getInstance("SHA-1")
            assertTrue(mine.provider.name == "MonikaCng")
            val its = MessageDigest.getInstance("SHA-1", java)
            for (size in listOf(0, 1, 63, 64, 65, 65_535, 65_536, 65_537, 1_000_003)) {
                val data = Random(size).nextBytes(size)
                assertArrayEquals("$size byte", its.digest(data), mine.digest(data))
                // Đưa từng mẩu, như lúc đọc tệp game.
                var at = 0
                while (at < size) { val n = minOf(70_001, size - at); mine.update(data, at, n); at += n }
                assertArrayEquals("$size byte, từng mẩu", its.digest(data), mine.digest())
            }
            mine.update(5); mine.reset()
            assertArrayEquals("bỏ dở rồi làm lại", its.digest(), mine.digest())
        } finally { Security.removeProvider("MonikaCng") }
    }
}
