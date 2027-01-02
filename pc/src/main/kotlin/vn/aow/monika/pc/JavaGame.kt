@file:Suppress("DEPRECATION", "removal") // SecurityManager: có tới JDK 23, gói PC ghim JDK 21.

package vn.aow.monika.pc

import java.awt.AWTPermission
import java.awt.GraphicsEnvironment
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.io.File
import java.io.FilePermission
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.ReflectPermission
import java.net.InetAddress
import java.net.URLClassLoader
import java.nio.file.LinkPermission
import java.security.CodeSource
import java.security.Permission
import java.security.PermissionCollection
import java.security.Permissions
import java.security.Policy
import java.security.ProtectionDomain
import java.util.PropertyPermission
import javax.imageio.ImageIO
import javax.sound.sampled.AudioPermission
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Chạy một game Java (J2ME) bằng FreeJ2ME-Plus trong tiến trình riêng, có rào (V216). Thư mục hiện hành của tiến trình phải là
 * [data]: đó là nơi DUY NHẤT game và trình chạy được đọc ghi. Rào không dựng được thì ném lỗi, không chạy game.
 *
 * Trình chạy cũng bị rào như game chứ không được tin: nếu nó được đọc cả máy thì game chỉ cần đổi một biến của nó để nhờ đọc hộ.
 *
 * [inFrame]: không mở cửa sổ nào, gửi hình qua stdout cho Monika vẽ ([JavaStage], V217).
 */
internal fun runJavaGame(runner: File, game: File, data: File, width: Int, height: Int, inFrame: Boolean = false) {
    // Không để lỗi thoát ra khỏi main: tệp .exe sẽ hiện hộp thoại tiếng Anh và đứng chờ. Monika đọc mã thoát rồi báo bằng tiếng Việt.
    fun stop(code: Int, e: Throwable): Nothing {
        e.printStackTrace()
        exitProcess(code)
    }
    val began = sinceOpened()
    if (inFrame) System.setProperty("java.awt.headless", "true") // đặt trước khi chạm tới AWT
    val stage = if (inFrame) JavaStage() else null
    val main = try { fence(runner, game, data) } catch (e: Throwable) { stop(JavaPlayer.NO_FENCE, e) }
    System.err.println("[java] mở game: máy Java $began ms, dựng rào ${sinceOpened() - began} ms") // System.err vì stdout đang chở hình
    try {
        if (stage != null) stage.play(main.declaringClass.classLoader, game, width, height) else play(main, game, width, height)
    } catch (e: Throwable) {
        stop(JavaPlayer.NOT_LOADED, e)
    }
}

/** Dựng rào rồi trả về hàm mở của trình chạy. */
private fun fence(runner: File, game: File, data: File): Method {
    val home = data.canonicalFile
    check(File("").absoluteFile.canonicalFile == home) { "Thư mục hiện hành phải là thư mục dữ liệu của game" }
    check(!game.canonicalPath.startsWith(home.path + File.separator)) { "Tệp game không được nằm trong thư mục ghi được" }
    // Cha là bộ nạp của JDK, không phải của Monika: game không gọi được lớp nào của Monika.
    val loader = URLClassLoader("freej2me", arrayOf(runner.canonicalFile.toURI().toURL()), ClassLoader.getPlatformClassLoader())
    val main = loader.loadClass("org.recompile.freej2me.FreeJ2ME").getMethod("main", Array<String>::class.java)
    Thread.currentThread().contextClassLoader = loader

    Policy.setPolicy(JavaGamePolicy(loader, runner.canonicalFile, game.canonicalFile, home))
    // JDK dò phông chữ khắp máy ở lần dùng đầu tiên: cho dò xong trước khi dựng rào.
    BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics().fontMetrics.stringWidth("Monika")
    ImageIO.setUseCache(false) // khỏi cần thư mục tạm chung của máy
    System.setProperty("user.home", home.path)
    val app = System.getProperty("java.class.path").split(File.pathSeparator).map { File(it).absoluteFile }
    val guard = JavaGameGuard(app + runner.canonicalFile + game.canonicalFile, home)
    // Hỏi thử một lượt để nạp đủ lớp: rào đã dựng mà còn phải nạp lớp của chính nó thì nó tự gọi mình tới tràn ngăn xếp.
    for (path in listOf(home.path, "..", "x ")) for (ask in listOf(guard::checkRead, guard::checkWrite, guard::checkDelete, guard::checkLink))
        runCatching { ask(path) }
    System.setSecurityManager(guard)
    check(System.getSecurityManager() is JavaGameGuard) { "Không dựng được rào" }

    return main
}

