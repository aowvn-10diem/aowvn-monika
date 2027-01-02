package vn.aow.monika.runner

import android.content.Context

/** 1 tùy chọn của lõi libretro, vd. "Độ phân giải trong: 1x|2x|3x". */
data class CoreOption(
    val key: String,
    val label: String,
    val values: List<String>,
    val value: String,
    /** Bản dịch giá trị để HIỂN THỊ (giá trị gửi cho lõi vẫn là bản gốc). */
    val valueText: Map<String, String> = emptyMap(),
    /** Tên gốc lõi đưa ra (trước khi dịch) — dùng để xếp nhóm, không hiển thị. */
    val original: String = "",
) {
    fun display(v: String = value): String = valueText[v] ?: valueText[v.lowercase()] ?: v

    /** Giá trị kế tiếp (bấm để xoay vòng). */
    fun next(): String = values.getOrNull((values.indexOf(value) + 1) % values.size.coerceAtLeast(1)) ?: value
}

/**
 * Tùy chọn lõi giả lập.
 * - Mặc định lấy từ config `cores.<id>.options` (sửa config là đổi cho mọi user, không cần APK mới).
 * - User chỉnh trong game (menu … → Tùy chọn giả lập) → lưu riêng từng lõi, đè lên mặc định.
 */
object CoreOptions {

    /**
     * Lõi libretro mô tả tùy chọn dạng "Tên; giá trị1|giá trị2|…" (giá trị đầu là mặc định).
     * Mô tả không đúng dạng → bỏ qua (không có danh sách để chọn).
     */
    fun parse(key: String, description: String?, current: String?, text: vn.aow.monika.config.CoreOptionText = vn.aow.monika.config.CoreOptionText()): CoreOption? {
        val d = description ?: return null
        val sep = d.indexOf(';')
        if (sep < 0) return null
        val values = d.substring(sep + 1).trim().split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (values.size < 2) return null
        val value = current?.takeIf { it in values } ?: values.first()
        val original = d.substring(0, sep).trim()
        // Config thắng (theo tên gốc, rồi theo khoá), rồi tới bảng dịch theo khoá; chưa có thì giữ nguyên chữ của lõi.
        val nds = key.startsWith("melonds_")
        val label = text.labels[original] ?: text.labels[key] ?: if (nds) NdsSettings.label(key, original, text) else CoreOptionVi.label(key) ?: original
        val valueText = CoreOptionVi.values(key, values, text, if (nds) NdsSettings.valueText(text) else text.values)
        return CoreOption(key, label, values, value, valueText, original)
    }

    /** Tùy chọn app phải giữ cố định: đè cả config lẫn lựa chọn của người chơi, và không hiện trong menu. */
    fun locked(coreId: String): Map<String, String> =
        if (coreId == CitraSaveDir.CORE) CitraSaveDir.lockedOptions else emptyMap()

    /** Giá trị áp khi mở game = mặc định trong config, đè bằng giá trị user đã chọn, rồi tới [locked]. */
    fun initial(context: Context, coreId: String, configDefaults: Map<String, String>): Map<String, String> =
        configDefaults + saved(context, coreId) + locked(coreId)

    fun saved(context: Context, coreId: String): Map<String, String> =
        prefs(context, coreId).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun save(context: Context, coreId: String, key: String, value: String) {
        prefs(context, coreId).edit().putString(key, value).apply()
    }

    /** Bỏ lựa chọn tay của vài khóa → quay về mặc định trong config. */
    fun remove(context: Context, coreId: String, keys: Collection<String>) {
        prefs(context, coreId).edit().apply { keys.forEach { remove(it) } }.apply()
    }

    fun reset(context: Context, coreId: String) {
        prefs(context, coreId).edit().clear().apply()
    }

    private fun prefs(context: Context, coreId: String) =
        context.getSharedPreferences("core_options_$coreId", Context.MODE_PRIVATE)
}
