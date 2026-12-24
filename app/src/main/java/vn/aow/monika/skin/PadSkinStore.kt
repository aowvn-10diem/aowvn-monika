package vn.aow.monika.skin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Giao diện đã nạp sẵn ảnh, chỉ việc vẽ. */
data class LoadedSkin(val skin: PadSkin, val bitmaps: Map<String, ImageBitmap> = emptyMap()) {
    /** Chỉ giữ nút, bỏ nền và khung màn: cho engine tự vẽ kín màn (RPG Maker XP/VX/Ace). */
    fun padOnly() = copy(skin = skin.copy(views = skin.views.mapValues { (_, v) ->
        v.copy(places = v.places - PadIds.SCREEN, background = null, backgroundColor = null, backgroundColor2 = null, board = false)
    }))

    fun bitmap(file: String?): ImageBitmap? = file?.let { bitmaps[it] }
}

/** Một dòng trong danh sách gói. [builtin] = gói có sẵn trong app: dùng được, muốn sửa thì app tạo bản sao. */
data class SkinEntry(val id: String, val skin: PadSkin, val builtin: Boolean)

/**
 * Kho giao diện tay cầm: `filesDir/pad-skins/<mã>/skin.json` + ảnh. Chỉ dùng tệp (không SharedPreferences) vì cả tiến trình chính
 * lẫn tiến trình game đều ghi. Mọi lần ghi làm ở thư mục nháp rồi đổi tên. Gọi trên luồng IO.
 */
class PadSkinStore(private val root: File, private val builtins: () -> Map<String, String> = { emptyMap() }) {

    private val activeFile get() = File(root, "dang-dung.txt")

    /** Mã gói đang dùng; null = bộ nút mặc định của app. */
    fun activeId(): String? = runCatching { activeFile.readText().trim() }.getOrNull()?.takeIf { read(it) != null }

    fun setActive(id: String?) {
        root.mkdirs()
        if (id == null) { activeFile.delete(); return }
        val tmp = File(root, "dang-dung.tmp")
        tmp.writeText(id)
        if (!tmp.renameTo(activeFile)) { activeFile.delete(); if (!tmp.renameTo(activeFile)) throw SkinException("Không lưu được lựa chọn giao diện.") }
    }

    /** App bị tắt giữa hai lần đổi tên trong [replace]: gói chỉ còn ở `<mã>.cu` → đổi lại tên thật. */
    private fun recover(id: String) {
        val old = File(root, id + OLD)
        if (!old.isDirectory || File(root, id).exists()) return
        synchronized(LOCK) { if (!File(root, id).exists()) old.renameTo(File(root, id)) }
    }

    fun list(): List<SkinEntry> {
        root.list().orEmpty().filter { it.endsWith(OLD) }.map { it.removeSuffix(OLD) }.filter(ID::matches).forEach(::recover)
        val own = root.listFiles { f -> f.isDirectory && ID.matches(f.name) }.orEmpty()
            .mapNotNull { dir -> read(dir.name)?.let { SkinEntry(dir.name, it, false) } }.sortedBy { it.skin.name.lowercase() }
        // diag: bỏ qua gói có sẵn không đọc được — có test kiểm mọi gói có sẵn, hỏng thì chỉ thiếu một dòng.
        val ready = builtins().mapNotNull { (id, text) -> runCatching { SkinEntry(id, PadSkin.decode(text), true) }.getOrNull() }
        return own + ready
    }

    fun read(id: String): PadSkin? {
        // diag: bỏ qua gói hỏng — coi như không có, người chơi thấy bộ nút mặc định.
        if (id.startsWith(BUILTIN)) return builtins()[id]?.let { runCatching { PadSkin.decode(it) }.getOrNull() }
        if (!ID.matches(id)) return null
        recover(id)
        return runCatching { PadSkin.decode(File(root, "$id/$JSON_NAME").readText()) }.getOrNull()
    }

