package vn.aow.monika.runner

import android.content.Context

/**
 * #760: trên một số máy (đã gặp: driver ANGLE của Samsung Xclipse) geometry shader của lõi citra không biên dịch được,
 * lõi báo "Shader not linked" rồi tự dừng cả tiến trình giữa lúc chơi. Tắt "hardware shaders" thì lõi không còn dùng
 * geometry shader nữa, đổi lại CPU phải làm nhiều hơn nên game chậm hơn.
 *
 * Vì vậy không tắt sẵn cho mọi máy, kể cả máy cùng loại GPU: chỉ máy **đã sập đúng lỗi này** mới đổi mặc định từ lần
 * mở game sau. Người chơi bật lại trong menu thì lựa chọn đó vẫn thắng.
 */
internal object CitraShaderGuard {
    const val OPTION = "citra_use_hw_shaders"
    private const val PREFS = "citra-shader-guard"
    private const val BROKEN = "broken"
    private val SIGNATURE = Regex("""Shader not linked|Geometry shader is not compiled""")

    /** Đọc log của lần chết vừa rồi; `true` = vừa ghi nhận máy này hỏng shader phần cứng. */
    fun learn(context: Context, coreId: String, log: List<String>): Boolean {
        if (coreId != CitraSaveDir.CORE || log.none { SIGNATURE.containsMatchIn(it) }) return false
        // Lựa chọn "bật" lưu từ trước chính là thứ vừa làm sập: bỏ đi để mặc định an toàn có tác dụng.
        CoreOptions.remove(context, coreId, listOf(OPTION))
        // `commit`: tiến trình game mở ngay sau đó phải đọc thấy.
        prefs(context).edit().putBoolean(BROKEN, true).commit()
        return true
    }

    /** Mặc định đè lên config cho máy đã ghi nhận hỏng; rỗng với máy khác và lõi khác. */
    fun defaults(context: Context, coreId: String): Map<String, String> =
        if (coreId == CitraSaveDir.CORE && prefs(context).getBoolean(BROKEN, false)) mapOf(OPTION to "disabled") else emptyMap()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