private fun play(main: Method, game: File, width: Int, height: Int) {
    val room = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val scale = minOf((room.width - 20) / width, (room.height - 80) / height).coerceAtLeast(1) // chừa thanh tiêu đề và thanh lệnh
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(JavaKeys())
    val state = main.declaringClass.classLoader.run { loadClass("org.recompile.mobile.Mobile").getField("midlet") to loadClass("org.recompile.mobile.MobilePlatform").getField("appTerminated") }
    fun running() = state.first.get(null) != null
    fun ended() = state.second.getBoolean(null)
    running(); ended() // nạp hai lớp này ở đây: hai luồng cùng nạp lần đầu thì có thể chờ nhau mãi
    // Người chơi chọn Thoát trong game thì trình chạy chỉ hiện dòng "APP TERMINATED!": đóng luôn để về Thư viện.
    thread(isDaemon = true, name = "cho-thoat") {
        while (!ended()) Thread.sleep(300)
        Thread.sleep(500) // game có thể còn đang ghi save
        exitProcess(0)
    }
    // Trình chạy giải mã tham số kiểu URL nên hai dấu này phải viết thành mã.
    val path = game.canonicalPath.replace("%", "%25").replace("+", "%2B")
    try {
        main.invoke(null, arrayOf(path, "0", "$width", "$height", "$scale"))
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
    // Game không nạp được thì trình chạy chỉ ghi nhật ký rồi đứng im, thường không có cửa sổ nào. Luồng "MIDlet" là luồng mở game.
    while (!running() && !ended() && Thread.getAllStackTraces().keys.any { it.name == "MIDlet" }) Thread.sleep(100)
    check(running() || ended()) { "Trình chạy không nạp được game" }
}

/**
 * Trình chạy chỉ nhận phím số ở bàn phím số, xếp theo vị trí trên điện thoại (phím 7 của máy tính là phím 1). Bàn phím nhỏ không có
 * cụm đó, nên hàng số phía trên cũng dùng được, đúng theo số ghi trên phím.
 */
internal class JavaKeys(private val now: () -> Long = System::currentTimeMillis) : KeyEventDispatcher {
    private var escapedAt = 0L

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.id != KeyEvent.KEY_PRESSED && e.id != KeyEvent.KEY_RELEASED) return false
        when (val key = e.keyCode) {
            KeyEvent.VK_0 -> e.keyCode = KeyEvent.VK_NUMPAD0
            in KeyEvent.VK_1..KeyEvent.VK_9 -> e.keyCode = KeyEvent.VK_NUMPAD0 + PHONE[key - KeyEvent.VK_1]
            KeyEvent.VK_BACK_SPACE -> e.keyCode = KeyEvent.VK_A
            KeyEvent.VK_ESCAPE -> if (e.id == KeyEvent.KEY_RELEASED) {
                // Như các hệ khác: bấm hai lần mới thoát, đóng đúng cách như bấm nút đóng cửa sổ.
                if (now() - escapedAt < 2_000) SwingUtilities.getWindowAncestor(e.component)?.let { it.dispatchEvent(WindowEvent(it, WindowEvent.WINDOW_CLOSING)) }
                escapedAt = now()
            }
        }
        return false
    }

    internal companion object {
        /** Phím 1 đến 9 của điện thoại nằm ở phím nào của bàn phím số. */
        val PHONE = intArrayOf(7, 8, 9, 4, 5, 6, 1, 2, 3)
    }
}

/** Quyền theo nơi mã được nạp. Lớp của game mang nguồn rỗng (trình chạy tự dựng lại), nên mọi nguồn lạ đều chỉ có quyền của game. */
private class JavaGamePolicy(private val emulator: ClassLoader, runner: File, game: File, data: File) : Policy() {
    private val trusted = setOf(JavaGamePolicy::class.java.classLoader, ClassLoader.getPlatformClassLoader())

    private val gameRights = Permissions().apply {
        add(FilePermission(data.path, "read,write"))
        add(FilePermission(data.path + File.separator + "-", "read,write,delete"))
        add(FilePermission(game.path, "read"))
        add(FilePermission(runner.path, "read"))
        // Đọc được tên người dùng, bản Windows... nhưng không có đường nào gửi ra ngoài.
        add(PropertyPermission("*", "read,write"))
        add(AudioPermission("play"))
        for (name in listOf("exitVM.*", "modifyThread", "modifyThreadGroup", "accessDeclaredMembers"))
            add(RuntimePermission(name))
    }

