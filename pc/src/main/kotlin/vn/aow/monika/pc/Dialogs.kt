package vn.aow.monika.pc

import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.awt.Component
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Hộp chọn tệp, thư mục và hộp hỏi của chính Windows. Null là người dùng bấm Hủy. Gọi ở luồng giao diện. */
object Dialogs {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    fun folder(title: String, start: File?, owner: Component? = null): File? =
        if (windows) await { FileBox(OPEN).use { it.ask(title, owner, start, options = PICK_FOLDERS) } } else plain(title, FileDialog.LOAD, owner)

    fun file(title: String, kind: String, extensions: Collection<String>, start: File? = null, owner: Component? = null): File? =
        if (windows) await { FileBox(OPEN).use { it.ask(title, owner, start, kind, extensions, options = FILE_MUST_EXIST) } } else plain(title, FileDialog.LOAD, owner)

    /** Không tự hỏi ghi đè: chỗ gọi hỏi bằng tiếng Việt. */
    fun saveAs(title: String, name: String, owner: Component? = null): File? =
        if (windows) await { FileBox(SAVE).use { it.ask(title, owner, null, name.substringAfterLast('.').uppercase(), listOf(name.substringAfterLast('.')), name, options = 0) } } else plain(title, FileDialog.SAVE, owner, name)

    fun confirm(title: String, question: String, owner: Component? = null): Boolean =
        windows && await { function("user32", "MessageBoxW").invokeInt(arrayOf(handle(owner), WString(question), WString(title), YES_NO_QUESTION)) } == YES

    /** Báo tin xấu, chặn tới khi bấm OK. Không cần luồng giao diện còn chạy được. */
    fun warn(title: String, text: String) {
        if (windows) function("user32", "MessageBoxW").invokeInt(arrayOf(null, WString(text), WString(title), OK_ERROR))
    }

    /** Máy không phải Windows chỉ dùng lúc lập trình. */
    private fun plain(title: String, mode: Int, owner: Component?, name: String? = null): File? =
        FileDialog(owner as? Frame, title, mode).run { file = name; isVisible = true; files.firstOrNull() }

    /** Hộp của Windows chặn luồng mở nó, nên mở ở luồng riêng; trong lúc chờ luồng giao diện vẫn vẽ cửa sổ Monika phía sau. */
    private fun <T> await(ask: () -> T): T {
        val loop = Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
        var answer: Result<T>? = null
        val left = AtomicBoolean()
        val asking = thread(name = "hop-thoai") {
            answer = runCatching {
                function("ole32", "CoInitializeEx").invokeInt(arrayOf(null, SINGLE_THREADED))
                try { ask() } finally { function("ole32", "CoUninitialize").invokeVoid(emptyArray()) }
            }
            while (!loop.exit() && !left.get()) Thread.sleep(5) // hộp đóng trước khi luồng giao diện kịp vào vòng chờ
        }
        loop.enter()
        left.set(true)
        asking.join() // không có cửa sổ nào thì vòng chờ của Java thôi sớm
        return checkNotNull(answer).getOrThrow()
    }

    private fun handle(owner: Component?): Pointer? = (owner as? ComposeWindow)?.let { Pointer(it.windowHandle) }

    private fun function(library: String, name: String) = NativeLibrary.getInstance(library).getFunction(name)

    private fun guid(text: String) = Memory(16).apply {
        val id = UUID.fromString(text)
        setInt(0, (id.mostSignificantBits ushr 32).toInt()); setShort(4, (id.mostSignificantBits ushr 16).toShort()); setShort(6, id.mostSignificantBits.toShort())
        for (i in 0..7) setByte(8L + i, (id.leastSignificantBits ushr (56 - 8 * i)).toByte())
    }

    private fun wide(text: String) = Memory((text.length + 1) * 2L).apply { setWideString(0, text) }

