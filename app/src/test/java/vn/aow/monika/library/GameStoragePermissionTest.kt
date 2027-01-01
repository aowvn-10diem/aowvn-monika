package vn.aow.monika.library

import android.Manifest
import android.app.Application
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.ui.screens.needsStorageWriteAsk
import java.io.File

/**
 * V212 (Android 8–10 bản GitHub): game thêm lúc chưa có quyền ghi nằm ở thư mục riêng của app; cấp quyền xong
 * kho đổi sang Tải xuống/AowVN Monika nhưng game cũ vẫn phải còn trong Thư viện và vẫn xóa được.
 * "Chưa có quyền" giả bằng thư mục công khai chỉ đọc (đúng điều GameStorage kiểm: ghi được hay không).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = vn.aow.monika.ui.TestApp::class, sdk = [29])
class GameStoragePermissionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val publicRoot get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), GameStorage.FOLDER)

    private fun clean() {
        publicRoot.setWritable(true)
        listOfNotNull(publicRoot, context.getExternalFilesDir(GameStorage.FOLDER), File(context.filesDir, GameStorage.FOLDER))
            .forEach { File(it, "Game").deleteRecursively() }
    }

    @Before fun setup() = clean()
    @After fun tearDown() = clean()

    @Test fun gameAddedBeforeWritePermissionStaysInLibraryAfterGrant() {
        // Chưa có quyền: Tải xuống/AowVN Monika không ghi được → kho là thư mục riêng.
        publicRoot.mkdirs()
        publicRoot.setWritable(false)
        assumeFalse("chạy bằng root thì thư mục chỉ đọc vẫn ghi được, không giả được", publicRoot.canWrite())
        assertFalse(GameStorage.isPublic(context))

        val src = File(tmp.newFolder(), "Truoc Khi Cap Quyen.gba").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val added = Importer.importFile(context, src, deleteSource = false, passwords = emptyList()).dir
        val privateGames = GameStorage.games(context).canonicalFile
        assertEquals(privateGames, added.canonicalFile.parentFile)

        // Cấp quyền: kho đổi sang thư mục công khai.
        publicRoot.setWritable(true)
        assertTrue(GameStorage.isPublic(context))
        assertTrue(GameStorage.games(context).canonicalFile != privateGames)
        assertEquals(listOf(GameStorage.games(context).canonicalFile, privateGames), GameStorage.gameDirs(context).map { it.canonicalFile })

        val library = GameLibrary(context, AppGraph.config)
        val game = library.list().firstOrNull { it.name == "Truoc Khi Cap Quyen" }
        assertTrue("game thêm lúc chưa có quyền vẫn còn trong Thư viện", game != null)
        assertFalse(game!!.external)

        // Vẫn là game trong kho Monika: xóa được (sao lưu trước), không bị coi là thư mục lạ.
        val out = library.deleteWithBackup(game) { GameFolderBackup(file = null, complete = true, notes = emptyList()) }
        assertTrue(out.message, out.deleted)
        assertFalse(added.exists())
    }

    @Test fun onlyAndroid10AndOlderWithoutWritePermissionIsAsked() {
        val app = shadowOf(context)
        app.denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertTrue(needsStorageWriteAsk(context, sdk = 28))
        assertTrue(needsStorageWriteAsk(context, sdk = 29))
        assertFalse("Android 11 trở lên không dùng quyền này", needsStorageWriteAsk(context, sdk = 30))
        app.grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertFalse(needsStorageWriteAsk(context, sdk = 29))
    }
}