    /** Hơn game ba quyền; khi game gọi vào trình chạy thì JDK chỉ tính phần chung của hai bên. */
    private val emulatorRights = Permissions().apply {
        gameRights.elements().iterator().forEach { add(it) }
        add(RuntimePermission("createClassLoader"))
        add(ReflectPermission("suppressAccessChecks"))
        add(AWTPermission("showWindowWithoutWarningBanner"))
        if (File.separatorChar == '/') for (dir in listOf("/dev/input", "/sys/class/input")) { // dò tay cầm trên Linux, bị cấm là nó dừng hẳn
            add(FilePermission(dir, "read"))
            add(FilePermission("$dir/-", "read"))
        }
    }

    override fun implies(domain: ProtectionDomain, permission: Permission): Boolean = when (domain.classLoader) {
        in trusted -> true
        emulator -> emulatorRights.implies(permission)
        else -> gameRights.implies(permission)
    }

    override fun getPermissions(codesource: CodeSource?): PermissionCollection = Permissions()
    override fun getPermissions(domain: ProtectionDomain): PermissionCollection = Permissions()
}

/**
 * Lớp chặn thứ hai, không xét ai đang gọi: cả tiến trình này, kể cả JDK, không bao giờ cần những việc dưới đây. Nhờ vậy lừa được
 * trình chạy nâng quyền cho một lớp thì lớp đó vẫn không ra ngoài được.
 */
private class JavaGameGuard(files: List<File>, data: File) : SecurityManager() {
    private val runtime = root(System.getProperty("java.home"))
    private val writable = root(data.path)
    private val readable = files.map { root(it.path) } + runtime + writable +
        (System.getenv("SystemRoot")?.let { listOf(root(it)) } ?: LINUX.map(::root)) // phông chữ, thư viện hệ thống

    override fun checkPermission(perm: Permission) {
        if (perm.name in LOCKED || perm is LinkPermission) deny(perm.name)
        super.checkPermission(perm)
    }

    override fun checkExec(cmd: String) = deny("mở chương trình $cmd")
    override fun checkConnect(host: String, port: Int) = deny("nối mạng tới $host:$port")
    override fun checkConnect(host: String, port: Int, context: Any) = checkConnect(host, port)
    override fun checkListen(port: Int) = deny("mở cổng $port")
    override fun checkAccept(host: String, port: Int) = deny("nhận kết nối từ $host")
    override fun checkMulticast(maddr: InetAddress) = deny("mạng nội bộ")

    override fun checkRead(file: String) {
        if (readable.none { file within it }) deny("đọc $file")
        super.checkRead(full(file))
    }

    override fun checkRead(file: String, context: Any) {
        checkRead(file)
        super.checkRead(full(file), context)
    }

    override fun checkWrite(file: String) {
        // Windows tìm .dll cả ở thư mục hiện hành: tệp game để lại đó có thể được nạp ở lần chạy sau.
        if (!(file within writable) || file.contains(".dll", ignoreCase = true)) deny("ghi $file")
        super.checkWrite(full(file))
    }

    override fun checkDelete(file: String) {
        if (!(file within writable)) deny("xóa $file")
        super.checkDelete(full(file))
    }

    override fun checkLink(lib: String) {
        if (('/' in lib || '\\' in lib) && !(lib within runtime)) deny("nạp $lib")
        super.checkLink(lib)
    }

    /** Quyền ghi theo đường dẫn đầy đủ, mà JDK so nguyên văn. */
    private fun full(path: String) = root(path).path

    private fun root(path: String) = File(path).absoluteFile.normalize()

    private infix fun String.within(root: File): Boolean {
        val parts = split('/', '\\')
        // Windows bỏ dấu chấm và dấu cách ở cuối tên, nên "..<dấu cách>" qua được bước rút gọn của Java mà vẫn lùi thư mục.
        if (parts.any { it != "." && it != ".." && (it.endsWith(".") || it.endsWith(" ")) }) return false
        return root(this).startsWith(root) // so theo từng tầng thư mục, Windows thì không phân biệt hoa thường
    }

    private fun deny(what: String): Nothing = throw SecurityException("Monika không cho game Java: $what")

    private companion object {
        val LOCKED = setOf("setSecurityManager", "createSecurityManager", "setPolicy")
        val LINUX = listOf("/usr", "/etc", "/lib", "/proc", "/sys", "/dev") // chỉ để thử trên máy phát triển
    }
}
