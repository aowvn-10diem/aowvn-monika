package vn.aow.monika

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.test.core.app.ApplicationProvider
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.library.CorePrefetchWorker
import vn.aow.monika.library.GameStorage
import vn.aow.monika.library.ImportWorker
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Bản Play không khai dịch vụ nền dataSync: worker không được vào chế độ nền trước nhưng vẫn làm xong việc. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PlayWorkerForegroundTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val foreground = mutableListOf<ForegroundInfo>()

    private val updater = ForegroundUpdater { _: Context, _: UUID, info: ForegroundInfo ->
        foreground.add(info)
        CallbackToFutureAdapter.getFuture<Void> { it.set(null); "foreground" }
    }

    @Before fun setUp() = AppGraph.init(context)

    @Test fun importWorkerFinishesWithoutForegroundServiceOrLeftoverNotification() = runBlocking {
        val zip = File(tmp.newFolder(), "Play Nen Truoc.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("game.gba")); it.write(ByteArray(64)); it.closeEntry() }

        val result = TestListenableWorkerBuilder<ImportWorker>(context)
            .setInputData(workDataOf("file" to zip.absolutePath))
            .setForegroundUpdater(updater)
            .build().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(File(GameStorage.games(context), "Play Nen Truoc/game.gba").isFile)
        assertEquals(emptyList<ForegroundInfo>(), foreground)
        assertEquals(null, shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(4201))
    }

    @Test fun corePrefetchWorkerNeverAsksForForeground() = runBlocking {
        val result = TestListenableWorkerBuilder<CorePrefetchWorker>(context).setForegroundUpdater(updater).build().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(emptyList<ForegroundInfo>(), foreground)
    }
}