    fun isBuiltin(id: String) = id.startsWith(BUILTIN)

    /**
     * Nạp gói để chơi hệ máy [layout] (`PadLayout.skinKey`; null = chỉ nền dùng chung). Chỉ giải mã nền mà hệ máy đó dùng và dừng ở
     * [MAX_PIXELS], nên gói nặng tới đâu cũng không làm hết RAM; ảnh vượt trần thì nút đó dùng hình mặc định.
     */
    fun load(id: String, layout: String?): LoadedSkin? = read(id)?.let { skin ->
        val dir = File(root, id)
        var left = MAX_PIXELS
        LoadedSkin(skin, wanted(skin, layout).mapNotNull { (name, side) ->
            val file = File(dir, name)
            val cost = pixels(file, side)
            if (cost > left) return@mapNotNull null
            decode(file, side)?.let { left -= cost; name to it }
        }.toMap())
    }

    fun loadActive(layout: String?): LoadedSkin? = activeId()?.let { load(it, layout) }

    /** Ảnh cần cho một hệ máy → cạnh dài nhất khi giải mã; ảnh nút trước, nền sau. */
    private fun wanted(skin: PadSkin, layout: String?): Map<String, Int> {
        val keys = listOfNotNull(layout, PadSkin.ANY)
        val backdrops = skin.views.filterKeys { it.substringBefore('/') in keys }.values.mapNotNull { it.background }
        return skin.images.values.associateWith { BUTTON_SIDE } + backdrops.associateWith { MAX_SIDE }
    }

    /** Mở phiên chỉnh: thư mục nháp chứa bản sao ảnh của gói [id] (null hoặc gói có sẵn = tạo gói mới). */
    fun edit(id: String?): SkinEdit {
        val source = id?.let(::read)
        val target = id?.takeIf { source != null && !isBuiltin(it) }
        val draft = File(root, DRAFT).apply { deleteRecursively(); mkdirs() }
        if (target != null) source?.files?.forEach { name ->
            File(root, "$target/$name").takeIf { it.isFile }?.copyTo(File(draft, name))
        }
        val start = when {
            source == null -> PadSkin()
            target == null -> source.copy(name = "${source.name} (của tôi)".take(40), author = "")
            else -> source
        }
        return SkinEdit(target ?: newId(), start, draft)
    }

    /** Lưu phiên chỉnh thành gói và chọn dùng luôn. */
    fun commit(edit: SkinEdit, skin: PadSkin) {
        replace(edit.id, skin.sanitized(), edit.dir)
        setActive(edit.id)
    }

    fun discard(edit: SkinEdit) { edit.dir.deleteRecursively() }

    fun delete(id: String) {
        if (!ID.matches(id)) return
        if (activeId() == id) setActive(null)
        File(root, id + OLD).deleteRecursively() // trước, kẻo bị coi là gói cần khôi phục
        File(root, id).deleteRecursively()
    }

