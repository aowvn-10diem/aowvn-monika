package vn.aow.monika.patch

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp
import java.io.File
import java.util.zip.CRC32

/** G1: quét thư mục `file://` (Thư viện của app), lọc theo kích thước, cache, rồi khớp manifest. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class RomIndexScanTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private val wanted = ByteArray(4096) { (it * 13).toByte() }
    private val manifest = PatchManifest(1, "aow-x", "X", "snes", PatchFormat.BPS, "patch.bps", "0".repeat(64), "1", "X.sfc",
        listOf(RomSource("%08x".format(CRC32().also { it.update(wanted) }.value), null, 4096)))

    @Test fun scansFolderFiltersAndMatches() = runBlocking {
        val root = tmp.newFolder("roms")
        File(root, "sub").mkdirs()
        File(root, "sub/game.sfc").writeBytes(wanted)
        File(root, "khac.bin").writeBytes(ByteArray(100))
        File(root, ".an.sfc").writeBytes(wanted)

        val progress = mutableListOf<Int>()
        val roms = RomIndex.scan(app, listOf(Uri.fromFile(root)), { progress += it }, PatchMatcher.accepts(manifest))
        assertEquals(listOf("game.sfc"), roms.map { it.name })
        assertEquals(100, progress.last())
        val found = PatchMatcher.match(manifest, roms) as MatchResult.Found
        assertTrue(found.rom.uri.endsWith("/sub/game.sfc"))

        // Lần 2 lấy từ cache, kết quả như cũ.
        assertEquals(roms, RomIndex.scan(app, listOf(Uri.fromFile(root)), accept = PatchMatcher.accepts(manifest)))
    }

    /** Tệp không có quyền đọc (file://): bỏ qua tệp đó, các tệp khác vẫn được băm và khớp. */
    @Test fun unreadableFileIsSkipped() = runBlocking {
        val root = tmp.newFolder("roms")
        val lockedFile = File(root, "a-khoa.sfc").apply { writeBytes(wanted); setReadable(false, false) }
        File(root, "b-game.sfc").writeBytes(wanted)
        // Chạy bằng root thì quyền tệp không có tác dụng; CI không chạy bằng root.
        assumeFalse("đang chạy bằng root", lockedFile.canRead())

        val roms = RomIndex.scan(app, listOf(Uri.fromFile(root)), accept = PatchMatcher.accepts(manifest))
        assertEquals(listOf("b-game.sfc"), roms.map { it.name })
        assertTrue(PatchMatcher.match(manifest, roms) is MatchResult.Found)
    }

    /** Tài liệu SAF bị thu hồi quyền (ContentResolver ném SecurityException): bỏ qua, không làm hỏng lượt quét. */
    @Test fun safDocumentWithoutPermissionIsSkipped() = runBlocking {
        Robolectric.buildContentProvider(NoPermissionProvider::class.java).create(NoPermissionProvider.AUTHORITY)
        NoPermissionProvider.opened = 0
        val locked = DocumentsContract.buildDocumentUri(NoPermissionProvider.AUTHORITY, "khoa.sfc")
        val root = tmp.newFolder("roms")
        File(root, "game.sfc").writeBytes(wanted)

        val roms = RomIndex.scan(app, listOf(locked, Uri.fromFile(root)), accept = PatchMatcher.accepts(manifest))
        assertTrue("tài liệu SAF phải được thử mở", NoPermissionProvider.opened >= 1)
        assertEquals(listOf("game.sfc"), roms.map { it.name })
        assertTrue(PatchMatcher.match(manifest, roms) is MatchResult.Found)
    }
}

/** Nhà cung cấp tài liệu giả: liệt kê được tệp nhưng mở ra thì ném SecurityException. */
class NoPermissionProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val cols: Array<String> = projection?.let { arrayOf(*it) } ?: COLUMNS
        return MatrixCursor(cols).apply {
            addRow(cols.map { col ->
                when (col) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> "khoa.sfc"
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME -> "khoa.sfc"
                    DocumentsContract.Document.COLUMN_MIME_TYPE -> "application/octet-stream"
                    DocumentsContract.Document.COLUMN_SIZE -> 4096L
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED -> 1L
                    else -> null
                }
            }.toTypedArray())
        }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        opened++
        throw SecurityException("Quyền truy cập đã bị thu hồi")
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "vn.aow.monika.test.khongquyen"
        @Volatile var opened = 0
        private val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }
}
