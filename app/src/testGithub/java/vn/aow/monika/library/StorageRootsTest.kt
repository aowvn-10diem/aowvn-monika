package vn.aow.monika.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class StorageRootsTest {
    @Test fun `goc the nho suy ra tu thu muc rieng cua app`() {
        assertEquals(File("/storage/AB12-CD34"), DeviceScanner.volumeRoot(File("/storage/AB12-CD34/Android/data/com.aow.monika/files")))
        assertNull(DeviceScanner.volumeRoot(File("/khong/dung/kieu")))
    }
}
