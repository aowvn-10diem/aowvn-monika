package vn.aow.monika.runner

import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * V212 PR 2b: lõi bản Google Play phát qua module Play Feature Delivery tải khi cần (`playcore_<lõi>`).
 *
 * Giao diện nhỏ giữa [CoreManager] và thư viện Play để test được mà không cần Google Play: bản thật là
 * [PlayCoreModules], test dùng bản giả. Không có mã HTTP nào ở đây; Play tự tải và cài module.
 */
interface CoreModules {
    /** Tên module chứa lõi [coreId] cho chip [abi]; null = lõi không phát qua module (đóng sẵn trong gói chính hoặc không có). */
    fun moduleFor(coreId: String, abi: String): String?

    /** Module Play đã cài trên máy. */
    fun installedModules(): Set<String>

    /** Xin Play cài [module] và báo từng trạng thái cho tới khi xong, hủy hoặc lỗi. Ngừng thu là gỡ bộ nghe. */
    fun install(module: String): Flow<ModuleUpdate>

    /** Mở hộp thoại của Play hỏi người chơi đồng ý tải (Play đòi khi gói lớn hoặc đang dùng dữ liệu di động). */
    fun confirm(sessionId: Int)

    /** Gọi sau khi cài xong để tiến trình đang chạy thấy được tệp của module (SplitCompat). */
    fun afterInstall()

    /**
     * Thư mục SplitCompat giải `.so` khi module được "giả cài" (thử bằng `bundletool --local-testing`).
     * Cài thật qua Play thì `.so` nằm ở nativeLibraryDir như lõi đóng sẵn; thư mục này chỉ là đường dự phòng.
     */
    fun emulatedLibDirs(): List<File>

    companion object {
        const val PREFIX = "playcore_"

        /** Đọc chuỗi `lõi:abi|abi;…` do Gradle sinh từ engines/play-cores.lock.json; phần sai dạng bị bỏ. */
        fun parse(spec: String): Map<String, Set<String>> = spec.split(';').mapNotNull { part ->
            val core = part.substringBefore(':', "").trim()
            val abis = part.substringAfter(':', "").split('|').map { it.trim() }.filter { ABI.matches(it) }.toSet()
            if (CORE.matches(core) && abis.isNotEmpty()) core to abis else null
        }.toMap()

        private val CORE = Regex("[a-z0-9_]+")
        private val ABI = Regex("[a-z0-9-]+")
    }
}

/** Trạng thái một lượt cài module, đã đổi từ mã số của Play sang kiểu của app. */
sealed interface ModuleUpdate {
    data object Pending : ModuleUpdate
    data class Downloading(val bytes: Long, val total: Long) : ModuleUpdate
    data object Installing : ModuleUpdate
    data class NeedsConfirmation(val sessionId: Int) : ModuleUpdate
    data object Installed : ModuleUpdate
    data object Canceled : ModuleUpdate
    data class Failed(val reason: ModuleError) : ModuleUpdate

    val terminal: Boolean get() = this is Installed || this is Canceled || this is Failed
}

/** Nhóm lỗi người chơi xử lý được, mỗi nhóm một câu hướng dẫn trong [CoreManager.moduleErrorText]. */
enum class ModuleError { NETWORK, STORAGE, NO_PLAY_STORE, NOT_FROM_PLAY, BUSY, UNAVAILABLE, OTHER }

/** Lỗi đã có câu lời thường cho người chơi; [CoreManager.failureText] hiện nguyên câu. */
class CoreModuleException(message: String) : java.io.IOException(message)
