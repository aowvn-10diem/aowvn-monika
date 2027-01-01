package vn.aow.monika.patch

import vn.aow.monika.config.safePatchUrl
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.config.MonikaConfig
import vn.aow.monika.config.PatchEntry

/** G3: config `patches` có giá trị mặc định và so khớp ROM theo hash (không dùng tên tệp). */
class PatchEntryConfigTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `config cu khong co patches van doc duoc`() {
        val cfg = json.decodeFromString(MonikaConfig.serializer(), """{"configVersion":1}""")
        assertTrue(cfg.patches.isEmpty())
        assertTrue(cfg.patchesForRom("deadbeef", 100).isEmpty())
    }

    @Test fun `entry chi bat buoc id title va crc32`() {
        val cfg = json.decodeFromString(
            MonikaConfig.serializer(),
            """{"patches":[{"id":"a","title":"Game A","romCrc32":"0001ABCD"}]}""",
        )
        val e = cfg.patches.single()
        assertEquals("", e.patchUrl)
        assertEquals(0L, e.romSize)
    }

    @Test fun `khop crc32 khong phan biet hoa thuong va so 0 dau`() {
        val cfg = MonikaConfig(patches = listOf(PatchEntry(id = "a", title = "A", romCrc32 = "0001ABCD", romSize = 1024)))
        assertEquals(1, cfg.patchesForRom("1abcd", 1024).size)
        assertEquals(1, cfg.patchesForRom("0001abcd", 1024).size)
    }

    @Test fun `sai kich thuoc thi khong khop, size 0 trong config thi bo qua kiem`() {
        val strict = MonikaConfig(patches = listOf(PatchEntry(id = "a", title = "A", romCrc32 = "11223344", romSize = 1024)))
        assertTrue(strict.patchesForRom("11223344", 2048).isEmpty())
        val loose = MonikaConfig(patches = listOf(PatchEntry(id = "a", title = "A", romCrc32 = "11223344")))
        assertEquals(1, loose.patchesForRom("11223344", 2048).size)
    }

    @Test fun `crc32 rong hoac toan so 0 khong khop gi`() {
        val cfg = MonikaConfig(patches = listOf(PatchEntry(id = "a", title = "A", romCrc32 = "")))
        assertTrue(cfg.patchesForRom("", 0).isEmpty())
        assertTrue(cfg.patchesForRom("00000000", 0).isEmpty())
    }
}

/** G3: URL tải patch chỉ qua danh sách host cứng trong APK; bản Play không tải. */
class PatchEntryUrlTest {
    private fun e(url: String) = PatchEntry(id = "a", title = "A", romCrc32 = "11223344", patchUrl = url)

    @Test fun `url github dung chu so huu duoc nhan`() {
        val u = "https://github.com/aowvn-10diem/aowvn-monika-packs/releases/download/p1/a.bps"
        assertEquals(u, e(u).safePatchUrl(true))
    }

    @Test fun `ban Play khong bao gio co url tai`() {
        assertEquals(null, e("https://github.com/aowvn-10diem/x/a.bps").safePatchUrl(false))
    }

    @Test fun `host la, http, chu so huu la, userinfo, port deu bi tu choi`() {
        listOf(
            "http://github.com/aowvn-10diem/x/a.bps",
            "https://evil.example/a.bps",
            "https://github.com/ke-khac/x/a.bps",
            "https://github.com/aowvn-10diem/../ke-khac/a.bps",
            "https://aowvn-10diem@github.com/aowvn-10diem/a.bps",
            "https://github.com:8443/aowvn-10diem/a.bps",
            "https://objects.githubusercontent.com/a.bps",
            "",
            "khong phai url",
        ).forEach { assertEquals(it, null, e(it).safePatchUrl(true)) }
    }
}
