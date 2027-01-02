package vn.aow.monika.pc

import java.io.File
import java.io.IOException
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Properties

/** Nơi lưu cài đặt, save và cấu hình RetroArch. Nằm ngoài thư mục app nên thay bản mới không mất save. */
class PcData(val dir: File = defaultDir()) {
    val saves = File(dir, "save")
    val states = File(dir, "save-nhanh")
    /** Save cũ, cất lại trước mỗi lần nhập save. */
    val backups = File(dir, "save-sao-luu")
    val logs = File(dir, "nhat-ky")
    /** Bài và ảnh đã tải; xóa lúc nào cũng được. */
    val cache = File(dir, "bo-dem")
    private val settings = File(dir, "cai-dat.properties")

    init { listOf(saves, states, logs, cache).forEach { it.mkdirs() } }

    /** Các thư mục game, cách nhau bằng `|` vì Windows cấm ký tự này trong tên. Bản cũ chỉ ghi một thư mục, đọc vẫn đúng. */
    var gameDirs: List<File>
        get() = get("thuMucGame").orEmpty().split('|').filter { it.isNotBlank() }.map(::File)
        set(value) = set("thuMucGame", value.joinToString("|") { it.absolutePath }.ifEmpty { null })

    /** Thư mục đang mở được để ghi bản ghép và mở hộp chọn; bỏ qua ổ rời đã rút. */
    val gameDir: File? get() = gameDirs.firstOrNull { it.isDirectory }

    /** Chỗ ghi bản ghép: không còn thư mục nào mở được thì dùng thư mục `Game` cạnh save. */
    val patchedDir: File get() = gameDir ?: File(dir, "Game")

    /** Thêm vào danh sách nếu chưa có, giữ nguyên mục cũ. */
    fun addGameDir(folder: File) { if (gameDirs.none { it.absoluteFile == folder.absoluteFile }) gameDirs += folder }

    var appearance: Appearance
        get() = Appearance.entries.firstOrNull { it.name == get("giaoDien") } ?: Appearance.SYSTEM
        set(value) = set("giaoDien", value.name)

    /** Người dùng tự bật hay tắt bài viết; null là chưa chọn, xem [feedOn]. */
    var feedChoice: Boolean?
        get() = get("baiViet")?.toBooleanStrictOrNull()
        set(value) = set("baiViet", value?.toString())

    /** Cùng luật Android: người dùng chọn thì theo người dùng; chưa chọn thì bản chính chủ bật ([A109]), bản tự dựng theo config (V193). */
    fun feedOn(configDefault: Boolean, official: Boolean = System.getProperty("monika.chinhChu") == "true"): Boolean =
        feedChoice ?: (official || configDefault)

    /** Cửa sổ bo góc do Monika tự vẽ; tắt thì dùng khung gốc của Windows. */
    var roundFrame: Boolean
        get() = get("khungBoGoc") != "false"
        set(value) = set("khungBoGoc", if (value) null else "false")

    /** Chơi ngay trong cửa sổ Monika; tắt thì mở bằng RetroArch như các bản trước. */
    var playInside: Boolean
        get() = get("choiTrongKhung") != "false"
        set(value) = set("choiTrongKhung", if (value) null else "false")

    /** Chạy trước vài khung hình để game đáp phím sớm hơn (V217 mục 14); khung tự tắt khi máy hay lõi không theo kịp. */
    var quickKeys: Boolean
        get() = get("botTre") != "false"
        set(value) = set("botTre", if (value) null else "false")

    var screenFit: ScreenFit
        get() = ScreenFit.entries.firstOrNull { it.name == get("tiLeHinh") } ?: ScreenFit.ORIGINAL
        set(value) = set("tiLeHinh", value.name)

    /** Hình nét từng điểm ảnh; tắt thì làm mịn. */
    var sharpPicture: Boolean
        get() = get("hinhNet") != "false"
        set(value) = set("hinhNet", value.toString())

    var volume: Int
        get() = get("amLuong")?.toIntOrNull()?.coerceIn(0, 100) ?: 100
        set(value) = set("amLuong", value.toString())

    var window: WindowPlace?
        get() = get("cuaSo")?.let(WindowPlace::parse)
        set(value) = set("cuaSo", value?.toString())

    private fun get(key: String): String? = load().getProperty(key)

    @Synchronized
    private fun set(key: String, value: String?) {
        val p = load()
        if (value == null) p.remove(key) else p.setProperty(key, value)
        p.storeSafely(settings)
    }

    private fun load() = Properties().apply {
        if (settings.isFile) runCatching { settings.reader(Charsets.UTF_8).use { load(it) } }
    }

    companion object {
        fun defaultDir(): File =
            File(System.getenv("LOCALAPPDATA") ?: File(System.getProperty("user.home"), ".local/share").path, "AowVN Monika PC")
    }
}

internal fun Properties.storeSafely(file: File) = file.replaceSafely { store(it, null) }

internal fun File.replaceSafely(write: (Writer) -> Unit) = replaceWith { it.writer(Charsets.UTF_8).use(write) }

/**
 * Ghi ra tệp tạm rồi đổi tên: tắt máy giữa chừng thì tệp cũ vẫn còn nguyên. [durable] là ép xuống tận đĩa trước khi đổi tên;
 * không ép thì mất điện ngay sau đó có thể để lại tệp mới toàn số 0. Chỉ bỏ qua với thứ tải lại được.
 */
internal fun File.replaceWith(durable: Boolean = true, write: (File) -> Unit) {
    val temp = File(parentFile, "$name.tam")
    try {
        write(temp)
        if (durable) FileChannel.open(temp.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        temp.delete()
    }
}

/** Có tệp save mà chương trình khác đang giữ. Không được chơi tiếp như chưa có save: lượt ghi sau sẽ đè lên save thật. */
internal class SaveHeldException(file: File) : IOException(
    (if (file.isFile && !file.canWrite()) "Tệp save ${file.name} đang để chế độ chỉ đọc nên không lưu tiếp được. Hãy bấm chuột phải vào tệp, chọn Properties và bỏ dấu Read-only. "
    else "Tệp save ${file.name} đang bị chương trình khác giữ (trình giả lập khác, trình đồng bộ hay diệt virus). Hãy đóng chương trình đó rồi bấm Chơi lại. ") +
        "Save của bạn vẫn còn nguyên ở ${file.parent}",
)

/** Chờ tới khi mở đọc và ghi được từng tệp save; quá [ms] thì ném [SaveHeldException]. */
internal fun checkSavesFree(files: List<File>, ms: Long = 2_000) {
    val end = System.nanoTime() + ms * 1_000_000
    for (file in files) while (file.exists()) {
        if (runCatching { FileChannel.open(file.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE).use { if (it.size() > 0) it.read(ByteBuffer.allocate(1)) } }.isSuccess) break
        if (System.nanoTime() > end) throw SaveHeldException(file)
        Thread.sleep(50)
    }
}
