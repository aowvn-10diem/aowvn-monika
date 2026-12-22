package vn.aow.monika

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.android.play.core.splitinstall.model.SplitInstallErrorCode
import com.google.android.play.core.splitinstall.model.SplitInstallSessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.runner.CoreManager
import vn.aow.monika.runner.CoreModuleException
import vn.aow.monika.runner.CoreModules
import vn.aow.monika.runner.CoreProgress
import vn.aow.monika.runner.ModuleError
import vn.aow.monika.runner.ModuleSession
import vn.aow.monika.runner.ModuleUpdate
import vn.aow.monika.runner.PlayCoreModules
import vn.aow.monika.runner.SplitInstaller
import java.io.File
import java.io.IOException

/**
 * V212 PR 2b: lõi bản Play là module Play Feature Delivery tải khi cần. CoreManager xin Play cài qua [CoreModules]
 * (ở đây là bản giả, không có Google Play), báo tiến độ, xử lý hộp thoại đồng ý, lỗi lời thường; cài xong tìm `.so`
 * ở nativeLibraryDir như lõi đóng sẵn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class PlayCoreModulesTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @get:Rule val temp = TemporaryFolder()
    private lateinit var libDir: File

    @Before fun setUp() {
        libDir = temp.newFolder("arm64") // máy arm64-v8a
        app.applicationInfo.nativeLibraryDir = libDir.absolutePath
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() { Dispatchers.resetMain() }

    /** Play giả: phát lần lượt [script]; tới [ModuleUpdate.Installed] thì "giải" `.so` vào [extractTo] như Play thật. */
    private inner class FakeModules(
        private val spec: Map<String, Set<String>> = mapOf("mgba" to setOf("arm64-v8a", "armeabi-v7a"), "melondsds" to setOf("arm64-v8a")),
        private val script: List<ModuleUpdate> = listOf(ModuleUpdate.Pending, ModuleUpdate.Installed),
        private val extractTo: File? = libDir,
        private val emulated: List<File> = emptyList(),
    ) : CoreModules {
        val installed = mutableSetOf<String>()
        val requests = mutableListOf<String>()
        val confirms = mutableListOf<Int>()
        var afterInstallCalls = 0

        override fun moduleFor(coreId: String, abi: String) =
            if (abi in spec[coreId].orEmpty()) CoreModules.PREFIX + coreId else null
        override fun installedModules(): Set<String> = installed.toSet()
        override fun install(module: String): Flow<ModuleUpdate> = flow {
            requests += module
            for (update in script) {
                if (update == ModuleUpdate.Installed) {
                    installed += module
                    extractTo?.let { File(it, CoreManager.bundledName(module.removePrefix(CoreModules.PREFIX))).writeBytes(ByteArray(64) { 2 }) }
                }
                emit(update)
            }
        }
        override fun confirm(sessionId: Int) { confirms += sessionId }
        override fun afterInstall() { afterInstallCalls++ }
        override fun emulatedLibDirs() = emulated
    }

    private fun config() = ConfigRepository(app, OkHttpClient())

    @Test fun missingModuleIsInstalledThroughPlayWithProgressAndConfirmation() = runBlocking {
        val modules = FakeModules(script = listOf(
            ModuleUpdate.Pending, ModuleUpdate.Downloading(50, 100), ModuleUpdate.NeedsConfirmation(7),
            ModuleUpdate.NeedsConfirmation(7), ModuleUpdate.Downloading(100, 100), ModuleUpdate.Installing, ModuleUpdate.Installed,
        ))
        val cores = CoreManager(app, config(), modules)
        assertTrue("Có module cho chip này thì coi là chơi được", cores.supports("mgba"))
        assertFalse("Chưa cài module thì chưa sẵn sàng", cores.isReady("mgba"))
        assertNull(cores.installedVersion("mgba"))
        assertEquals("", cores.info("mgba"))

        val steps = mutableListOf<CoreProgress>()
        val so = cores.ensureCore("mgba", onProgress = { steps += it })

        assertEquals(File(libDir, "libmgba_libretro_android.so"), so)
        assertEquals(listOf("playcore_mgba"), modules.requests)
        assertEquals("Hộp thoại đồng ý chỉ mở một lần mỗi lượt", listOf(7), modules.confirms)
        assertEquals(1, modules.afterInstallCalls)
        val stages = steps.map { it.stage }
        assertEquals(listOf("core-play-wait", "core-download", "core-play-confirm", "core-play-confirm", "core-download",
            "core-play-install", "core-cache"), stages)
        assertEquals(50, steps[1].percent)
        assertTrue(steps.all { it.text.isNotBlank() })
        assertEquals("Đang chờ Google Play tải lõi…", steps[0].text)
        assertTrue(cores.isReady("mgba"))
        assertTrue(cores.info("mgba").contains("module Google Play playcore_mgba"))
        assertEquals(config().current.cores.getValue("mgba").version, cores.installedVersion("mgba"))

        // Lần mở sau: module đã cài, không xin Play lần nữa.
        assertEquals(so, cores.ensureCore("mgba"))
        assertEquals(1, modules.requests.size)
    }

    @Test fun installedModuleIsUsedWithoutAskingPlay() = runBlocking {
        val modules = FakeModules().apply { installed += "playcore_mgba" }
        File(libDir, CoreManager.bundledName("mgba")).writeBytes(ByteArray(64) { 1 })
        val cores = CoreManager(app, config(), modules)
        assertEquals(File(libDir, CoreManager.bundledName("mgba")), cores.ensureCore("mgba"))
        assertTrue(modules.requests.isEmpty())
        assertEquals(0, modules.afterInstallCalls)
    }

    @Test fun installedModuleWithoutFileAsksToRestartApp() = runBlocking {
        val modules = FakeModules().apply { installed += "playcore_mgba" }
        val cores = CoreManager(app, config(), modules)
        val error = runCatching { cores.ensureCore("mgba") }.exceptionOrNull()
        assertTrue(error is CoreModuleException)
        assertEquals(CoreManager.MODULE_NOT_READY, cores.failureText(error!!))
        assertTrue(modules.requests.isEmpty())
        assertEquals(1, modules.afterInstallCalls)
    }

    @Test fun playFailuresAndCancelBecomePlainMessages() = runBlocking {
        for (reason in ModuleError.entries) {
            val modules = FakeModules(script = listOf(ModuleUpdate.Pending, ModuleUpdate.Failed(reason)), extractTo = null)
            val cores = CoreManager(app, config(), modules)
            val error = runCatching { cores.ensureCore("mgba") }.exceptionOrNull()
            assertTrue("$reason", error is CoreModuleException)
            assertEquals(CoreManager.moduleErrorText(reason), cores.failureText(error!!))
            assertTrue("Thiếu cách xử lý: $reason", cores.failureText(error).contains("\nHãy"))
        }
        assertTrue(CoreManager.moduleErrorText(ModuleError.NETWORK).contains("mất mạng"))
        assertTrue(CoreManager.moduleErrorText(ModuleError.STORAGE).contains("chỗ trống"))

        val canceled = FakeModules(script = listOf(ModuleUpdate.NeedsConfirmation(3), ModuleUpdate.Canceled), extractTo = null)
        val error = runCatching { CoreManager(app, config(), canceled).ensureCore("mgba") }.exceptionOrNull()
        assertEquals(CoreManager.MODULE_CANCELED, CoreManager(app, config(), canceled).failureText(error!!))
        assertEquals(listOf(3), canceled.confirms)
    }

    /**
     * Người chơi từ chối hộp thoại, mất mạng, hết chỗ… là chuyện thường: chỉ ghi vệt, không lập báo cáo `op-fail`
     * (cùng đường RetroActivity gọi). Lỗi thật của Play (`UNAVAILABLE`, `OTHER`) vẫn báo, kèm mã số của Play.
     */
    @Test fun canceledOrExpectedModuleFailuresLeaveNoOpFailReport() = runBlocking {
        File(app.filesDir, "diag").deleteRecursively()
        Diagnostics.pending.value = null
        Diagnostics.resetOpThrottle()
        Diagnostics.opSender = null
        fun opFails() = Diagnostics.list(app).filter { it.kind == "op-fail" }
        suspend fun openGame(script: List<ModuleUpdate>) {
            val cores = CoreManager(app, config(), FakeModules(script = script, extractTo = null))
            val result = Diagnostics.opSuspend(app, Diagnostics.Op.OPEN_GAME, expected = Diagnostics::isOffline) {
                step("tai-loi:mgba")
                cores.ensureCore("mgba")
            }
            assertTrue(result.exceptionOrNull() is CoreModuleException)
        }
        try {
            openGame(listOf(ModuleUpdate.NeedsConfirmation(3), ModuleUpdate.Canceled))
            assertTrue("Hủy tải lõi không được thành báo cáo", opFails().isEmpty())
            for (reason in ModuleError.entries.filter { it.expected }) {
                openGame(listOf(ModuleUpdate.Pending, ModuleUpdate.Failed(reason, 1)))
                assertTrue("$reason là chuyện thường, không báo", opFails().isEmpty())
            }
            assertEquals(
                listOf(ModuleError.NETWORK, ModuleError.STORAGE, ModuleError.NO_PLAY_STORE, ModuleError.NOT_FROM_PLAY, ModuleError.BUSY),
                ModuleError.entries.filter { it.expected },
            )
            assertTrue(
                "Chuyện thường vẫn để lại vệt",
                vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid()).any { it.contains("play=CANCELED") && it.contains("không báo") },
            )

            openGame(listOf(ModuleUpdate.Failed(ModuleError.OTHER, SplitInstallErrorCode.INTERNAL_ERROR)))
            val other = opFails().single()
            assertTrue(other.detail, other.detail.contains("play=OTHER mã=${SplitInstallErrorCode.INTERNAL_ERROR}"))
            openGame(listOf(ModuleUpdate.Failed(ModuleError.UNAVAILABLE, SplitInstallErrorCode.MODULE_UNAVAILABLE)))
            assertEquals(2, opFails().size)
            assertTrue(opFails().any { it.title.contains("play=UNAVAILABLE mã=${SplitInstallErrorCode.MODULE_UNAVAILABLE}") })
        } finally {
            Diagnostics.resetOpThrottle()
        }
    }

    /** Play giả cho [PlayCoreModules]: ghi thứ tự lời gọi, trả lời đồng bộ theo kịch bản của từng test. */
    private class FakeInstaller(
        private val onStart: FakeInstaller.(onSuccess: (Int) -> Unit, onFailure: (Int) -> Unit) -> Unit,
    ) : SplitInstaller {
        private var listener: ((ModuleSession) -> Unit)? = null
        val states = mutableMapOf<Int, ModuleSession>()
        var sessions = emptyList<ModuleSession>()
        var afterQuery: FakeInstaller.() -> Unit = {}
        val log = mutableListOf<String>()

        fun push(state: ModuleSession) { listener?.invoke(state) }

        override fun installedModules(): Set<String> = emptySet()
        override fun registerListener(listener: (ModuleSession) -> Unit): () -> Unit {
            log += "nghe"
            this.listener = listener
            return { log += "gỡ"; this.listener = null }
        }
        override fun startInstall(module: String, onSuccess: (Int) -> Unit, onFailure: (Int) -> Unit) {
            log += "cài $module"
            onStart(this, onSuccess, onFailure)
        }
        override fun sessionState(id: Int, onResult: (ModuleSession?) -> Unit) {
            log += "hỏi $id"
            onResult(states[id])
            afterQuery(this)
        }
        override fun sessionStates(onResult: (List<ModuleSession>) -> Unit) {
            log += "hỏi tất cả"
            onResult(sessions)
        }
    }

    /** Thu trạng thái tới khi kết thúc (như CoreManager); quá hạn = mất trạng thái, màn chơi sẽ đợi mãi. */
    private fun FakeInstaller.updates(module: String = "playcore_mgba"): List<ModuleUpdate> = runBlocking {
        withTimeout(5_000) {
            PlayCoreModules(app, "mgba:arm64-v8a", this@updates).install(module)
                .transformWhile { emit(it); !it.terminal }.toList()
        }
    }

    @Test fun reopenedGameResumesTheDownloadStillRunning() {
        val play = FakeInstaller { ok, _ -> ok(5) }.apply {
            states[5] = ModuleSession(5, SplitInstallSessionStatus.DOWNLOADING, 40, 100)
            afterQuery = {
                push(ModuleSession(9, SplitInstallSessionStatus.INSTALLED)) // phiên khác: bỏ qua
                push(ModuleSession(5, SplitInstallSessionStatus.INSTALLED))
            }
        }
        assertEquals(listOf(ModuleUpdate.Downloading(40, 100), ModuleUpdate.Installed), play.updates())
        assertEquals("Nghe trước khi xin cài, hỏi trạng thái một lần, gỡ khi xong",
            listOf("nghe", "cài playcore_mgba", "hỏi 5", "gỡ"), play.log)
    }

    @Test fun sessionAlreadyFinishedBeforeListeningIsStillReported() {
        val cases = mapOf(
            ModuleSession(5, SplitInstallSessionStatus.INSTALLED) to ModuleUpdate.Installed,
            ModuleSession(5, SplitInstallSessionStatus.CANCELED) to ModuleUpdate.Canceled,
            ModuleSession(5, SplitInstallSessionStatus.FAILED, error = SplitInstallErrorCode.NETWORK_ERROR) to
                ModuleUpdate.Failed(ModuleError.NETWORK, SplitInstallErrorCode.NETWORK_ERROR),
        )
        for ((state, expected) in cases) {
            val play = FakeInstaller { ok, _ -> ok(5) }.apply { states[5] = state }
            assertEquals(listOf(expected), play.updates())
        }
    }

    @Test fun updatesArrivingBeforeTheSessionIdAreKept() {
        val play = FakeInstaller { ok, _ ->
            push(ModuleSession(5, SplitInstallSessionStatus.DOWNLOADING, 10, 100))
            push(ModuleSession(6, SplitInstallSessionStatus.INSTALLED))
            ok(5)
        }.apply { states[5] = ModuleSession(5, SplitInstallSessionStatus.INSTALLED) }
        assertEquals(listOf(ModuleUpdate.Downloading(10, 100), ModuleUpdate.Installed), play.updates())
    }

    @Test fun busyPlayResumesTheExistingSessionOfThisModule() {
        val play = FakeInstaller { _, fail -> fail(SplitInstallErrorCode.INCOMPATIBLE_WITH_EXISTING_SESSION) }.apply {
            sessions = listOf(
                ModuleSession(3, SplitInstallSessionStatus.DOWNLOADING, modules = listOf("playcore_ppsspp")),
                ModuleSession(4, SplitInstallSessionStatus.FAILED, modules = listOf("playcore_mgba")),
                ModuleSession(8, SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION, modules = listOf("playcore_mgba")),
            )
            states[8] = sessions.last()
            afterQuery = { push(ModuleSession(8, SplitInstallSessionStatus.INSTALLED)) }
        }
        assertEquals(listOf(ModuleUpdate.NeedsConfirmation(8), ModuleUpdate.Installed), play.updates())
        assertEquals(listOf("nghe", "cài playcore_mgba", "hỏi tất cả", "hỏi 8", "gỡ"), play.log)
    }

    @Test fun busyPlayWithoutSessionOfThisModuleFailsWithPlayCode() {
        val busy = FakeInstaller { _, fail -> fail(SplitInstallErrorCode.ACTIVE_SESSIONS_LIMIT_EXCEEDED) }.apply {
            sessions = listOf(ModuleSession(3, SplitInstallSessionStatus.DOWNLOADING, modules = listOf("playcore_ppsspp")))
        }
        assertEquals(listOf(ModuleUpdate.Failed(ModuleError.BUSY, SplitInstallErrorCode.ACTIVE_SESSIONS_LIMIT_EXCEEDED)), busy.updates())

        val other = FakeInstaller { _, fail -> fail(SplitInstallErrorCode.INTERNAL_ERROR) }
        assertEquals(listOf(ModuleUpdate.Failed(ModuleError.OTHER, SplitInstallErrorCode.INTERNAL_ERROR)), other.updates())
        assertEquals("Lỗi khác không đi tìm phiên cũ", listOf("nghe", "cài playcore_mgba", "gỡ"), other.log)
    }

    @Test fun moduleAlreadyPresentNeedsNoSessionQuery() {
        val play = FakeInstaller { ok, _ -> ok(0) }
        assertEquals(listOf(ModuleUpdate.Installed), play.updates())
        assertEquals(listOf("nghe", "cài playcore_mgba", "gỡ"), play.log)
    }

    @Test fun coreWithoutModuleForThisChipIsUnsupported() = runBlocking {
        val arm = temp.newFolder("arm") // máy armeabi-v7a: lõi NDS chỉ có module arm64
        app.applicationInfo.nativeLibraryDir = arm.absolutePath
        val modules = FakeModules()
        val cores = CoreManager(app, config(), modules)
        assertFalse(cores.supports("melondsds"))
        assertTrue(cores.supports("mgba"))
        val error = runCatching { cores.ensureCore("melondsds") }.exceptionOrNull()
        assertEquals(CoreManager.UNSUPPORTED, error?.message)
        assertTrue(modules.requests.isEmpty())
    }

    @Test fun withoutModulesBehavesLikeBundledCores() = runBlocking {
        val modules = FakeModules(spec = emptyMap())
        val cores = CoreManager(app, config(), modules)
        assertFalse(cores.supports("mgba"))
        val error = runCatching { cores.ensureCore("mgba") }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(CoreManager.UNSUPPORTED, cores.failureText(error!!))
        assertTrue(modules.requests.isEmpty())
    }

    @Test fun prefetchNeverStartsAPlayDownload() = runBlocking {
        val modules = FakeModules()
        val cores = CoreManager(app, config(), modules)
        cores.prefetch(listOf("mgba", "melondsds"))
        assertTrue("Không tự tải module ngầm", modules.requests.isEmpty())
        assertTrue(cores.missing(listOf("mgba")).isEmpty())
    }

    @Test fun localTestingFallsBackToSplitCompatLibraries() = runBlocking {
        val splitcompat = temp.newFolder("splitcompat")
        val emulated = File(splitcompat, "65/native-libraries/playcore_mgba/arm64-v8a").apply { mkdirs() }
        val modules = FakeModules(extractTo = emulated, emulated = listOf(splitcompat))
        val so = CoreManager(app, config(), modules).ensureCore("mgba")
        assertEquals(File(emulated, CoreManager.bundledName("mgba")), so)
    }

    @Test fun moduleSpecFromGradleIsParsedStrictly() {
        assertEquals(
            mapOf("mgba" to setOf("arm64-v8a", "armeabi-v7a"), "melondsds" to setOf("arm64-v8a")),
            CoreModules.parse("mgba:arm64-v8a|armeabi-v7a;melondsds:arm64-v8a"),
        )
        assertTrue(CoreModules.parse("").isEmpty())
        assertTrue(CoreModules.parse("../x:arm64-v8a;Mgba:arm64-v8a;ppsspp:;:arm64-v8a;ppsspp").isEmpty())
        val play = PlayCoreModules(app, "mgba:arm64-v8a")
        assertEquals("playcore_mgba", play.moduleFor("mgba", "arm64-v8a"))
        assertNull(play.moduleFor("mgba", "armeabi-v7a"))
        assertNull(play.moduleFor("ppsspp", "arm64-v8a"))
        assertTrue("Không có module thì không chạm tới Play", PlayCoreModules(app, "").installedModules().isEmpty())
        assertEquals("Dựng test không bật cờ module", "", BuildConfig.PLAY_CORE_MODULES)
    }

    @Test fun playStatusesAndErrorsMapToAppStates() {
        fun update(status: Int, error: Int = SplitInstallErrorCode.NO_ERROR) = PlayCoreModules.updateOf(status, 10, 20, error, 9)
        assertEquals(ModuleUpdate.Pending, update(SplitInstallSessionStatus.PENDING))
        assertEquals(ModuleUpdate.Downloading(10, 20), update(SplitInstallSessionStatus.DOWNLOADING))
        assertEquals(ModuleUpdate.Installing, update(SplitInstallSessionStatus.INSTALLING))
        assertEquals(ModuleUpdate.Installed, update(SplitInstallSessionStatus.INSTALLED))
        assertEquals(ModuleUpdate.NeedsConfirmation(9), update(SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION))
        assertEquals(ModuleUpdate.Canceled, update(SplitInstallSessionStatus.CANCELED))
        assertEquals(
            ModuleUpdate.Failed(ModuleError.NETWORK, SplitInstallErrorCode.NETWORK_ERROR),
            update(SplitInstallSessionStatus.FAILED, SplitInstallErrorCode.NETWORK_ERROR),
        )
        assertEquals(ModuleError.STORAGE, PlayCoreModules.errorOf(SplitInstallErrorCode.INSUFFICIENT_STORAGE))
        assertEquals(ModuleError.NO_PLAY_STORE, PlayCoreModules.errorOf(SplitInstallErrorCode.PLAY_STORE_NOT_FOUND))
        assertEquals(ModuleError.NOT_FROM_PLAY, PlayCoreModules.errorOf(SplitInstallErrorCode.APP_NOT_OWNED))
        assertEquals(ModuleError.BUSY, PlayCoreModules.errorOf(SplitInstallErrorCode.ACTIVE_SESSIONS_LIMIT_EXCEEDED))
        assertEquals(ModuleError.UNAVAILABLE, PlayCoreModules.errorOf(SplitInstallErrorCode.MODULE_UNAVAILABLE))
        assertEquals(ModuleError.OTHER, PlayCoreModules.errorOf(SplitInstallErrorCode.INTERNAL_ERROR))
        assertTrue(listOf(ModuleUpdate.Installed, ModuleUpdate.Canceled, ModuleUpdate.Failed(ModuleError.OTHER)).all { it.terminal })
        assertFalse(ModuleUpdate.Pending.terminal)
    }
}
