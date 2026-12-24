package vn.aow.monika.skin

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/*
 * Giao diện tay cầm ảo do người chơi tự làm (docs/dac-ta/GIAO-DIEN-TAY-CAM.md). Phần này chỉ là dữ liệu và phép tính,
 * không phụ thuộc Android, để kiểm bằng JUnit.
 */

/**
 * Chỗ đặt một nút hoặc màn hình game. ([x], [y]) = tâm, theo tỉ lệ rộng/cao màn; ([w], [h]) = cỡ, theo cạnh NGẮN của màn,
 * nên nút giữ nguyên dáng và cỡ khi gói sang máy có tỉ lệ màn khác.
 */
@Serializable
data class Place(
    val x: Float, val y: Float, val w: Float, val h: Float,
    /** Độ đậm riêng; null = theo mức chung. */
    val alpha: Float? = null,
    val hidden: Boolean = false,
) {
    fun bounded() = copy(
        x = x.finite(.5f).coerceIn(0f, 1f), y = y.finite(.5f).coerceIn(0f, 1f),
        w = w.finite(.2f).coerceIn(MIN, MAX), h = h.finite(.2f).coerceIn(MIN, MAX),
        alpha = alpha?.finite(1f)?.coerceIn(.1f, 1f),
    )

    /** Đổi cỡ giữ tỉ lệ, cạnh ngắn của nút không nhỏ dưới [min] (theo cạnh ngắn của màn). */
    fun scaled(factor: Float, min: Float): Place {
        val f = factor.finite(1f).coerceIn(minOf(1f, min / minOf(w, h)), maxOf(1f, MAX / maxOf(w, h)))
        return copy(w = w * f, h = h * f)
    }

    companion object {
        const val MIN = .03f
        const val MAX = 3f
    }
}

private fun Float.finite(fallback: Float) = if (isFinite()) this else fallback

/** Khung chữ nhật (px). */
data class PxRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height
    fun contains(px: Float, py: Float) = px in left..right && py in top..bottom
}

fun Place.px(screenW: Int, screenH: Int): PxRect {
    val short = minOf(screenW, screenH)
    return PxRect(x * screenW - w * short / 2, y * screenH - h * short / 2, w * short, h * short)
}

fun PxRect.place(screenW: Int, screenH: Int): Place {
    val short = minOf(screenW, screenH).coerceAtLeast(1)
    return Place((left + width / 2) / screenW, (top + height / 2) / screenH, width / short, height / short).bounded()
}

/** Bố cục của một hệ máy ở một chiều màn. */
@Serializable
data class PadView(
    /** Mã nút ([PadIds]) → chỗ đặt. Trống = giữ bố cục có sẵn của app (chỉ đổi hình). */
    val places: Map<String, Place> = emptyMap(),
    /** Tên tệp ảnh nền; null = không có. */
    val background: String? = null,
    /** true = kéo giãn đúng khung màn; false = phủ kín, cắt phần thừa. */
    val stretch: Boolean = false,
    /** Màu nền "#RRGGBB" (có [backgroundColor2] thì chuyển màu từ trên xuống). */
    val backgroundColor: String? = null,
    val backgroundColor2: String? = null,
    /** Vẽ mặt máy kem mặc định sau nút (bố cục chụp từ bộ nút có sẵn, chưa đặt nền riêng). */
    val board: Boolean = false,
) {
    val hasBackdrop get() = background != null || backgroundColor != null
}

