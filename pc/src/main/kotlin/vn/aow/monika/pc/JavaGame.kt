@file:Suppress("DEPRECATION", "removal") // SecurityManager: có tới JDK 23, gói PC ghim JDK 21.

package vn.aow.monika.pc

import java.awt.AWTPermission
import java.awt.image.BufferedImage
import java.io.File
import java.io.FilePermission
import java.lang.reflect.InvocationTargetException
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

/**
 * Chạy một game Java (J2ME) bằng FreeJ2ME-Plus trong tiến trình riêng, có rào (V216). Thư mục hiện hành của tiến trình phải là
 * [data]: đó là nơi DUY NHẤT game và trình chạy được đọc ghi. Rào không dựng được thì ném lỗi, không chạy game.
 *
 * Trình chạy cũng bị rào như game chứ không được tin: nếu nó được đọc cả máy thì game chỉ cần đổi một biến của nó để nhờ đọc hộ.
 */
internal fun runJavaGame(runner: File, game: File, data: File, screen: List<String>) {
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

    // Trình chạy giải mã tham số kiểu URL nên hai dấu này phải viết thành mã.
    val path = game.canonicalPath.replace("%", "%25").replace("+", "%2B")
    try {
        main.invoke(null, arrayOf(path, "0") + screen)
    } catch (e: InvocationTargetException) {
        throw e.targetException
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
