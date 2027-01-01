package vn.aow.monika.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Quét, gắn tên và xóa chạy cùng lúc: thứ vừa thêm không biến khỏi danh sách, thứ vừa xóa không hiện lại. */
class ShownListTest {
    private fun ShownList<String>.found(vararg names: String) = scan(work = { names.toList() }, items = { it })

    private fun CountDownLatch.waitABit() = await(10, TimeUnit.SECONDS)

    /** Gắn tên đang dở với danh sách cũ thì lượt quét có game mới ghi xong; bản cũ ghi đè làm mất game mới. */
    @Test fun ganTenDangDoKhongLamMatGameVuaThem() {
        val decorating = CountDownLatch(1)
        val scanned = CountDownLatch(1)
        var slow = false
        val list = ShownList<String>({ it }) { name ->
            if (slow && Thread.currentThread().name == "gan-ten") {
                decorating.countDown()
                scanned.await(300, TimeUnit.MILLISECONDS) // có khóa thì lượt quét phải chờ, nên chỉ đợi một chút
            }
            name
        }
        list.found("cu")
        slow = true
        val refresh = thread(name = "gan-ten") { list.redecorate() }
        decorating.waitABit()
        val scan = thread { list.found("cu", "moi"); scanned.countDown() }
        listOf(refresh, scan).forEach { it.join(10_000) }
        assertEquals(listOf("cu", "moi"), list.value)
    }

    @Test fun luotQuetBatDauTruocKhongGhiDeLuotSau() {
        val started = CountDownLatch(1)
        val newerDone = CountDownLatch(1)
        val list = ShownList<String>({ it }) { it }
        var old: List<String>? = null
        var published = 0
        val slow = thread {
            old = list.scan(work = { started.countDown(); newerDone.waitABit(); listOf("cu") }, items = { it }, published = { published++ })
        }
        started.waitABit()
        list.found("cu", "moi")
        newerDone.countDown()
        slow.join(10_000)
        assertEquals(listOf("cu", "moi"), list.value)
        assertEquals("nơi gọi lượt cũ cũng nhận danh sách mới", listOf("cu", "moi"), old)
        assertEquals("kết quả cũ không được công bố", 0, published)
    }

    @Test fun xoaTrongLucGanTenKhongHienLai() {
        val decorating = CountDownLatch(1)
        val removed = CountDownLatch(1)
        var slow = false
        val list = ShownList<String>({ it }) { name ->
            if (slow) { decorating.countDown(); removed.await(300, TimeUnit.MILLISECONDS) }
            name
        }
        list.found("giu", "xoa")
        slow = true
        val refresh = thread { list.redecorate() }
        decorating.waitABit()
        val remove = thread { list.remove("xoa"); removed.countDown() }
        listOf(refresh, remove).forEach { it.join(10_000) }
        assertEquals(listOf("giu"), list.value)
    }

    @Test fun xoaTrongLucQuetKhongHienLai_nhungThemLaiThiHien() {
        val started = CountDownLatch(1)
        val removed = CountDownLatch(1)
        val list = ShownList<String>({ it }) { it }
        list.found("giu", "xoa")
        val slow = thread { list.scan(work = { started.countDown(); removed.waitABit(); listOf("giu", "xoa") }, items = { it }) }
        started.waitABit()
        list.remove("xoa")
        removed.countDown()
        slow.join(10_000)
        assertEquals(listOf("giu"), list.value)
        assertEquals("người chơi thêm lại đúng thư mục đó", listOf("giu", "xoa"), list.found("giu", "xoa"))
    }

    @Test fun ganTenTuKetQuaQuetGoc() {
        var suffix = ""
        val list = ShownList<String>({ it.substringBefore('|') }) { it + suffix }
        assertNull("chưa quét lần nào", list.redecorate())
        list.found("a", "b")
        list.remove("a")
        suffix = "|ten"
        assertEquals(listOf("b|ten"), list.redecorate())
        assertEquals("không gắn chồng lên tên cũ", listOf("b|ten"), list.redecorate())
    }
}