/** Một giao diện = một gói: tên, ảnh/màu nút dùng chung, và bố cục theo từng hệ máy. */
@Serializable
data class PadSkin(
    val format: Int = FORMAT,
    val name: String = DEFAULT_NAME,
    val author: String = "",
    /** Mã nút hoặc nhóm nút ([PadIds.slot]) → tên tệp ảnh. Thêm "$DOWN" vào mã = ảnh lúc đang nhấn. */
    val images: Map<String, String> = emptyMap(),
    /** Mã nút, nhóm nút hoặc "*" → màu "#RRGGBB". */
    val colors: Map<String, String> = emptyMap(),
    /** Nút không vẽ chữ của app (ảnh đã có chữ sẵn); "*" = tất cả. */
    val plain: Set<String> = emptySet(),
    /** "gba/doc", "nds/ngang"…; khóa bắt đầu bằng [ANY] = mọi hệ máy chưa có bố cục riêng. */
    val views: Map<String, PadView> = emptyMap(),
) {
    /** Bố cục cho [system]: bản riêng của hệ, thiếu nền thì lấy nền chung. null = gói không đụng tới hệ này. */
    fun view(system: String, landscape: Boolean): PadView? {
        val common = views[viewKey(ANY, landscape)]
        val own = views[viewKey(system, landscape)] ?: return common?.copy(places = emptyMap())
        if (own.hasBackdrop || common?.hasBackdrop != true) return own
        return own.copy(background = common.background, stretch = common.stretch,
            backgroundColor = common.backgroundColor, backgroundColor2 = common.backgroundColor2, board = false)
    }

    fun withView(system: String, landscape: Boolean, view: PadView?): PadSkin {
        val key = viewKey(system, landscape)
        return copy(views = if (view == null) views - key else views + (key to view))
    }

    /** Tệp ảnh gói đang dùng thật. */
    val files: Set<String> get() = (images.values + views.values.mapNotNull { it.background }).toSet()

    /** Bỏ dữ liệu lạ hoặc ngoài khoảng: gói có thể do người khác hoặc AI viết. */
    fun sanitized(): PadSkin = copy(
        format = FORMAT,
        name = name.clean(40).ifBlank { DEFAULT_NAME }, author = author.clean(40),
        images = images.filter { (k, v) -> validId(k.removeSuffix(DOWN)) && validFile(v) },
        colors = colors.filter { (k, v) -> validId(k) && validColor(v) },
        plain = plain.filter(::validId).toSet(),
        views = views.filterKeys { VIEW_KEY.matches(it) }.mapValues { (_, v) ->
            v.copy(
                places = v.places.filterKeys(::validId).mapValues { it.value.bounded() },
                background = v.background?.takeIf(::validFile),
                backgroundColor = v.backgroundColor?.takeIf(::validColor),
                backgroundColor2 = v.backgroundColor2?.takeIf(::validColor),
            )
        },
    )

    fun encode(): String = JSON.encodeToString(this)

    companion object {
        const val FORMAT = 1
        const val DOWN = ":down"
        const val ANY = "*"
        const val DEFAULT_NAME = "Giao diện của tôi"
        private val JSON = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = false }
        private val ID = Regex("\\*|[a-z0-9-]{1,24}")
        private val VIEW_KEY = Regex("(\\*|[a-z0-9]{1,12})/(doc|ngang)")
        private val FILE = Regex("[a-z0-9_-]{1,60}\\.(png|webp|jpg)")
        private val COLOR = Regex("#[0-9a-fA-F]{6}")

        fun viewKey(system: String, landscape: Boolean) = "$system/${if (landscape) "ngang" else "doc"}"
        fun validId(id: String) = ID.matches(id)
        fun validFile(name: String) = FILE.matches(name)
        fun validColor(value: String) = COLOR.matches(value)
        private fun String.clean(max: Int) = filterNot { it.isISOControl() }.trim().take(max)

        /** Đọc skin.json. Ném [SkinException] khi không đọc được hoặc gói của bản app mới hơn. */
        fun decode(text: String): PadSkin {
            val skin = try { JSON.decodeFromString<PadSkin>(text) }
                catch (e: IllegalArgumentException) { throw SkinException("Tệp skin.json trong gói bị hỏng.", e) }
            if (skin.format > FORMAT) throw SkinException("Gói này cần bản Aow Monika mới hơn. Bạn cập nhật app rồi nhập lại nhé.")
            return skin.sanitized()
        }
    }
}

/** Lỗi gói giao diện, câu chữ đã sẵn để hiện cho người chơi. */
class SkinException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)

/** Mã của từng nút, dùng làm khóa trong gói. Suy ra từ nhãn nút nên mọi hệ máy dùng chung một bảng. */
object PadIds {
    const val SCREEN = "screen"
    const val DPAD = "dpad"
    const val STICK = "stick"
    const val STICK_BASE = "stick-base"
    const val STICK_KNOB = "stick-knob"
    const val SWAP = "swap"
    const val FAST = "fast"

    // Nhóm nút: một ảnh dùng cho mọi nút cùng chỗ trên mọi hệ máy.
    const val FACE_BOTTOM = "face-bottom"
    const val FACE_RIGHT = "face-right"
    const val FACE_LEFT = "face-left"
    const val FACE_TOP = "face-top"
    const val PILL = "pill"
    const val SHOULDER = "shoulder"

    private val SPECIAL = mapOf(
        "△" to "triangle", "○" to "circle", "×" to "cross", "□" to "square", "Tua nhanh" to FAST,
        "C ▲" to "c-up", "C ▼" to "c-down", "C ◀" to "c-left", "C ▶" to "c-right",
    )

    fun of(label: String): String = SPECIAL[label] ?: label.lowercase()

    /** Tên cho người chơi đọc. */
    fun title(id: String): String = when (id) {
        SCREEN -> "Màn hình game"
        DPAD -> "Phím mũi tên"
        STICK -> "Cần xoay"
        SWAP -> "Nút đổi cần / mũi tên"
        FAST -> "Nút tua nhanh"
        else -> "Nút " + (SPECIAL.entries.firstOrNull { it.value == id }?.key ?: id.uppercase())
    }

    /** Nhóm của nút; [position] = nhóm theo vị trí của bốn nút mặt trên hệ máy đang chơi. */
    fun slot(id: String, position: String?): String? = when {
        position != null -> position
        id in setOf("select", "start", FAST) -> PILL
        id in setOf("l", "r", "l2", "r2", "zl", "zr", "lt", "rt", "x", "y", "z") -> SHOULDER
        id == "c-up" -> FACE_TOP
        id == "c-down" -> FACE_BOTTOM
        id == "c-left" -> FACE_LEFT
        id == "c-right" -> FACE_RIGHT
        else -> null
    }
}
