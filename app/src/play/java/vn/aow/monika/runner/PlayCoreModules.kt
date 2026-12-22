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
 * đúng phiên cài từ trước khi gửi yêu cầu để không lỡ trạng thái đến sớm, hỏi trạng thái hiện tại của phiên một lần
 * và nối lại phiên đang dở của cùng module khi Play báo trùng phiên.
 */
class PlayCoreModules(
    private val context: Context,
    spec: String = BuildConfig.PLAY_CORE_MODULES,
    private val installer: SplitInstaller = PlaySplitInstaller(context),
) : CoreModules {
    private val cores = CoreModules.parse(spec)

    override fun moduleFor(coreId: String, abi: String): String? =
        if (abi in cores[coreId].orEmpty()) CoreModules.PREFIX + coreId else null

    override fun installedModules(): Set<String> = if (cores.isEmpty()) emptySet() else installer.installedModules()

    override fun install(module: String): Flow<ModuleUpdate> = callbackFlow {
        val lock = Any()
        var session = NO_SESSION
        val early = ArrayList<ModuleSession>()
        fun report(state: ModuleSession) {
            trySend(updateOf(state.status, state.bytes, state.total, state.error, state.id))
        }
        // Nghe trước khi xin cài hay hỏi trạng thái để không lỡ trạng thái đến sớm.
        val stop = installer.registerListener { state ->
            val mine = synchronized(lock) {
                if (session == NO_SESSION) { early += state; false } else state.id == session
            }
            if (mine) report(state)
        }
        fun follow(id: Int) {
            val pending = synchronized(lock) { session = id; early.filter { it.id == id }.also { early.clear() } }
            // Play trả phiên 0 khi module đã có sẵn: không có trạng thái nào gửi về nữa.
            if (id == 0) { trySend(ModuleUpdate.Installed); return }
            pending.forEach(::report)
            // Hỏi trạng thái hiện tại một lần: lượt tải dở từ lần mở trước, hoặc phiên đã xong/hủy/lỗi trước khi
            // bộ nghe kịp nhận, sẽ không còn thay đổi nào gửi về nữa.
            installer.sessionState(id) { state -> if (state != null) report(state) }
        }
        fun fail(code: Int) {
            trySend(ModuleUpdate.Failed(errorOf(code), code))
        }
        installer.startInstall(
            module,
            onSuccess = ::follow,
            onFailure = { code ->
                if (code == SplitInstallErrorCode.INCOMPATIBLE_WITH_EXISTING_SESSION ||
                    code == SplitInstallErrorCode.ACTIVE_SESSIONS_LIMIT_EXCEEDED
                ) {
                    // Thoát giữa chừng rồi mở lại game: phiên cũ của chính module này còn chạy, nghe tiếp phiên đó.
                    installer.sessionStates { states ->
                        val existing = states.firstOrNull { module in it.modules && it.status !in GONE }
                        if (existing != null) follow(existing.id) else fail(code)
                    }
                } else {
                    fail(code)
                }
            },
        )
        awaitClose { stop() }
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

        /** Phiên đã kết thúc không thành công: không nối lại được, phải xin cài mới. */
        private val GONE = setOf(SplitInstallSessionStatus.FAILED, SplitInstallSessionStatus.CANCELED)

        /** Đổi trạng thái của Play sang [ModuleUpdate]; tách riêng để test bằng hằng số của thư viện. */
        fun updateOf(status: Int, bytes: Long, total: Long, error: Int, sessionId: Int): ModuleUpdate = when (status) {
            SplitInstallSessionStatus.DOWNLOADING, SplitInstallSessionStatus.DOWNLOADED -> ModuleUpdate.Downloading(bytes, total)
            SplitInstallSessionStatus.INSTALLING -> ModuleUpdate.Installing
            SplitInstallSessionStatus.INSTALLED -> ModuleUpdate.Installed
            SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION -> ModuleUpdate.NeedsConfirmation(sessionId)
            SplitInstallSessionStatus.CANCELED -> ModuleUpdate.Canceled
            SplitInstallSessionStatus.FAILED -> ModuleUpdate.Failed(errorOf(error), error)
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

/** Một phiên cài module, chép từ `SplitInstallSessionState` của Play (trạng thái và mã lỗi giữ nguyên số của Play). */
data class ModuleSession(
    val id: Int,
    val status: Int,
    val bytes: Long = 0,
    val total: Long = 0,
    val error: Int = SplitInstallErrorCode.NO_ERROR,
    val modules: List<String> = emptyList(),
)

/** Phần SplitInstallManager mà [PlayCoreModules] dùng; tách ra để test bằng bản giả (không cần Google Play). */
interface SplitInstaller {
    fun installedModules(): Set<String>

    /** Đăng ký nghe mọi phiên; trả hàm gỡ bộ nghe. */
    fun registerListener(listener: (ModuleSession) -> Unit): () -> Unit

    /** Xin cài [module]: [onSuccess] nhận số phiên, [onFailure] nhận mã `SplitInstallErrorCode`. */
    fun startInstall(module: String, onSuccess: (Int) -> Unit, onFailure: (Int) -> Unit)

    /** Trạng thái hiện tại của phiên [id]; null khi Play không đọc được. */
    fun sessionState(id: Int, onResult: (ModuleSession?) -> Unit)

    /** Mọi phiên Play đang giữ cho app; rỗng khi Play không đọc được. */
    fun sessionStates(onResult: (List<ModuleSession>) -> Unit)
}

/** [SplitInstaller] thật. Chỉ tạo SplitInstallManager khi có lời gọi đầu tiên. */
internal class PlaySplitInstaller(private val context: Context) : SplitInstaller {
    private val manager: SplitInstallManager by lazy { SplitInstallManagerFactory.create(context.applicationContext) }

    override fun installedModules(): Set<String> = manager.installedModules

    override fun registerListener(listener: (ModuleSession) -> Unit): () -> Unit {
        val play = SplitInstallStateUpdatedListener { state -> listener(state.toSession()) }
        manager.registerListener(play)
        return { manager.unregisterListener(play) }
    }

    override fun startInstall(module: String, onSuccess: (Int) -> Unit, onFailure: (Int) -> Unit) {
        manager.startInstall(SplitInstallRequest.newBuilder().addModule(module).build())
            .addOnSuccessListener { id -> onSuccess(id) }
            .addOnFailureListener { error -> onFailure((error as? SplitInstallException)?.errorCode ?: SplitInstallErrorCode.INTERNAL_ERROR) }
    }

    override fun sessionState(id: Int, onResult: (ModuleSession?) -> Unit) {
        manager.getSessionState(id)
            .addOnSuccessListener { state -> onResult(state.toSession()) }
            .addOnFailureListener { onResult(null) } // phiên không còn: bộ nghe và lượt cài sau sẽ báo
    }

    override fun sessionStates(onResult: (List<ModuleSession>) -> Unit) {
        manager.sessionStates
            .addOnSuccessListener { states -> onResult(states.map { it.toSession() }) }
            .addOnFailureListener { onResult(emptyList()) } // không đọc được thì coi như không có phiên để nối lại
    }

    private fun SplitInstallSessionState.toSession() = ModuleSession(
        sessionId(), status(), bytesDownloaded(), totalBytesToDownload(), errorCode(), moduleNames().orEmpty(),
    )
}
