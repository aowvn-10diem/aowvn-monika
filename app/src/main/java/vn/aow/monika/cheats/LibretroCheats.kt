package vn.aow.monika.cheats

import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.Variable

/**
 * Áp mã cheat vào lõi libretro qua retro_cheat_set (lõi nào hỗ trợ thì có tác dụng, không thì bỏ qua êm).
 *
 * Cả danh sách đi trong **một** lệnh xếp hàng sang GLThread: gọi từng mã từ Main Thread thì mỗi mã chờ một lượt
 * GLThread (tối đa 2 giây), game có vài trăm mã là đủ để Android báo treo ngay khung hình đầu.
 * Vẫn gửi **cả danh sách theo thứ tự**, kể cả mã đang tắt: pcsx_rearmed (PS1) chỉ bật được mã khi index
 * liên tục từ 0.
 *
 * [post] xếp việc sang GLThread; [set] gọi lõi ngay trên luồng đang chạy.
 *
 * DeSmuME khác ([desmume]): `retro_cheat_set` chép mã vào bộ đệm 1024 byte bằng `strcpy` (dài hơn là lõi văng),
 * bỏ qua cả index lẫn cờ bật/tắt — mỗi lần gọi là thêm một mã **đang bật**. Vì vậy xóa hết ([reset]) rồi chỉ
 * gửi mã đang bật, đã bỏ ký tự thừa; mã vẫn quá dài thì không gửi và báo qua [onTooLong].
 *
 * PPSSPP ([ppsspp]) giữ mã trong một tệp: **mỗi** `retro_cheat_set` đọc, ghi rồi phân tích lại cả tệp (nghìn mã là
 * nghìn lượt đọc ghi trên GLThread → treo, #956). Bản đang dùng (`9366aa7`) còn chèn thêm một mục đầu tệp ở mỗi lần
 * ghi nên index bị lệch, mã sau đè mã trước. Vì vậy xóa hết rồi gửi mọi mã đang bật gộp thành **một** mã.
 * `retro_cheat_set` chỉ chạy mã đúng một lần; lõi chạy lại đều đặn khi tùy chọn `ppsspp_cheats` bật (mặc định tắt).
 * App bật tùy chọn đó qua [setOption] chỉ khi có mã đang bật: lõi giữ tệp mã giữa các lần chơi, bật sẵn từ config thì
 * mã cũ vẫn chạy ở chế độ thành tựu hardcore, lúc app cố ý không áp mã.
 */
class LibretroCheats(
    private val post: (Runnable) -> Unit,
    private val set: (index: Int, enabled: Boolean, code: String) -> Unit,
    private val desmume: Boolean = false,
    private val ppsspp: Boolean = false,
    private val reset: () -> Unit = {},
    private val onTooLong: (count: Int) -> Unit = {},
    private val setOption: (key: String, value: String) -> Unit = { _, _ -> },
) : CheatBackend {
    /** Đã bật `ppsspp_cheats` trong phiên này. Chỉ gửi khi đổi: mỗi lần đổi tùy chọn lõi phải đọc lại mọi tùy chọn. */
    private var ppssppOn = false

    constructor(coreId: String, view: () -> GLRetroView?, onTooLong: (Int) -> Unit) : this(
        post = { view()?.queueEvent(it) },
        set = { index, enabled, code -> view()?.setCheat(index, enabled, code, useEmulationThread = false) },
        desmume = coreId == "desmume",
        ppsspp = coreId == "ppsspp",
        reset = { if (view() != null) LibretroDroid.resetCheat() },
        onTooLong = onTooLong,
        setOption = { key, value -> view()?.updateVariables(Variable(key, value)) },
    )

    override fun apply(previous: List<CheatEntry>, list: List<CheatEntry>) {
        // Chụp lại trước khi xếp hàng: việc chạy sau, trên luồng khác.
        val off = previous.withIndex().filter { it.value.enabled }.toList()
        val all = list.toList()
        if (off.isEmpty() && all.isEmpty()) return
        if (desmume) {
            applyDesmume(all)
            return
        }
        if (ppsspp) {
            applyPpsspp(all)
            return
        }
        post(Runnable {
            off.forEach { (i, e) -> runCatching { set(i, false, e.code) } }
            all.forEachIndexed { i, e -> runCatching { set(i, e.enabled, e.code) } }
        })
    }

    private fun applyDesmume(all: List<CheatEntry>) {
        val codes = all.filter { it.enabled }.map { entry -> entry.code.filter { it in DESMUME_CHARS } }
        val (fit, tooLong) = codes.filter { it.isNotEmpty() }.partition { it.length <= DESMUME_MAX_CHARS }
        post(Runnable {
            runCatching { reset() }
            fit.forEachIndexed { i, code -> runCatching { set(i, true, code) } }
        })
        if (tooLong.isNotEmpty()) onTooLong(tooLong.size)
    }

    private fun applyPpsspp(all: List<CheatEntry>) {
        val code = all.filter { it.enabled }.flatMap { cwLines(it.code) }.joinToString("+")
        post(Runnable {
            // diag: bỏ qua — lõi không nhận mã thì game vẫn chạy như không bật mã.
            runCatching { reset() }
            // diag: bỏ qua — như trên.
            if (code.isNotEmpty()) runCatching { set(0, true, code) }
        })
        // Sau lệnh gửi mã: lõi bật lên là đọc ngay danh sách mới.
        val on = code.isNotEmpty()
        if (on != ppssppOn) {
            ppssppOn = on
            setOption(PPSSPP_OPTION, if (on) "enabled" else "disabled")
        }
    }

    /**
     * Các cặp "địa chỉ, giá trị" của một mã CwCheat. Lõi bỏ qua mảnh dài tối đa 2 ký tự (`_L`…) rồi ghép từng cặp;
     * mã thiếu nửa cặp cuối thì bỏ nửa đó, kẻo mọi mã đứng sau bị lệch.
     */
    private fun cwLines(code: String): List<String> =
        code.split('+', ' ', '\t', '\r', '\n').filter { it.length > 2 }.let { it.dropLast(it.size % 2) }

    private companion object {
        const val PPSSPP_OPTION = "ppsspp_cheats"
        /** Đúng tập ký tự DeSmuME giữ lại (`CHEATS::XXCodeFromString`), phần khác nó tự bỏ. */
        const val DESMUME_CHARS = "Oo0123456789ABCDEFabcdef"
        /** `char ds_code[1024]` trong `retro_cheat_set`, trừ byte kết thúc chuỗi. */
        const val DESMUME_MAX_CHARS = 1023
    }
}
