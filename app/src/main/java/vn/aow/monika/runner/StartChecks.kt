package vn.aow.monika.runner

import vn.aow.monika.library.DiscSet
import vn.aow.monika.library.NdsContent
import java.io.File

/** Lý do chắc chắn không mở được game, tìm ra trước khi nạp lõi. [save] có giá trị khi lỗi nằm ở thư mục save (cần gửi báo cáo). */
internal class StartBlock(val message: String, val stage: String, val save: CitraSaveDir.Problem? = null)

/** Các bước kiểm trước khi nạp lõi. Đọc đĩa nên gọi ở luồng IO. */
internal object StartChecks {
    fun first(coreId: String, game: File, saveDir: File, folderLabel: () -> String, crumb: (String, String) -> Unit): StartBlock? =
        disc(game, folderLabel, crumb) ?: nds(coreId, game, crumb) ?: citra(coreId, saveDir)

    /**
     * Bộ đĩa thiếu tệp (.cue/.m3u trỏ tới tệp không có) thì lõi chắc chắn không nạp được game → báo rõ
     * tên tệp còn thiếu rồi dừng, không nạp lõi. Không kiểm BIOS: các lõi đang dùng tự lo BIOS/firmware.
     */
    private fun disc(game: File, folderLabel: () -> String, crumb: (String, String) -> Unit): StartBlock? {
        val found = DiscSet.inspect(game, folderLabel) ?: return null
        crumb("disc-set", "certain=${found.certain}\n" + found.message)
        return if (found.certain) StartBlock(found.message, "disc-set-incomplete") else null
    }

    /**
     * ROM Nintendo DS: lõi `melondsds` trả `retro_load_game() == false` khi tệp là save, rỗng, quá nhỏ,
     * sai logo/địa chỉ ARM9 hoặc bị cắt cụt (mã nguồn v1.4.0: core.cpp:926-936, console.cpp:676-708).
     * Chặn ở đây để người chơi thấy đúng tệp sai ở đâu thay vì "mã lỗi 1" (#567).
     */
    private fun nds(coreId: String, game: File, crumb: (String, String) -> Unit): StartBlock? {
        if (!NdsContent.appliesTo(coreId)) return null
        val found = NdsContent.inspect(game) ?: return null
        crumb("nds-rom", "certain=${found.certain} · ${found.cause}")
        return if (found.certain) StartBlock(found.message, "nds-rom-invalid") else null
    }

    /** #783: lõi citra tự sập nếu không tạo được thư mục dữ liệu trong thư mục save → kiểm trước, không nạp lõi. */
    private fun citra(coreId: String, saveDir: File): StartBlock? {
        if (coreId != CitraSaveDir.CORE) return null
        val found = CitraSaveDir.check(saveDir) ?: return null
        return StartBlock(found.message, "citra-save-blocked", found)
    }
}
