package vn.aow.monika.pc

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile

/**
 * Save của một game Java, trong thư mục riêng [home] của nó. Hai trình chạy ghi hai kiểu: máy Java (FreeJ2ME-Plus) ghi ở `rms/<tên game>`, nano_j2me
 * ghi ở `nano`. [bring] chép save mới nhất sang kiểu của trình sắp chạy. Không đổi hay xóa tệp của bên kia, và bản bị thay luôn được cất vào `save-cu`.
 */
internal class JavaSaves(private val home: File, private val jar: File) {
    /** Một kho save của game: [records] theo số thứ tự mà game dùng để tìm lại. */
    internal class Store(val name: String, val nextId: Int, val changed: Long, val records: List<Pair<Int, ByteArray>>)

    val nano = File(home, "nano")
    private val machine = File(home, "rms")

    /** Lỗi nếu có kho không đọc hay không ghi được, [SaveHeldException] nếu tệp đang bị chương trình khác giữ; khi đó chưa có gì bị thay. */
    fun bring(to: JavaEngine) {
        checkSavesFree(machineFiles() + nano.listFiles().orEmpty())
        val (from, into) = if (to == JavaEngine.NANO) machineFiles() to nanoFiles() else nanoFiles() to machineFiles()
        val held = into.maxOfOrNull { it.lastModified() } ?: 0
        val newest = from.maxOfOrNull { it.lastModified() } ?: 0
        nanoAhead = to == JavaEngine.NANO && held > newest
        if (newest <= held) return
        val made = if (to == JavaEngine.NANO) machineStores().map { File(nano, it.name.fileName() + ".rms") to toNano(it) } else nanoStores().map { File(machineFolder(), it.name.fileName()) to toMachine(it) }
        if (into.isNotEmpty()) keep(if (to == JavaEngine.NANO) nano else machine)
        into.forEach { check(it.delete()) { "Không thay được save ${it.name}" } }
        for ((file, bytes) in made) {
            file.parentFile.mkdirs()
            file.replaceWith { it.writeBytes(bytes) }
            file.setLastModified(newest) // bằng nhau nghĩa là hai bên đang giữ cùng một save
        }
    }

    /** Lúc sắp chạy, nano_j2me đã có ván chơi mới hơn máy Java. */
    private var nanoAhead = false

    /** nano_j2me vừa mở game không được: cất thứ nó ghi dở để máy Java dùng đúng save của mình. Trước đó nó đã có ván chơi riêng thì để yên cho máy Java nhận. */
    fun forgetNano() {
        val files = if (nanoAhead) emptyList() else nanoFiles()
        if (files.isEmpty()) return
        keep(nano)
        files.forEach { it.delete() }
    }

    private fun keep(folder: File) {
        val to = File(home, "save-cu/${LocalDateTime.now().format(STAMP)}-${folder.name}")
        check(folder.copyRecursively(to, overwrite = true)) { "Không cất được save cũ" }
    }

    private fun nanoFiles() = nano.listFiles { f -> f.isFile && f.extension == "rms" }.orEmpty().toList()
    private fun machineFiles() = machine.walk().filter { it.isFile }.toList()

    /** FreeJ2ME-Plus đặt tên thư mục theo tên game ở dòng `MIDlet-1`. */
    private fun machineFolder(): File = machine.listFiles { f -> f.isDirectory }?.maxByOrNull { it.lastModified() } ?: File(machine, midletName().replace(":", "").fileName())

    private fun midletName(): String = ZipFile(jar).use { zip ->
        val entry = zip.entries().asSequence().first { it.name.equals("META-INF/MANIFEST.MF", ignoreCase = true) }
        val text = zip.getInputStream(entry).use { it.readBytes() }.decodeToString().replace("\r\n", "\n").replace("\n ", "")
        checkNotNull(NAME.find(text)) { "Không thấy tên game trong ${jar.name}" }.groupValues[1].trim()
    }

    private fun machineStores(): List<Store> {
        val (books, others) = machineFiles().partition { it.extension == "rms" }
        val owned = books.map { it.path.removeSuffix("rms") } // mỗi bản ghi là một tệp: <kho>.1, <kho>.2
        return books.map(::machineStore) + others.filter { file -> owned.none { file.path.startsWith(it) } }.map(::waitingStore)
    }

