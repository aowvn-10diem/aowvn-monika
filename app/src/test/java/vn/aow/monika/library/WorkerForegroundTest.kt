package vn.aow.monika.library

import android.app.Application
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.test.core.app.ApplicationProvider
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Bản GitHub giữ nguyên: nhập game và tải lõi vẫn chạy bằng dịch vụ nền dataSync. */
@RunWith(RobolectricTestRunner::class)
@Config(application = vn.aow.monika.ui.TestApp::class, sdk = [34])
class WorkerForegroundTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val foreground = mutableListOf<ForegroundInfo>()

    private val updater = ForegroundUpdater { _: Context, _: UUID, info: ForegroundInfo ->
        foreground.add(info)
        CallbackToFutureAdapter.getFuture<Void> { it.set(null); "foreground" }
    }

    @After fun cleanUp() {
        File(GameStorage.games(context), "Nen Truoc").deleteRecursively()
    }

    @Test fun importWorkerRunsAsDataSyncForegroundService() = runBlocking {
        val zip = File(tmp.newFolder(), "Nen Truoc.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("game.gba")); it.write(ByteArray(64)); it.closeEntry() }

        val result = TestListenableWorkerBuilder<ImportWorker>(context)
            .setInputData(workDataOf("file" to zip.absolutePath))
            .setForegroundUpdater(updater)
            .build().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(File(GameStorage.games(context), "Nen Truoc/game.gba").isFile)
        assertEquals(listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC), foreground.map { it.foregroundServiceType })
    }

    @Test fun corePrefetchForegroundInfoIsDataSync() = runBlocking {
        val info = TestListenableWorkerBuilder<CorePrefetchWorker>(context).build().getForegroundInfo()

        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
    }
}