    /** Một đối tượng COM: gọi hàm theo số thứ tự trong bảng của giao diện. */
    private open class Com(val self: Pointer) : AutoCloseable {
        fun call(index: Int, vararg args: Any?): Int = Function.getFunction(self.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE)).invokeInt(arrayOf(self, *args))
        fun must(index: Int, vararg args: Any?) = call(index, *args).let { check(it == 0) { "Hộp chọn của Windows báo lỗi ${Integer.toHexString(it)}" } }
        override fun close() { call(2) }
    }

    private class FileBox(kind: Pair<String, String>) : Com(create(kind)) {
        fun ask(title: String, owner: Component?, start: File?, kind: String? = null, extensions: Collection<String> = emptyList(), name: String? = null, options: Int): File? {
            must(SET_OPTIONS, options or REAL_FILES or KEEP_WORK_DIR)
            must(SET_TITLE, WString(title))
            if (kind != null) {
                val texts = listOf(wide(kind), wide(extensions.joinToString(";") { "*.$it" }))
                must(SET_TYPES, 1, Memory(2L * Native.POINTER_SIZE).apply { texts.forEachIndexed { i, text -> setPointer(i.toLong() * Native.POINTER_SIZE, text) } })
                must(SET_EXTENSION, WString(extensions.first()))
            }
            if (name != null) must(SET_NAME, WString(name))
            start?.let(::item)?.use { call(SET_FOLDER, it.self) }
            val code = call(SHOW, handle(owner))
            if (code == CANCELLED) return null
            check(code == 0) { "Hộp chọn của Windows báo lỗi ${Integer.toHexString(code)}" }
            val picked = PointerByReference()
            must(GET_RESULT, picked)
            return Com(picked.value).use { found ->
                val path = PointerByReference()
                found.must(DISPLAY_NAME, FILE_PATH, path)
                File(path.value.getWideString(0)).also { function("ole32", "CoTaskMemFree").invokeVoid(arrayOf(path.value)) }
            }
        }
    }

    private fun create(kind: Pair<String, String>): Pointer {
        val made = PointerByReference()
        val code = function("ole32", "CoCreateInstance").invokeInt(arrayOf(guid(kind.first), null, IN_PROCESS, guid(kind.second), made))
        check(code == 0) { "Không mở được hộp chọn của Windows: ${Integer.toHexString(code)}" }
        return made.value
    }

    private fun item(file: File): Com? {
        val made = PointerByReference()
        val code = function("shell32", "SHCreateItemFromParsingName").invokeInt(arrayOf(WString(file.absolutePath), null, guid("43826d1e-e718-42ee-bc55-a1e261c37bfe"), made))
        return if (code == 0) Com(made.value) else null
    }

    private val OPEN = "dc1c5a9c-e88a-4dde-a5a1-60f82a20aef7" to "d57c7288-d4ad-4768-be02-9d969532d960"
    private val SAVE = "c0b4e2f3-ba21-4773-8dba-335ec946eb8b" to "84bccd23-5fde-4cdb-aea4-af64b83d78ab"
    private const val IN_PROCESS = 1
    private const val SINGLE_THREADED = 2
    private const val CANCELLED = 0x800704C7.toInt()
    private const val YES_NO_QUESTION = 0x24
    private const val OK_ERROR = 0x10
    private const val YES = 6

    // Số thứ tự hàm trong IFileDialog và IShellItem.
    private const val SHOW = 3
    private const val SET_TYPES = 4
    private const val SET_OPTIONS = 9
    private const val SET_FOLDER = 12
    private const val SET_NAME = 15
    private const val SET_TITLE = 17
    private const val GET_RESULT = 20
    private const val SET_EXTENSION = 22
    private const val DISPLAY_NAME = 5
    private const val FILE_PATH = 0x80058000.toInt()

    private const val KEEP_WORK_DIR = 0x8
    private const val PICK_FOLDERS = 0x20
    private const val REAL_FILES = 0x40
    private const val FILE_MUST_EXIST = 0x1000
}
