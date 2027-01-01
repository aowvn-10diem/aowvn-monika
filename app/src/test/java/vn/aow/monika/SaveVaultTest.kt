package vn.aow.monika

import android.app.ActivityManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.library.GameSaveGate
import vn.aow.monika.library.SaveImportFailedException
import vn.aow.monika.library.SaveTransferException
import vn.aow.monika.library.SaveVault
import vn.aow.monika.library.SaveVaultFlow
import vn.aow.monika.library.WebSaveStore
import vn.aow.monika.ui.TestApp
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class SaveVaultTest {
    private val c get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val java get() = File(c.cacheDir, "j2me-data")
    private val zip get() = File(c.cacheDir, "v.zip")

    /** WebView thay bằng kho trong bộ nhớ; phần JS thật kiểm bằng scripts/test-webstore.js. */
    private class FakeWeb(var data: String = "", var broken: Boolean = false) : WebSaveStore {
        override suspend fun dump(target: File) {
            if (broken) throw IOException("hỏng")
            target.writeText(data)
        }
        override suspend fun restore(source: File) {
            if (broken) throw IOException("hỏng")
            data = source.readText()
        }
    }

    private fun own(path: String) = File(c.filesDir, path)
    private fun put(file: File, text: String) { file.parentFile!!.mkdirs(); file.writeText(text) }
    private fun export(web: WebSaveStore, javaData: File? = java) =
        runBlocking { SaveVaultFlow.export(c, Uri.fromFile(zip), javaData, web) }
    private fun import(web: WebSaveStore, src: File = zip, javaData: File? = java) =
        runBlocking { SaveVaultFlow.import(c, Uri.fromFile(src), javaData, web) }
    private fun entries(file: File) = ZipFile(file).use { z -> z.entries().asSequence().map { it.name }.toSet() }
    private fun zipOf(vararg files: Pair<String, String>): File = File(c.cacheDir, "in.zip").also { out ->
        ZipOutputStream(out.outputStream()).use { z ->
            files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
        }
    }

    @Before fun clean() {
        listOf("saves", "states", "azahar", "renpy-games", "save-backups").forEach { own(it).deleteRecursively() }
        java.deleteRecursively()
        zip.delete()
    }

    @After fun cleanUp() = clean()

    @Test fun exportThenImportRestoresEveryKindOfSave() {
        put(own("saves/a.srm"), "hello")
        put(own("azahar/states/b.cst"), "xy")
        put(own("renpy-games/1f/saves/1-1-LT1.save"), "renpy")
        put(own("renpy-games/1f/cache/không-lấy"), "cache")
        put(File(java, "Bounce/record.rsh"), "header")
        put(File(java, "Bounce/record.1.rsr"), "one")
        val web = FakeWeb("""{"t":"ls","k":"RPG File1","v":"x"}""")

        val exported = export(web)
        assertEquals(emptyList<String>(), exported.missing)
        assertEquals(
            setOf("saves/a.srm", "azahar/states/b.cst", "renpy-games/1f/saves/1-1-LT1.save",
                "j2me/Bounce/record.rsh", "j2me/Bounce/record.1.rsr", SaveVault.WEB_ENTRY),
            entries(zip),
        )

        listOf("saves", "azahar", "renpy-games").forEach { own(it).deleteRecursively() }
        java.deleteRecursively()
        web.data = ""
        val imported = import(web)
        assertEquals(6, imported.files)
        assertEquals(emptyList<String>(), imported.missing)
        assertEquals("hello", own("saves/a.srm").readText())
        assertEquals("xy", own("azahar/states/b.cst").readText())
        assertEquals("renpy", own("renpy-games/1f/saves/1-1-LT1.save").readText())
        assertEquals("header", File(java, "Bounce/record.rsh").readText())
        assertEquals("one", File(java, "Bounce/record.1.rsr").readText())
        assertEquals("""{"t":"ls","k":"RPG File1","v":"x"}""", web.data)
    }

    @Test fun importBacksUpCurrentSavesFirstAndDropsStaleJavaRecords() {
        put(own("saves/a.srm"), "cũ")
        put(File(java, "Bounce/record.rsh"), "header-new")
        put(File(java, "Bounce/record.1.rsr"), "one-new")
        val web = FakeWeb("web-old")
        export(web)

        put(own("saves/a.srm"), "đang chơi")
        put(File(java, "Bounce/record.2.rsr"), "thừa")
        put(File(java, "Bounce/other.1.rsr"), "kho khác")
        web.data = "web-đang-chơi"
        val result = import(web)

        assertEquals("cũ", own("saves/a.srm").readText())
        assertFalse(File(java, "Bounce/record.2.rsr").exists())
        assertTrue(File(java, "Bounce/other.1.rsr").exists())
        assertEquals("web-old", web.data)
        ZipFile(result.backup).use { z ->
            fun text(name: String) = z.getInputStream(z.getEntry(name)).readBytes().decodeToString()
            assertEquals("đang chơi", text("saves/a.srm"))
            assertEquals("thừa", text("j2me/Bounce/record.2.rsr"))
            assertEquals("web-đang-chơi", text(SaveVault.WEB_ENTRY))
        }
    }

    @Test fun oldZipStillImportsAndTraversalIsBlocked() {
        val old = zipOf("saves/a.srm" to "hello", "saves/../../evil.txt" to "x", "j2me/../evil.rsh" to "x",
            "renpy-games/../evil/saves/x" to "x", "config.json" to "x")
        assertEquals(1, import(FakeWeb(), old).files)
        assertEquals("hello", own("saves/a.srm").readText())
        assertFalse(File(c.filesDir.parentFile, "evil.txt").exists())
        assertFalse(File(c.cacheDir, "evil.rsh").exists())
    }

    @Test fun brokenWebStoreIsReportedAndDoesNotLoseTheRest() {
        put(own("saves/a.srm"), "hello")
        val web = FakeWeb("web", broken = true)
        assertEquals(listOf(SaveVaultFlow.WEB_LABEL), export(web).missing)
        assertEquals(setOf("saves/a.srm"), entries(zip))

        // Tệp nhập có dữ liệu web nhưng không sao lưu được bản đang có → không ghi đè web, vẫn nhập phần còn lại.
        val result = import(web, zipOf("saves/a.srm" to "mới", SaveVault.WEB_ENTRY to "khác"))
        assertEquals(listOf(SaveVaultFlow.WEB_LABEL), result.missing)
        assertEquals("web", web.data)
        assertEquals("mới", own("saves/a.srm").readText())
    }

    @Test fun unreadableJavaFolderIsReported() {
        assertEquals(listOf(SaveVaultFlow.JAVA_LABEL), export(FakeWeb(), javaData = null).missing)
        val result = import(FakeWeb(), zipOf("j2me/Bounce/record.rsh" to "h"), javaData = null)
        assertEquals(listOf(SaveVaultFlow.JAVA_LABEL), result.missing)
        assertEquals(0, result.files)
    }

    @Test fun nothingChangesWhenBackupFailsOrFileHasNoSave() {
        put(own("saves/a.srm"), "giữ")
        assertThrows(IOException::class.java) { import(FakeWeb(), zipOf("lạ.txt" to "x")) }
        put(own("save-backups"), "không phải thư mục")
        assertThrows(IOException::class.java) { import(FakeWeb(), zipOf("saves/a.srm" to "mới")) }
        assertEquals("giữ", own("saves/a.srm").readText())
    }

    @Test fun failureAfterBackupStillHandsBackTheOldSaves() {
        put(own("saves/a.srm"), "cũ")
        put(own("states"), "không phải thư mục") // ghi theo thứ tự tên: saves/ đã ghi đè rồi states/ mới lỗi
        val failed = assertThrows(SaveImportFailedException::class.java) {
            import(FakeWeb(), zipOf("states/b.state" to "s", "saves/a.srm" to "mới"))
        }
        assertEquals("mới", own("saves/a.srm").readText())
        ZipFile(failed.backup).use { z -> assertEquals("cũ", z.getInputStream(z.getEntry("saves/a.srm")).readBytes().decodeToString()) }
        own("states").delete()
    }

    @Test fun javaSavesAreNotOverwrittenWhileTheJavaGameRuns() {
        val manager = c.getSystemService(ActivityManager::class.java)
        shadowOf(manager).setProcesses(listOf(ActivityManager.RunningAppProcessInfo().apply { processName = c.packageName + ":midlet" }))
        assertThrows(SaveTransferException::class.java) { import(FakeWeb(), zipOf("j2me/Bounce/record.rsh" to "h")) }
        assertFalse(File(java, "Bounce/record.rsh").exists())
    }

    /** Game còn mở ở nền ghi save trong bộ nhớ ra lúc thoát: nhập lúc đó là mất save vừa nhập. */
    @Test fun importIsRefusedWhileAGameIsOpenAndChangesNothing() {
        put(own("saves/a.srm"), "đang chơi")
        val src = zipOf("saves/a.srm" to "nhập vào")
        GameSaveGate.acquire(c.filesDir).use {
            val e = assertThrows(SaveTransferException::class.java) { import(FakeWeb(), src) }
            assertTrue(e.message!!, e.message!!.contains("thoát"))
        }
        assertEquals("đang chơi", own("saves/a.srm").readText())
        assertTrue(own("save-backups").listFiles().orEmpty().isEmpty())

        assertEquals(1, import(FakeWeb(), src).files)
        assertEquals("nhập vào", own("saves/a.srm").readText())
        assertEquals("không để lại tệp tạm", listOf("a.srm"), own("saves").list()!!.toList())
    }

    /** Rời màn Cài đặt lúc đang ghi save game web: vẫn ghi trọn, không để nửa cũ nửa mới. */
    @Test fun leavingTheScreenDoesNotStopARestoreHalfway() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var finished = false
        val web = object : WebSaveStore {
            override suspend fun dump(target: File) = target.writeText("cũ")
            override suspend fun restore(source: File) {
                started.complete(Unit)
                resume.await()
                finished = true
            }
        }
        val src = zipOf(SaveVault.WEB_ENTRY to "mới")
        val job = launch { SaveVaultFlow.import(c, Uri.fromFile(src), java, web) }
        started.await()
        job.cancel()
        resume.complete(Unit)
        job.join()
        assertTrue(finished)
    }
}
