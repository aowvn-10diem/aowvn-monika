package vn.aow.monika.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.translate.TranslateException
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.zip.ZipException

/**
 * V212 chỉ số 4c: mỗi lỗi người chơi gặp có câu nói chuyện gì xảy ra + làm gì tiếp, không lộ chữ kỹ thuật.
 * Test JVM thuần (không cần Robolectric): [UserErrorText] không dùng API Android.
 */
class UserErrorTextTest {

    private val technical = listOf(
        IOException("write failed: ENOSPC (No space left on device)"),
        IOException("copy", IOException("open failed: EACCES (Permission denied)")),
        SecurityException("Permission Denial: reading com.android.providers.Foo uri content://x"),
        FileNotFoundException("/storage/emulated/0/Game Việt hóa/a.zip: open failed: ENOENT (No such file or directory)"),
        UnknownHostException("Unable to resolve host \"aow.vn\": No address associated with hostname"),
        SocketTimeoutException("timeout"),
        ZipException("invalid entry compressed size (expected 12 but got 7 bytes)"),
        EOFException("Unexpected end of ZLIB input stream"),
        net.lingala.zip4j.exception.ZipException("Zip headers not found. Probably not a zip file"),
        OutOfMemoryError("Failed to allocate a 268435468 byte allocation"),
        IllegalStateException("lateinit property core has not been initialized"),
        RuntimeException(NullPointerException("Attempt to invoke virtual method on a null object reference")),
    )

    /** Chữ kỹ thuật không được lọt ra câu cho người chơi. */
    private val forbidden = listOf("Exception", "Error", "ENOSPC", "EACCES", "ENOENT", "denied", "Denial", "null",
        "timeout", "Unable", "failed", "invalid", "Unexpected", "/storage", "content://", "lateinit", "allocate")

    /** Câu phải có bước tiếp theo. */
    private val nextStep = Regex("rồi |nếu vẫn lỗi|[Tt]hử lại|[Hh]ãy |[Bb]ấm |[Mm]ở lại")

    @Test fun moiLoiKyThuatRaCauCoHuongXuLyVaKhongLoChuKyThuat() {
        for (action in UserErrorText.Action.entries) for (e in technical + listOf<Throwable?>(null)) {
            val text = UserErrorText.of(e, action)
            assertTrue("$action/$e: câu rỗng", text.isNotBlank())
            assertTrue("$action/$e thiếu bước tiếp theo: $text", nextStep.containsMatchIn(text))
            forbidden.forEach { w -> assertFalse("$action/$e lộ chữ kỹ thuật \"$w\": $text", text.contains(w)) }
            e?.message?.let { m -> assertFalse("$action/$e lộ message gốc: $text", text.contains(m)) }
            e?.let { assertFalse("$action lộ tên lớp: $text", text.contains(it.javaClass.simpleName)) }
        }
    }

    @Test fun hetChoTrong() {
        val text = UserErrorText.of(IOException("write failed: ENOSPC (No space left on device)"), UserErrorText.Action.ADD_GAME)
        assertTrue(text, text.startsWith("Máy hết chỗ trống"))
        assertTrue(text, text.contains("Xoá bớt"))
        assertEquals(UserErrorText.Kind.NO_SPACE, UserErrorText.classify(IOException("x", IOException("ENOSPC"))).first)
    }

    @Test fun thieuQuyenChiToiCapQuyen() {
        listOf(SecurityException("x"), FileNotFoundException("/sdcard/a (Permission denied)"), java.nio.file.AccessDeniedException("/x")).forEach {
            val text = UserErrorText.of(it, UserErrorText.Action.EXTRACT)
            assertTrue(text, text.contains("Cấp quyền truy cập tệp"))
        }
    }

    @Test fun matMangChiNoiVeMangKhiViecCoDungMang() {
        val offline = UnknownHostException("aow.vn")
        assertTrue(UserErrorText.of(offline, UserErrorText.Action.DOWNLOAD).contains("Bật Wi-Fi"))
        assertTrue(UserErrorText.of(offline, UserErrorText.Action.LOAD_CORE).contains("Bật Wi-Fi"))
        // Thêm game từ tệp trong máy không dùng mạng: không khuyên "kiểm tra mạng".
        val add = UserErrorText.of(offline, UserErrorText.Action.ADD_GAME)
        assertFalse(add, add.contains("mạng"))
        assertTrue(add, add.contains("Nhật ký lỗi"))
    }

