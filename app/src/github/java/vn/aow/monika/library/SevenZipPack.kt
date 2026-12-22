package vn.aow.monika.library

import vn.aow.monika.AppGraph
import vn.aow.monika.pack.PackManager
import java.io.File

/** Bản GitHub: nạp 7-Zip từ gói tải khi cần (`config.modules.sevenzip`), tải ngay nếu chưa có. */
internal object SevenZipPack {
    /** Ném [java.io.IOException] khi gói chưa tải được (mất mạng...). */
    fun load() {
        val packs = AppGraph.packs
        if (!packs.ready(PackManager.SEVENZIP, PackManager.SEVENZIP_LIB))
            kotlinx.coroutines.runBlocking { PackManager.install(PackManager.SEVENZIP) {} }
        System.load(File(packs.dir(PackManager.SEVENZIP), PackManager.SEVENZIP_LIB).absolutePath)
    }
}