    /** Kho do [toMachine] ghi mà máy Java chưa mở tới. */
    private fun waitingStore(file: File): Store = DataInputStream(file.inputStream().buffered()).use { from ->
        from.readUnsignedShort()
        val nextId = from.readUnsignedShort()
        val records = List(from.readUnsignedShort()) { ByteArray(from.readUnsignedShort()).also(from::readFully) }
        val changed = from.readLong()
        Store(file.name, nextId, changed, records.map { from.readInt() to it })
    }

    private fun machineStore(file: File): Store {
        val text = file.readBytes().let { bytes -> bytes.decodeToString().takeUnless { '\uFFFD' in it } ?: bytes.toString(Charsets.ISO_8859_1) }
        fun value(key: String) = checkNotNull(Regex("^\\s*\"$key\": \"?(.*?)\"?,?$", RegexOption.MULTILINE).find(text)) { "Save ${file.name} thiếu $key" }.groupValues[1]
        val name = value("recordName")
        check('?' !in name) { "Tên kho save có chữ mà máy Java không ghi lại được" }
        val ids = value("ids").trim('[', ']').split(',').mapNotNull { it.trim().toIntOrNull() }
        return Store(name, value("compatibleLastId").toInt(), value("lastModified").toLong(), ids.map { it to File(file.parentFile, "${file.nameWithoutExtension}.$it").readBytes() })
    }

    private fun nanoStores(): List<Store> = nanoFiles().map { file ->
        DataInputStream(file.inputStream().buffered()).use { from ->
            check(from.readInt() == NJRS && from.readUnsignedShort() == 1) { "Save ${file.name} không đúng kiểu" }
            from.readUnsignedShort()
            val nextId = from.readUnsignedShort()
            val records = List(from.readUnsignedShort()) { from.readUnsignedShort() to ByteArray(from.readUnsignedShort()).also(from::readFully) }.toMutableList()
            var changed = file.lastModified()
            while (from.available() >= 8) when (from.readInt()) {
                NJBG -> {
                    from.readInt()
                    repeat(from.readInt()) {
                        val id = from.readUnsignedShort()
                        from.readUnsignedShort()
                        val data = ByteArray(from.readInt()).also(from::readFully)
                        records[records.indexOfFirst { it.first == id }] = id to data
                    }
                }
                NJMT -> { from.readInt(); changed = from.readLong() }
                else -> break
            }
            Store(file.nameWithoutExtension, nextId, changed, records)
        }
    }

    internal companion object {
        // Kiểu tệp của nano_j2me, xem đầu src/midp/nj_lib_rms.c của nó.
        private const val NJRS = 0x4E4A5253
        private const val NJBG = 0x4E4A4247
        private const val NJMT = 0x4E4A4D54
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
        private val NAME = Regex("""^MIDlet-1\s*:([^,\n]*),""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

        /** Cùng cách đổi tên với hai trình chạy: dấu phân cách thành gạch dưới. */
        private fun String.fileName() = replace(Regex("""[\\/:*?"<>|]"""), "_")

        private fun bytes(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).use(write) }.toByteArray()

        internal fun toNano(store: Store): ByteArray = bytes {
            val big = store.records.filter { it.second.size > 0xFFFF }
            writeInt(NJRS); writeShort(1); writeShort(0); writeShort(store.nextId); writeShort(store.records.size)
            for ((id, data) in store.records) { writeShort(id); writeShort(if (data.size > 0xFFFF) 0 else data.size); if (data.size <= 0xFFFF) write(data) }
            if (big.isNotEmpty()) {
                writeInt(NJBG); writeInt(1); writeInt(big.size)
                for ((id, data) in big) { writeShort(id); writeShort(0); writeInt(data.size); write(data) }
            }
            writeInt(NJMT); writeInt(1); writeLong(store.changed)
        }

        /** Kiểu cũ của FreeJ2ME: nó tự đọc rồi ghi lại theo kiểu mới ở lần mở đầu tiên. */
        internal fun toMachine(store: Store): ByteArray = bytes {
            writeShort(1); writeShort(store.nextId); writeShort(store.records.size)
            for ((_, data) in store.records) { check(data.size <= 0xFFFF) { "Save quá lớn so với kiểu của máy Java" }; writeShort(data.size); write(data) }
            writeLong(store.changed)
            for ((id, _) in store.records) writeInt(id)
        }
    }
}
