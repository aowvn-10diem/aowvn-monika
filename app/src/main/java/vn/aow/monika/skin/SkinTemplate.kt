package vn.aow.monika.skin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.FileProvider
import java.io.File

/** Ảnh mẫu và câu lệnh để nhờ AI (Gemini, ChatGPT…) vẽ bộ nút hoặc ảnh nền. App không tự gọi AI: người chơi dùng tài khoản của mình. */
object SkinTemplate {
    const val DEFAULT_STYLE = "nhựa bóng hiện đại, tông tím và cam, viền sáng nhẹ"
    private const val SHEET = 1024
    private const val KEY = 0xFFFF00FF.toInt()

    fun buttonPrompt(context: Context, style: String) = asset(context, "prompt-nut.txt").replace("{PHONG_CACH}", style.ifBlank { DEFAULT_STYLE })

    fun backgroundPrompt(context: Context, style: String, system: String, landscape: Boolean) = asset(context, "prompt-nen.txt")
        .replace("{PHONG_CACH}", style.ifBlank { DEFAULT_STYLE }).replace("{HE_MAY}", system)
        .replace("{KHO_ANH}", if (landscape) "ngang 16:9" else "dọc 9:16")

    private fun asset(context: Context, name: String) = context.assets.open("pad-skins/$name").bufferedReader().use { it.readText() }

    /** Lưới 3×3 các hình trơn trên nền hồng, đúng thứ tự [SheetCutter.CELLS]. */
    fun buttonSheet(): Bitmap {
        val bmp = Bitmap.createBitmap(SHEET, SHEET, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { drawColor(KEY) }
        val cell = SHEET / 3f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF55555C.toInt() }
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF85858E.toInt() }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2C2C31.toInt() }
        SheetCutter.CELLS.forEachIndexed { i, id ->
            val cx = cell * (i % 3 + .5f)
            val cy = cell * (i / 3 + .5f)
            fun circle(r: Float, paint: Paint) = canvas.drawCircle(cx, cy, r, paint)
            fun bar(w: Float, h: Float, corner: Float) {
                canvas.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), corner, corner, dark)
                canvas.drawRoundRect(RectF(cx - w + 6, cy - h + 4, cx + w - 6, cy + h - 12), corner - 6, corner - 6, fill)
            }
            when (id) {
                PadIds.DPAD -> {
                    val arm = cell * .13f; val long = cell * .39f
                    listOf(dark to 0f, fill to 7f).forEach { (paint, inset) ->
                        canvas.drawRoundRect(RectF(cx - arm + inset, cy - long + inset, cx + arm - inset, cy + long - inset), 16f, 16f, paint)
                        canvas.drawRoundRect(RectF(cx - long + inset, cy - arm + inset, cx + long - inset, cy + arm - inset), 16f, 16f, paint)
                    }
                }
                PadIds.STICK_BASE -> { circle(cell * .39f, light); circle(cell * .35f, dark) }
                PadIds.STICK_KNOB -> { circle(cell * .26f, dark); circle(cell * .24f, light); circle(cell * .17f, fill) }
                PadIds.PILL -> bar(cell * .37f, cell * .16f, cell * .16f)
                PadIds.SHOULDER -> bar(cell * .37f, cell * .2f, cell * .08f)
                else -> { circle(cell * .32f, dark); circle(cell * .3f, fill); circle(cell * .22f, light) }
            }
        }
        return bmp
    }

    /** Mẫu nền: ô đen = màn hình game, hình mờ = chỗ nút. [view] đã có đủ vị trí nút; [screen] = khung game theo tỉ lệ màn. */
    fun background(view: PadView, screen: Place, landscape: Boolean): Bitmap {
        val w = if (landscape) 1600 else 900
        val h = if (landscape) 900 else 1600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { drawColor(0xFFB9B6C4.toInt()) }
        val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DFFFFFF }
        view.places.forEach { (id, place) ->
            if (place.hidden || id == PadIds.SCREEN || id == PadIds.SWAP) return@forEach
            val r = place.px(w, h)
            canvas.drawRoundRect(RectF(r.left, r.top, r.right, r.bottom), minOf(r.width, r.height) / 2, minOf(r.width, r.height) / 2, ghost)
        }
        val s = screen.px(w, h)
        canvas.drawRect(RectF(s.left, s.top, s.right, s.bottom), Paint().apply { color = Color.BLACK })
        return bmp
    }

    /** Cắt ảnh AI vẽ thành từng nút rồi ghi vào phiên chỉnh; trả về bảng nhóm nút → tên tệp. */
    fun importSheet(edit: SkinEdit, bitmap: Bitmap): Map<String, String> {
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val pieces = SheetCutter.cut(bitmap.width, bitmap.height, px)
        if (pieces.size < 5) throw SkinException("Không tách được nút từ ảnh này. Ảnh cần nền một màu hồng và đủ 9 hình như ảnh mẫu, bạn nhờ AI vẽ lại nhé.")
        return pieces.mapValues { (id, p) -> edit.addImage(id, p.bitmap()) }
    }

    /** Ảnh cho một nút lẻ: tách nền trơn nếu có rồi cắt sát mép. */
    fun importButton(edit: SkinEdit, id: String, bitmap: Bitmap): String {
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return edit.addImage(id, SheetCutter.trim(bitmap.width, bitmap.height, px).bitmap())
    }

    private fun SheetCutter.Piece.bitmap() = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

    fun copy(context: Context, text: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Câu lệnh vẽ tay cầm", text))
    }

    /** Ghi ảnh mẫu ra tệp để chia sẻ. Gọi trên luồng IO. */
    fun writeShared(context: Context, name: String, write: (java.io.OutputStream) -> Unit): File {
        val dir = File(context.filesDir, "pad-share").apply { deleteRecursively(); mkdirs() }
        return File(dir, name).also { f -> f.outputStream().use(write) }
    }

    /** Mở bảng chia sẻ của Android: người chơi chọn Gemini, ChatGPT, Zalo… */
    fun share(context: Context, file: File, mime: String, text: String?, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, uri)
        if (text != null) send.putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
