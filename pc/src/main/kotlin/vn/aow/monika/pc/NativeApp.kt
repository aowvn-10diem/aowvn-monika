package vn.aow.monika.pc

import java.io.File
import java.util.Properties

/** Bản dịch thẳng (pc/dich-thang): MonikaPC.exe là chính app, không có máy Java và trình mở app của jpackage đứng trước nên phải tự kể những gì trình đó kể. */
internal object NativeApp {
    /** GraalVM đặt dòng này khi chương trình chạy không qua máy Java. */
    val running = System.getProperty("org.graalvm.nativeimage.imagecode") == "runtime"

    fun describe() {
        if (!running) return
        val exe = File(ProcessHandle.current().info().command().orElse("")).absoluteFile
        val home = exe.parentFile.path
        fun tell(name: String, value: String) { if (System.getProperty(name) == null) System.setProperty(name, value) }
        tell("jpackage.app-path", exe.path)
        tell("compose.application.resources.dir", File(home, "app/resources").path)
        tell("java.home", home)
        System.setProperty("native.encoding", "UTF-8") // tờ khai trong .exe bảo Windows đưa mọi đường dẫn bằng bảng mã này
        for (library in listOf("skiko.library.path", "jna.boot.library.path", "sun.boot.library.path")) tell(library, home)
        javaClass.getResourceAsStream("/$BUILD_INFO")?.use { from -> Properties().apply { load(from) }.forEach { (name, value) -> tell("$name", "$value") } }
    }

    private const val BUILD_INFO = "ban-dung.properties"
}
