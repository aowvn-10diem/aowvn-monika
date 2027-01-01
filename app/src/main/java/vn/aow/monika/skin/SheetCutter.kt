package vn.aow.monika.skin

import kotlin.math.abs

/**
 * Cắt bộ nút từ MỘT ảnh AI vẽ: lưới 3×3 trên nền một màu (mẫu dùng hồng #FF00FF). AI hay vẽ lệch ô và lệch màu nền, nên:
 * lấy màu nền từ viền ảnh, tô loang từ viền vào để tách nền (màu giống nền nằm bên trong nút vẫn giữ), rồi gom từng mảng còn lại
 * vào ô chứa tâm của nó thay vì cắt thẳng theo lưới. Chỉ dùng số, kiểm bằng JUnit.
 */
object SheetCutter {
    const val GRID = 3

    /** Thứ tự ô trên ảnh mẫu, trái sang phải, trên xuống dưới. */
    val CELLS = listOf(
        PadIds.DPAD, PadIds.STICK_BASE, PadIds.STICK_KNOB,
        PadIds.FACE_TOP, PadIds.FACE_LEFT, PadIds.FACE_RIGHT,
        PadIds.FACE_BOTTOM, PadIds.PILL, PadIds.SHOULDER,
    )

    class Piece(val width: Int, val height: Int, val pixels: IntArray)

    /** Khác màu nền dưới mức này = nền; tới [SOFT] = viền mờ (răng cưa), giảm dần độ đục. */
    private const val HARD = 90
    private const val SOFT = 200

    /** [pixels] ARGB. Trả về các ô tìm thấy nút; ô AI bỏ trống thì không có trong bảng. */
    fun cut(width: Int, height: Int, pixels: IntArray): Map<String, Piece> {
        require(pixels.size == width * height)
        val out = pixels.copyOf()
        val key = clearBackdrop(width, height, out)
        val label = IntArray(out.size)
        val boxes = Array<IntArray?>(GRID * GRID) { null }
        val cellOf = ArrayList<Int>().apply { add(-1) }
        val queue = IntArray(out.size)
        val minArea = out.size / 1500 // bụi và nét vụn
        for (seed in out.indices) {
            if (label[seed] != 0 || alpha(out[seed]) < 40) continue
            val id = cellOf.size
            var head = 0
            var tail = 0
            queue[tail++] = seed; label[seed] = id
            var sx = 0L
            var sy = 0L
            val box = intArrayOf(width, height, -1, -1)
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                sx += x; sy += y
                if (x < box[0]) box[0] = x
                if (y < box[1]) box[1] = y
                if (x > box[2]) box[2] = x
                if (y > box[3]) box[3] = y
                fun push(q: Int) { if (label[q] == 0 && alpha(out[q]) >= 40) { label[q] = id; queue[tail++] = q } }
                if (x > 0) push(p - 1)
                if (x < width - 1) push(p + 1)
                if (y > 0) push(p - width)
                if (y < height - 1) push(p + width)
            }
            if (tail < minArea) { cellOf += -1; continue }
            val cx = ((sx / tail) * GRID / width).toInt().coerceIn(0, GRID - 1)
            val cy = ((sy / tail) * GRID / height).toInt().coerceIn(0, GRID - 1)
            val cell = cy * GRID + cx
            cellOf += cell
            val old = boxes[cell]
            boxes[cell] = if (old == null) box else intArrayOf(minOf(old[0], box[0]), minOf(old[1], box[1]), maxOf(old[2], box[2]), maxOf(old[3], box[3]))
        }
        val result = LinkedHashMap<String, Piece>()
        boxes.forEachIndexed { cell, box ->
            if (box == null) return@forEachIndexed
            val w = box[2] - box[0] + 1
            val h = box[3] - box[1] + 1
            // Mảng choán gần hết ảnh = không tách được nền, không phải bộ nút.
            if (w > width * 2 / 3 || h > height * 2 / 3) return@forEachIndexed
            val piece = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val p = (box[1] + y) * width + box[0] + x
                if (cellOf[label[p]] == cell) piece[y * w + x] = if (key == null) out[p] else despill(out[p], key)
            }
            result[CELLS[cell]] = Piece(w, h, piece)
        }
        return result
    }

    /** Tách nền cho một nút lẻ rồi cắt sát mép. Ảnh không có nền trơn thì giữ nguyên. */
    fun trim(width: Int, height: Int, pixels: IntArray): Piece {
        val out = pixels.copyOf()
        val key = clearBackdrop(width, height, out)
        var l = width; var t = height; var r = -1; var b = -1
        for (i in out.indices) if (alpha(out[i]) >= 40) {
            val x = i % width; val y = i / width
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            if (y > b) b = y
        }
        if (r < l || (r - l + 1L) * (b - t + 1L) < out.size / 100) return Piece(width, height, pixels.copyOf())
        val w = r - l + 1
        return Piece(w, b - t + 1, IntArray(w * (b - t + 1)) { i ->
            val c = out[(t + i / w) * width + l + i % w]
            if (key == null) c else despill(c, key)
        })
    }

    /** Làm trong suốt phần nền nối với viền ảnh. Trả về màu nền; null = ảnh có sẵn nền trong hoặc viền không phải một màu. */
    private fun clearBackdrop(width: Int, height: Int, px: IntArray): Int? {
        val border = ArrayList<Int>()
        for (x in 0 until width) { border += x; border += (height - 1) * width + x }
        for (y in 0 until height) { border += y * width; border += y * width + width - 1 }
        if (border.count { alpha(px[it]) < 40 } > border.size / 2) return null
        fun median(shift: Int) = border.map { px[it] ushr shift and 255 }.sorted()[border.size / 2]
        val key = (median(16) shl 16) or (median(8) shl 8) or median(0)
        if (border.count { distance(px[it], key) < HARD } < border.size * 7 / 10) return null
        val seen = BooleanArray(px.size)
        val queue = IntArray(px.size)
        var head = 0
        var tail = 0
        fun visit(p: Int) {
            if (seen[p]) return
            seen[p] = true
            val d = distance(px[p], key)
            if (d >= SOFT) return
            if (d < HARD) { px[p] = 0; queue[tail++] = p }
            else px[p] = (px[p] and 0xFFFFFF) or ((255 * (d - HARD) / (SOFT - HARD)) shl 24)
        }
        border.forEach(::visit)
        while (head < tail) {
            val p = queue[head++]
            val x = p % width
            if (x > 0) visit(p - 1)
            if (x < width - 1) visit(p + 1)
            if (p >= width) visit(p - width)
            if (p < px.size - width) visit(p + width)
        }
        return key
    }

    /** Bớt màu nền ám ở viền mờ, để nút không có quầng hồng. */
    private fun despill(color: Int, key: Int): Int {
        val a = alpha(color)
        if (a == 0 || a == 255) return color
        fun fix(shift: Int): Int {
            val c = color ushr shift and 255
            val k = key ushr shift and 255
            return ((c * 255 - k * (255 - a)) / a).coerceIn(0, 255)
        }
        return (a shl 24) or (fix(16) shl 16) or (fix(8) shl 8) or fix(0)
    }

    private fun alpha(c: Int) = c ushr 24

    private fun distance(a: Int, b: Int) =
        abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))
}
