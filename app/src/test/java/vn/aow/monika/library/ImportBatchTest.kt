package vn.aow.monika.library

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** #731 #740 #742: thêm cả trăm tệp lúc máy đầy thì dừng ở tệp hỏng đầu tiên, không chép tiếp từng tệp. */
class ImportBatchTest {
    private fun run(items: List<String>, one: suspend (String) -> ImportResult) = runBlocking { ImportBatch.run(items, one) }

    @Test fun stopsAtTheFirstOutOfSpaceErrorAndSaysHowManyAreLeft() {
        val tried = mutableListOf<String>()
        val out = run(listOf("a", "b", "c", "d")) {
            tried += it
            if (it == "b") throw IOException("write failed: ENOSPC (No space left on device)")
            ImportResult(File(it))
        }
        assertEquals(listOf("a", "b"), tried)
        assertEquals(File("a"), out.added)
        assertEquals("Đã thêm: a", out.messages.first())
        assertTrue(out.messages[1], out.messages[1].startsWith("Máy hết chỗ trống"))
        assertTrue(out.messages.last(), out.messages.last().contains("còn 2 tệp chưa thêm"))
    }

    @Test fun stopsWhenExtractionRanOutOfSpace() {
        val tried = mutableListOf<String>()
        run(listOf("a", "b")) { tried += it; ImportResult(File(it), "Máy hết chỗ.", noSpace = true) }
        assertEquals(listOf("a"), tried)
    }

    @Test fun otherErrorsDoNotStopTheRest() {
        val out = run(listOf("a", "b")) { if (it == "a") throw IOException("EIO") else ImportResult(File(it)) }
        assertEquals(File("b"), out.added)
        assertEquals(2, out.messages.size)
    }

    @Test fun lastFileOutOfSpaceHasNothingLeftToMention() {
        val out = run(listOf("a")) { throw IOException("ENOSPC") }
        assertEquals(1, out.messages.size)
        assertNull(out.added)
    }

    @Test(expected = CancellationException::class) fun cancellationIsNotAnImportError() {
        run(listOf("a")) { throw CancellationException("rời màn") }
    }
}