    @Test fun tepHongHoacKhongPhaiGame() {
        listOf(ZipException("bad"), EOFException(), net.lingala.zip4j.exception.ZipException("bad"), IOException("wrap", ZipException("bad"))).forEach {
            assertEquals(it.toString(), UserErrorText.Kind.BROKEN_FILE, UserErrorText.classify(it).first)
        }
        assertTrue(UserErrorText.of(ZipException("bad"), UserErrorText.Action.ADD_GAME).contains("Thử tải lại tệp gốc"))
    }

    @Test fun khongTimThayTep() {
        assertEquals(UserErrorText.Kind.MISSING_FILE, UserErrorText.classify(FileNotFoundException("/x (No such file or directory)")).first)
    }

    @Test fun loiKhongRoCoCachGuiBaoLoi() {
        val text = UserErrorText.of(IllegalStateException("boom"), UserErrorText.Action.OPEN_GAME)
        assertEquals("Có lỗi khi mở game. Mở lại game; nếu vẫn lỗi, vào Cài đặt → Nhật ký lỗi để gửi báo lỗi.", text)
        assertEquals(text, UserErrorText.of(null, UserErrorText.Action.OPEN_GAME))
    }

    @Test fun cauVietSanGiuNguyenVaThemBuocKhiThieu() {
        val pw = ArchiveExtractor.PasswordException("Sai mật khẩu file 7z. Hãy nhập đúng mật khẩu (thường ghi trong bài viết).")
        assertEquals(pw.message, UserErrorText.of(pw, UserErrorText.Action.ADD_GAME))
        // Câu viết sẵn nằm sâu trong chuỗi cause vẫn được dùng.
        assertEquals(pw.message, UserErrorText.of(RuntimeException(pw), UserErrorText.Action.EXTRACT))

        val key = UserErrorText.of(TranslateException("Khóa API không đúng hoặc không có quyền"), UserErrorText.Action.TRANSLATE)
        assertEquals("Khóa API không đúng hoặc không có quyền. Kiểm tra khóa API, địa chỉ và tên mô hình rồi thử lại.", key)

        val own = UserFacingIOException("Tệp quá lớn")
        assertEquals("Tệp quá lớn. Thử lại.", UserErrorText.of(own, UserErrorText.Action.PATCH))
    }

    /** Máy chip 32 bit mở game 3DS (chỉ có lõi arm64): câu nói rõ máy chưa chơi được hệ đó, không bảo "mở lại game". */
    @Test fun mayChip32BitChuaChoiDuocHeMay() {
        val text = UserErrorText.deviceNotSupported(listOf("Nintendo 3DS"), "armeabi-v7a")
        assertEquals("Máy của bạn dùng chip 32 bit nên chưa chơi được game Nintendo 3DS. " +
            "Hãy chơi game này trên điện thoại chip 64 bit, hoặc chọn game hệ máy khác.", text)
        val actions = listOf(UserErrorText.Action.LOAD_CORE, UserErrorText.Action.INSTALL_PACK, UserErrorText.Action.START_ENGINE, UserErrorText.Action.OPEN_GAME)
        for (action in actions) {
            val shown = UserErrorText.of(UserFacingIOException(text, IOException("Lõi citra chỉ chạy trên arm64-v8a (máy: armeabi-v7a)")), action)
            assertEquals("$action", text, shown)
            assertFalse("$action: $shown", shown.lowercase().contains("mở lại"))
            // Tầng trên bọc lại (runCatching, worker) vẫn giữ câu.
            assertEquals("$action", text, UserErrorText.of(RuntimeException(UserFacingIOException(text)), action))
        }
        val unknown = UserErrorText.deviceNotSupported(emptyList(), "x86_64")
        assertTrue(unknown, unknown.contains("chưa chạy được phần này") && !unknown.contains("32 bit"))
        assertEquals(unknown, UserErrorText.of(UserFacingIOException(unknown), UserErrorText.Action.INSTALL_PACK))
    }

