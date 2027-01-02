package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.CoreOptionText
import java.io.File

/** Tùy chọn giả lập hiện tiếng Việt, còn giá trị gửi cho lõi giữ nguyên. */
class CoreOptionViTest {
    private val text = ConfigRepository.parse(File("../config/monika-config.json").readText()).coreOptionText

    private fun option(key: String, description: String, text: CoreOptionText = this.text) =
        CoreOptions.parse(key, description, null, text)!!

    @Test fun prioritySystemsShowVietnamese() {
        mapOf(
            option("ppsspp_language", "Game Language; Automatic|English|Korean") to
                ("Ngôn ngữ báo cho game" to listOf("Tự động", "Tiếng Anh", "Tiếng Hàn")),
            option("melonds_boot_mode", "Boot Mode; direct|native") to
                ("Cách khởi động" to listOf("Vào thẳng game", "Qua màn hình máy NDS")),
            option("mgba_interframe_blending", "Interframe Blending; OFF|mix|mix_smart") to
                ("Hòa các khung hình liền nhau" to listOf("Tắt", "Đơn giản", "Thông minh")),
            option("pcsx_rearmed_memcard2", "Memory Card 2 Type; serial|shared|none") to
                ("Thẻ nhớ 2" to listOf("Riêng từng mã game", "Chung mọi game", "Không gắn")),
        ).forEach { (option, expected) ->
            assertEquals(expected.first, option.label)
            assertEquals(option.key, expected.second, option.values.map { option.display(it) })
        }
    }

    @Test fun onlyTheShownTextChanges() {
        val o = option("ppsspp_button_preference", "Confirmation Button; Cross|Circle")
        assertEquals(listOf("Cross", "Circle"), o.values)
        assertEquals("Cross", o.value)
        assertEquals("Circle", o.next())
        assertEquals("Nút tròn", o.display("Circle"))
        assertEquals("Confirmation Button", o.original)
    }

    @Test fun numberInKeyGoesIntoTheLabel() {
        assertEquals("Địa chỉ MAC: ký tự thứ 7", CoreOptionVi.label("ppsspp_change_mac_address07"))
        assertEquals("Địa chỉ MAC: ký tự thứ 12", CoreOptionVi.label("ppsspp_change_mac_address12"))
        assertEquals("Âm lượng PSG, kênh 0", CoreOptionVi.label("genesis_plus_gx_psg_channel_0_volume"))
        assertEquals("Bố cục màn hình 3", CoreOptionVi.label("melonds_screen_layout3"))
    }

    @Test fun plainNumbersGetTheirUnit() {
        val clock = option("pcsx_rearmed_psxclock", "PSX CPU Clock Speed; auto|50|100")
        assertEquals(listOf("Tự động", "50%", "100%"), clock.values.map { clock.display(it) })
    }

    @Test fun unknownOptionAndValueKeepTheCoresWords() {
        assertNull(CoreOptionVi.label("ppsspp_something_new"))
        val o = option("ppsspp_something_new", "Something New; Alpha|Beta")
        assertEquals("Something New", o.label)
        assertEquals("Alpha", o.display())
        assertEquals("Brand New", option("ppsspp_language", "Game Language; Brand New|English").display())
    }

    @Test fun configWinsByKeyAndByKeyedValue() {
        val own = CoreOptionText(labels = mapOf("mgba_use_bios" to "Tên từ config"), values = mapOf("mgba_use_bios=ON" to "Có dùng"))
        val o = option("mgba_use_bios", "Use BIOS File if Found (Restart); ON|OFF", own)
        assertEquals("Tên từ config", o.label)
        assertEquals(listOf("Có dùng", "Tắt"), o.values.map { o.display(it) })
    }

    @Test fun sortsNumbersBySizeAndVietnameseLettersInOrder() {
        fun named(label: String) = CoreOption(label, label, listOf("a", "b"), "a")
        val sorted = CoreOptionVi.sorted(listOf("Vùng", "Ký tự thứ 10", "Đệm", "Ký tự thứ 2", "Dời", "Cách").map(::named))
        assertEquals(listOf("Cách", "Dời", "Đệm", "Ký tự thứ 2", "Ký tự thứ 10", "Vùng"), sorted.map { it.label })
    }

    /** Bảng viết tay dài: mọi dòng phải đọc được, không trùng khoá, không sót dấu ngăn cách. */
    @Test fun everyRowIsWellFormed() {
        val rows = CoreOptionVi.rows
        assertTrue("chỉ có ${rows.size} dòng", rows.size > 300)
        assertEquals(emptyList<String>(), rows.groupBy { it.substringBefore(" | ") }.filter { it.value.size > 1 }.keys.toList())
        rows.forEach { row ->
            val part = row.split(" | ")
            assertTrue(row, part.size in 2..3 && part[0].matches(Regex("[a-z0-9_#]+")) && part[1].isNotBlank())
            part.getOrNull(2)?.split("; ")?.forEach { assertTrue(row, it.contains('=') && it.substringAfter('=').isNotBlank()) }
        }
    }
}
