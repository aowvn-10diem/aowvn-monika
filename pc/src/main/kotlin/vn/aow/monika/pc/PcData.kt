package vn.aow.monika.pc

import java.io.File
import java.util.Properties

/** Nơi lưu cài đặt, save và cấu hình RetroArch. Nằm ngoài thư mục app nên thay bản mới không mất save. */
class PcData(val dir: File = defaultDir()) {
    val saves = File(dir, "save")
    val states = File(dir, "save-nhanh")
    val logs = File(dir, "nhat-ky")
    private val settings = File(dir, "cai-dat.properties")

    init { listOf(saves, states, logs).forEach { it.mkdirs() } }

    var gameDir: File?
        get() = load().getProperty("thuMucGame")?.let(::File)?.takeIf { it.isDirectory }
        set(value) {
            val p = load()
            if (value == null) p.remove("thuMucGame") else p.setProperty("thuMucGame", value.absolutePath)
            settings.writer(Charsets.UTF_8).use { p.store(it, null) }
        }

    private fun load() = Properties().apply {
        if (settings.isFile) runCatching { settings.reader(Charsets.UTF_8).use { load(it) } }
    }

    companion object {
        fun defaultDir(): File =
            File(System.getenv("LOCALAPPDATA") ?: File(System.getProperty("user.home"), ".local/share").path, "AowVN Monika PC")
    }
}