    /** Đóng gói thành `.monikaskin` (zip). */
    fun export(id: String, out: OutputStream) {
        val skin = read(id) ?: throw SkinException("Không đọc được gói này.")
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(JSON_NAME)); zip.write(skin.encode().toByteArray()); zip.closeEntry()
            skin.files.sorted().forEach { name ->
                val file = File(root, "$id/$name")
                if (file.isFile) { zip.putNextEntry(ZipEntry(name)); file.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
            }
        }
    }

    /**
     * Nhập gói từ người khác. Chỉ nhận skin.json và ảnh có tên hợp lệ nằm ngay gốc gói (không đường dẫn), có giới hạn số tệp,
     * cỡ tệp và cỡ ảnh. Gói lỗi thì không để lại gì. Trả về mã gói mới.
     */
    fun import(input: InputStream): String {
        val tmp = File(root, IMPORT).apply { deleteRecursively(); mkdirs() }
        try {
            var total = 0L
            var count = 0
            var json: String? = null
            try {
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (++count > MAX_FILES) throw SkinException("Gói có quá nhiều tệp.")
                        if (entry.isDirectory) continue
                        val limit = if (entry.name == JSON_NAME) MAX_JSON else MAX_IMAGE
                        val wanted = entry.name == JSON_NAME || PadSkin.validFile(entry.name)
                        val bytes = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_TOTAL || bytes.size() + n > limit) throw SkinException("Gói quá nặng (tối đa ${MAX_TOTAL / MB} MB).")
                            if (wanted) bytes.write(buffer, 0, n)
                        }
                        if (entry.name == JSON_NAME) json = bytes.toString("UTF-8")
                        else if (wanted) {
                            // validFile đã cấm dấu gạch chéo và ".."; kiểm lại đường dẫn thật để không bao giờ ghi ra ngoài thư mục nháp.
                            val out = File(tmp, entry.name)
                            if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) throw SkinException("Gói có tên tệp không hợp lệ.")
                            out.writeBytes(bytes.toByteArray())
                        }
                    }
                }
            } catch (e: java.util.zip.ZipException) { throw SkinException("Tệp này không phải gói giao diện tay cầm.", e) }
            // Tên tệp trong zip sai mã hóa thì ZipInputStream ném IllegalArgumentException.
            catch (e: IllegalArgumentException) { throw SkinException("Gói bị hỏng. Bạn tải lại rồi thử nhé.", e) }
            catch (e: java.io.EOFException) { throw SkinException("Gói bị thiếu dữ liệu. Bạn tải lại rồi thử nhé.", e) }
            val skin = PadSkin.decode(json ?: throw SkinException("Tệp này không phải gói giao diện tay cầm."))
            // Trần bộ nhớ tính trên cỡ sau giải mã: ảnh một màu nén rất nhỏ nên giới hạn dung lượng tệp không chặn được.
            (skin.views.keys.map { it.substringBefore('/') } + PadSkin.ANY).toSet().forEach { layout ->
                if (wanted(skin, layout).entries.sumOf { (name, side) -> pixels(File(tmp, name), side) } > MAX_PIXELS)
                    throw SkinException("Gói có quá nhiều ảnh lớn, máy không đủ bộ nhớ để chạy.")
            }
            skin.files.forEach { name ->
                if (decode(File(tmp, name)) == null) throw SkinException("Gói thiếu ảnh hoặc ảnh bị hỏng: $name")
            }
            val id = newId()
            replace(id, skin, tmp)
            return id
        } finally { tmp.deleteRecursively() }
    }

    /** Ghi [skin] cùng các ảnh nó dùng (lấy từ [images]) vào gói [id]. */
    private fun replace(id: String, skin: PadSkin, images: File) = synchronized(LOCK) {
        val fresh = File(root, "$id.moi").apply { deleteRecursively(); mkdirs() }
        val old = File(root, id + OLD).apply { deleteRecursively() }
        val target = File(root, id)
        try {
            skin.files.forEach { name -> File(images, name).takeIf { it.isFile }?.copyTo(File(fresh, name)) }
            File(fresh, JSON_NAME).writeText(skin.encode())
            if (target.exists() && !target.renameTo(old)) throw SkinException("Không ghi được gói giao diện.")
            if (!fresh.renameTo(target)) { old.renameTo(target); throw SkinException("Không ghi được gói giao diện.") }
        } finally { fresh.deleteRecursively(); if (target.exists()) old.deleteRecursively() }
    }

    private fun newId(): String {
        var id: String
        do { id = "g" + java.util.UUID.randomUUID().toString().take(8) } while (File(root, id).exists())
        return id
    }

    companion object {
        private const val OLD = ".cu"
        private val LOCK = Any()
        const val JSON_NAME = "skin.json"
        const val EXTENSION = "monikaskin"
        const val BUILTIN = "san-"
        private const val DRAFT = "nhap.tam"
        private const val IMPORT = "nhan.tam"
        private const val MB = 1024 * 1024L
        private const val MAX_TOTAL = 40 * MB
        private const val MAX_IMAGE = 12 * MB
        private const val MAX_JSON = 256 * 1024L
        private const val MAX_FILES = 200
        /** Cạnh dài nhất của ảnh khi giữ trong bộ nhớ. */
        const val MAX_SIDE = 2048
        /** Cạnh dài nhất của ảnh nút: nút lớn nhất trên màn cũng hiếm khi quá cỡ này. */
        const val BUTTON_SIDE = 512
        /** Tổng điểm ảnh giữ trong bộ nhớ cho một hệ máy (4 byte mỗi điểm, tức 80 MB): đủ 4 nền cỡ tối đa và mọi nút. */
        const val MAX_PIXELS = 20 * 1024 * 1024L
        private val ID = Regex("g[0-9a-f]{8}")
        private const val ASSETS = "pad-skins"

        fun of(context: Context): PadSkinStore {
            val app = context.applicationContext
            return PadSkinStore(File(app.filesDir, "pad-skins")) { builtin(app) }
        }

        private fun builtin(context: Context): Map<String, String> =
            context.assets.list(ASSETS).orEmpty().filter { it.endsWith(".json") }.sorted()
                .associate { BUILTIN + it.removeSuffix(".json") to context.assets.open("$ASSETS/$it").bufferedReader().use { r -> r.readText() } }

        /** Đọc ảnh, tự thu nhỏ ảnh quá lớn. null = không phải ảnh. */
        fun decode(file: File, maxSide: Int = MAX_SIDE): ImageBitmap? = decodeBitmap({ file.inputStream() }, maxSide)?.asImageBitmap()

        /** Cỡ ảnh ghi trong đầu tệp, chưa giải mã; (0, 0) hoặc âm = không phải ảnh. */
        private fun bounds(open: () -> InputStream?): Pair<Int, Int> {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open()?.use { BitmapFactory.decodeStream(it, null, o) }
            return o.outWidth to o.outHeight
        }

        private fun sample(w: Int, h: Int, maxSide: Int): Int { var s = 1; while (maxOf(w, h) / s > maxSide) s *= 2; return s }

        /** Số điểm ảnh sau khi giải mã với cạnh dài nhất [maxSide]. */
        internal fun pixels(file: File, maxSide: Int): Long {
            // diag: bỏ qua tệp không đọc được — tính 0, bước giải mã ngay sau đó sẽ báo thiếu ảnh.
            val (w, h) = runCatching { bounds { file.inputStream() } }.getOrDefault(0 to 0)
            if (w <= 0 || h <= 0) return 0
            val s = sample(w, h, maxSide)
            return (w / s).coerceAtLeast(1).toLong() * (h / s).coerceAtLeast(1)
        }

        fun decodeBitmap(open: () -> InputStream?, maxSide: Int = MAX_SIDE): Bitmap? = try {
            val (w, h) = bounds(open)
            if (minOf(w, h) <= 0) null
            else open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample(w, h, maxSide) }) }
        } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null } catch (_: OutOfMemoryError) { null }
    }
}

/** Phiên chỉnh sửa: ảnh mới nằm ở [dir] (thư mục nháp) cho tới khi lưu. */
class SkinEdit(val id: String, val start: PadSkin, val dir: File) {
    private var next = 0

    /** Ghi ảnh vào nháp, trả về tên tệp. */
    fun addImage(hint: String, bitmap: Bitmap, photo: Boolean = false): String {
        val base = hint.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }.ifEmpty { "anh" }.take(24)
        var name: String
        do { name = "$base-${next++}.${if (photo) "jpg" else "png"}" } while (File(dir, name).exists())
        File(dir, name).outputStream().use {
            if (!bitmap.compress(if (photo) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 92, it)) throw SkinException("Không ghi được ảnh.")
        }
        return name
    }
}
