package vn.aow.monika.runner

import android.content.Context
import com.google.android.play.core.splitcompat.SplitCompat
import com.google.android.play.core.splitinstall.SplitInstallException
import com.google.android.play.core.splitinstall.SplitInstallManager
import com.google.android.play.core.splitinstall.SplitInstallManagerFactory
import com.google.android.play.core.splitinstall.SplitInstallRequest
import com.google.android.play.core.splitinstall.SplitInstallSessionState
import com.google.android.play.core.splitinstall.SplitInstallStateUpdatedListener
import com.google.android.play.core.splitinstall.model.SplitInstallErrorCode
import com.google.android.play.core.splitinstall.model.SplitInstallSessionStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import vn.aow.monika.BuildConfig
import java.io.File

/**
 * V212 PR 2b: [CoreModules] bằng Play Feature Delivery (SplitInstallManager). Play tải và cài module; app chỉ xin
 * cài, nghe trạng thái, mở hộp thoại đồng ý khi Play đòi. Danh sách lõi có module lấy từ
 * `BuildConfig.PLAY_CORE_MODULES` (Gradle sinh từ engines/play-cores.lock.json khi có `-Pmonika.playModules=true`);
 * rỗng thì không có module nào và không bao giờ tạo SplitInstallManager.
 *
 * Luồng xin cài tham khảo Lemuroid (GPLv3, lemuroid-app-ext-play CoreUpdaterImpl); mã ở đây viết lại, nghe theo
 * đúng phiên cài từ trước khi gửi yêu cầu để không lỡ trạng thái đến sớm.
 */
class PlayCoreModules(
    private val context: Context,
    spec: String = BuildConfig.PLAY_CORE_MODULES,
) : CoreModules {
    private val cores = CoreModules.parse(spec)
    private val manager: SplitInstallManager by lazy { SplitInstallManagerFactory.create(context.applicationContext) }

    override fun moduleFor(coreId: String, abi: String): String? =
        if (abi in cores[coreId].orEmpty()) CoreModules.PREFIX + coreId else null

    override fun installedModules(): Set<String> = if (cores.isEmpty()) emptySet() else manager.installedModules

    override fun install(module: String): Flow<ModuleUpdate> = callbackFlow {
        val lock = Any()
        var session = NO_SESSION
        val early = ArrayList<SplitInstallSessionState>()
        val listener = SplitInstallStateUpdatedListener { state ->
            val mine = synchronized(lock) {
                if (session == NO_SESSION) { early += state; false } else state.sessionId() == session
            }
            if (mine) trySend(updateOf(state.status(), state.bytesDownloaded(), state.totalBytesToDownload(), state.errorCode(), state.sessionId()))
        }
        manager.registerListener(listener)
        manager.startInstall(SplitInstallRequest.newBuilder().addModule(module).build())
            .addOnSuccessListener { id ->
                val pending = synchronized(lock) { session = id; early.filter { it.sessionId() == id }.also { early.clear() } }
                // Play trả phiên 0 khi module đã có sẵn: không có trạng thái nào gửi về nữa.
                if (id == 0) trySend(ModuleUpdate.Installed)
                for (state in pending) trySend(updateOf(state.status(), state.bytesDownloaded(), state.totalBytesToDownload(), state.errorCode(), state.sessionId()))
            }
            .addOnFailureListener { error ->
                val code = (error as? SplitInstallException)?.errorCode ?: SplitInstallErrorCode.INTERNAL_ERROR
                trySend(ModuleUpdate.Failed(errorOf(code)))
            }
        awaitClose { manager.unregisterListener(listener) }
    }

    override fun confirm(sessionId: Int) {
        context.startActivity(CoreModuleConfirmActivity.intent(context, sessionId))
    }

    override fun afterInstall() {
        SplitCompat.install(context)
    }

    override fun emulatedLibDirs(): List<File> = listOf(File(context.filesDir, "splitcompat"))

    companion object {
        private const val NO_SESSION = -1

        /** Đổi trạng thái của Play sang [ModuleUpdate]; tách riêng để test bằng hằng số của thư viện. */
        fun updateOf(status: Int, bytes: Long, total: Long, error: Int, sessionId: Int): ModuleUpdate = when (status) {
            SplitInstallSessionStatus.DOWNLOADING, SplitInstallSessionStatus.DOWNLOADED -> ModuleUpdate.Downloading(bytes, total)
            SplitInstallSessionStatus.INSTALLING -> ModuleUpdate.Installing
            SplitInstallSessionStatus.INSTALLED -> ModuleUpdate.Installed
            SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION -> ModuleUpdate.NeedsConfirmation(sessionId)
            SplitInstallSessionStatus.CANCELED -> ModuleUpdate.Canceled
            SplitInstallSessionStatus.FAILED -> ModuleUpdate.Failed(errorOf(error))
            else -> ModuleUpdate.Pending // PENDING, CANCELING, UNKNOWN: còn chờ
        }

        /** Gom mã lỗi của Play thành nhóm có câu hướng dẫn cho người chơi. */
        fun errorOf(code: Int): ModuleError = when (code) {
            SplitInstallErrorCode.NETWORK_ERROR -> ModuleError.NETWORK
            SplitInstallErrorCode.INSUFFICIENT_STORAGE -> ModuleError.STORAGE
            SplitInstallErrorCode.PLAY_STORE_NOT_FOUND, SplitInstallErrorCode.API_NOT_AVAILABLE -> ModuleError.NO_PLAY_STORE
            SplitInstallErrorCode.APP_NOT_OWNED -> ModuleError.NOT_FROM_PLAY
            SplitInstallErrorCode.ACTIVE_SESSIONS_LIMIT_EXCEEDED, SplitInstallErrorCode.INCOMPATIBLE_WITH_EXISTING_SESSION -> ModuleError.BUSY
            SplitInstallErrorCode.MODULE_UNAVAILABLE, SplitInstallErrorCode.INVALID_REQUEST -> ModuleError.UNAVAILABLE
            else -> ModuleError.OTHER
        }
    }
}