    /** Bản Google Play không có 7-Zip: gặp .rar/.7z báo rõ cách khác, không bảo "kiểm tra mạng" hay tải lại. */
    @Test fun banPlayBaoRoChuaMoDuocRar7z() {
        assertEquals(!vn.aow.monika.BuildConfig.APK_DOWNLOAD_ALLOWED, ArchiveExtractor.isPlayBuild)
        val missing = vn.aow.monika.library.SevenZipNative.PackUnavailableError("Gói 7-Zip chưa tải được")
        val play = ArchiveExtractor.extractorUnavailable(missing, play = true)
        assertTrue(play is ArchiveExtractor.NeedsExtractorPackException)
        assertEquals("Bản Google Play chưa mở được tệp .rar/.7z. Hãy giải nén trên máy tính hoặc dùng tệp .zip.", play.message)
        assertEquals(play.message, UserErrorText.of(play, UserErrorText.Action.EXTRACT))
        assertEquals(play.message, ArchiveExtractor.extractorUnavailable(UnsatisfiedLinkError("x"), play = true).message)
        // Bản GitHub giữ hành vi cũ: thiếu gói = chờ tải; lỗi nạp thư viện = lỗi thật nhưng vẫn giữ câu viết sẵn.
        val github = ArchiveExtractor.extractorUnavailable(missing, play = false)
        assertTrue(github is ArchiveExtractor.NeedsExtractorPackException)
        assertTrue(github.message!!.contains("cần tải bộ giải nén"))
        val broken = ArchiveExtractor.extractorUnavailable(UnsatisfiedLinkError("dlopen failed"), play = false)
        assertFalse(broken is ArchiveExtractor.NeedsExtractorPackException)
        assertEquals(broken.message, UserErrorText.of(broken, UserErrorText.Action.EXTRACT))
    }

    /** Các câu viết sẵn ném bằng UserFacingIOException không bị thay bằng câu chung. */
    @Test fun cauVietSanCuaGiaiNenVaTaiXuongDuocGiu() {
        listOf(
            "File nén không còn trên máy. Hãy tải hoặc thêm lại file rồi thử." to UserErrorText.Action.EXTRACT,
            "Không tạo được tệp trong thư mục đã chọn. Hãy bấm \"Chọn thư mục khác…\" để chọn thư mục lưu khác rồi tải lại." to UserErrorText.Action.DOWNLOAD,
        ).forEach { (text, action) -> assertEquals(text, UserErrorText.of(UserFacingIOException(text), action)) }
    }

    /**
     * Quét nguồn cả ba source set: không còn chỗ ghép thẳng `message` của ngoại lệ vào chữ hiện cho người chơi
     * (Toast, Text, Snackbar, Notifier, biến trạng thái giao diện). Dùng [UserErrorText.of] thay thế.
     */
    @Test fun khongConChuoiLoiKyThuatHienChoNguoiChoi() {
        val ui = Regex("""Toast\.makeText|showSnackbar|\bText\(|Notifier\.|\bstatus\s*=|startupText\s*=|messages\s*\+=|\b[eE]rror\s*=|EmptyState\(|AlertDialog|\.Failed\(|failure\s*=""")
        val raw = Regex("""\${'$'}\{[^}]*\b(?:it|e|t|ex|err|error|throwable|cause|exceptionOrNull\(\)\??)\??\.(?:message|localizedMessage)\b|=\s*(?:it|e|t|ex|err)\??\.(?:message|localizedMessage)\b|\b(?:it|e|t|ex|err)\.message\s*\?:|exceptionOrNull\(\)\??\.message""")
        val logOnly = Regex("""Diagnostics\.|crumb\(|Log\.[deiwv]\(|recordHandled|opFail|checklist\.set""")
        // Ngoại lệ có lý do: (tệp, đoạn mã) → lý do.
        val allow = mapOf(
            ("library/SevenZipNative.kt" to "cb.failure = e.message") to "chữ nội bộ của bộ giải 7z, trả lên Importer (luồng C), không hiện thẳng",
            ("ui/ghep/GhepController.kt" to "GhepState.Failed(it, e.message") to "GhepException là câu tiếng Việt viết sẵn của luồng ghép (luồng A)",
            ("apkinstall/ObbInstaller.kt" to "val denied = e.message") to "chỉ đọc mã errno để chọn câu, không hiện message",
        )
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src").isDirectory }
        val offenders = listOf("main", "github", "play").flatMap { set ->
            File(root, "app/src/$set").walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
                val lines = f.readLines()
                lines.withIndex().filter { (i, line) ->
                    raw.containsMatchIn(line) && !logOnly.containsMatchIn(line) &&
                        ui.containsMatchIn(lines.subList(maxOf(0, i - 2), i + 1).joinToString("\n")) &&
                        allow.keys.none { (file, snippet) -> f.invariantSeparatorsPath.endsWith(file) && line.contains(snippet) }
                }.map { (i, line) -> "${f.relativeTo(root).invariantSeparatorsPath}:${i + 1}: ${line.trim().take(120)}" }
            }.toList()
        }
        assertTrue("Chỗ hiện message kỹ thuật cho người chơi, dùng UserErrorText.of(e, Action.…):\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }
}
