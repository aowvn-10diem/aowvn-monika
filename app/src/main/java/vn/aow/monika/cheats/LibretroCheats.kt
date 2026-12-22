package vn.aow.monika.cheats

import com.swordfish.libretrodroid.GLRetroView

/**
 * Áp mã cheat vào lõi libretro qua retro_cheat_set (lõi nào hỗ trợ thì có tác dụng, không thì bỏ qua êm).
 *
 * Cả danh sách đi trong **một** lệnh xếp hàng sang GLThread: gọi từng mã từ Main Thread thì mỗi mã chờ một lượt
 * GLThread (tối đa 2 giây), game có vài trăm mã là đủ để Android báo treo ngay khung hình đầu.
 * Vẫn gửi **cả danh sách theo thứ tự**, kể cả mã đang tắt: pcsx_rearmed (PS1) chỉ bật được mã khi index
 * liên tục từ 0.
 *
 * [post] xếp việc sang GLThread; [set] gọi lõi ngay trên luồng đang chạy.
 */
class LibretroCheats(
    private val post: (Runnable) -> Unit,
    private val set: (index: Int, enabled: Boolean, code: String) -> Unit,
) : CheatBackend {
    constructor(view: () -> GLRetroView?) : this(
        post = { view()?.queueEvent(it) },
        set = { index, enabled, code -> view()?.setCheat(index, enabled, code, useEmulationThread = false) },
    )

    override fun apply(previous: List<CheatEntry>, list: List<CheatEntry>) {
        // Chụp lại trước khi xếp hàng: việc chạy sau, trên luồng khác.
        val off = previous.withIndex().filter { it.value.enabled }.toList()
        val all = list.toList()
        if (off.isEmpty() && all.isEmpty()) return
        post(Runnable {
            off.forEach { (i, e) -> runCatching { set(i, false, e.code) } }
            all.forEachIndexed { i, e -> runCatching { set(i, e.enabled, e.code) } }
        })
    }
}
