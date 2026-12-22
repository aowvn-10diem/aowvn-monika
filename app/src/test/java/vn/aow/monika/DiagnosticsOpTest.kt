package vn.aow.monika

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.diag.Diagnostics.Op
import vn.aow.monika.library.Importer
import vn.aow.monika.patch.PatchException
import vn.aow.monika.patch.RomPatcher
import vn.aow.monika.ui.TestApp
import java.io.File
import java.io.IOException

/** V112: mọi thao tác người dùng lỗi → đúng 1 báo cáo `op-fail` (tên thao tác, bước, mã lỗi, vệt sự kiện), không lộ link, chống spam 10 phút. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class DiagnosticsOpTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private var now = 1_000_000L
    private val sent = java.util.Collections.synchronizedList(mutableListOf<Diagnostics.Report>())

    @Before fun setUp() {
        File(app.filesDir, "diag").deleteRecursively()
        Diagnostics.pending.value = null
        Diagnostics.resetOpThrottle()
        now = 1_000_000L
        Diagnostics.opClock = { now }
        sent.clear()
        Diagnostics.opSender = { _, r -> sent += r }
    }

    @After fun tearDown() {
        Diagnostics.opClock = { System.currentTimeMillis() }
        Diagnostics.opSender = null
        Diagnostics.resetOpThrottle()
    }

    private fun opFails() = Diagnostics.list(app).filter { it.kind == "op-fail" }
    /** Cùng một chỗ gọi → cùng chữ ký lỗi (như trong app, nơi mã gọi cố định). */
    private fun failInstall() = Diagnostics.op(app, Op.INSTALL_PACK) { step("tai"); throw IOException("hết dung lượng") }

    @Test fun everyNamedOperationProducesExactlyOneOpFailReport() {
        val names = listOf(Op.DOWNLOAD, Op.EXTRACT, Op.IMPORT, Op.PATCH_ROM, Op.INSTALL_PACK, Op.OPEN_GAME, Op.FETCH_CONFIG, Op.FETCH_FEED)
        names.forEach { name ->
            val r = Diagnostics.op(app, name) { step("buoc-thu"); throw IOException("hỏng $name") }
            assertTrue(r.isFailure)
        }
        val reports = opFails()
        assertEquals(names.size, reports.size)
        assertEquals(names.map { "op:$it" }.toSet(), reports.map { it.component }.toSet())
        reports.forEach { assertEquals(1, it.count) }
        assertEquals(names.size, sent.size)
    }

    @Test fun reportCarriesOperationStepErrorCodeCrumbsAndDevice() {
        repeat(100) { Diagnostics.crumb(app, "t", "bước $it") }
        Diagnostics.op(app, Op.EXTRACT, "dir/Game (Việt hóa).zip") {
            step("doc-header"); throw IllegalStateException("không đọc được")
        }
        val r = opFails().single()
        assertEquals("op:giai-nen", r.component)
        assertTrue(r.title.contains("giai-nen") && r.title.contains("doc-header") && r.title.contains("IllegalStateException"))
        assertTrue(r.detail.contains("thao tác: giai-nen"))
        assertTrue(r.detail.contains("bước: doc-header"))
        assertTrue(r.detail.contains("mã lỗi: IllegalStateException"))
        assertTrue("tên file game được ghi, không kèm thư mục", r.detail.contains("đối tượng: Game (Việt hóa).zip") && !r.detail.contains("dir/"))
        assertEquals("đúng 30 breadcrumb gần nhất", 30, r.crumbs.size)
        assertTrue(r.crumbs.any { it.endsWith("bước 99") } && r.crumbs.none { it.endsWith("bước 10") })
        assertTrue("có bước đang làm trong vệt", r.crumbs.any { it.contains("giai-nen: doc-header") })
        assertTrue(r.env.contains("RAM"))
        assertTrue(r.app.isNotBlank() && r.device.isNotBlank())
    }

    @Test fun neverLeaksDownloadLinks() {
        Diagnostics.op(app, Op.DOWNLOAD, "game.zip") {
            throw IOException("Không tải được https://files.example.test/api/file/AbCd1234?download và http://x.test/rom.nds")
        }
        val r = opFails().single()
        val text = r.toText() + r.detail + r.reason + r.title
        assertFalse(text.contains("example.test") || text.contains("http://") || text.contains("https://"))
        assertTrue(r.detail.contains("<link>"))
    }

    @Test fun linksAlreadyInBreadcrumbsNeverReachTheReportOrPayload() {
        Diagnostics.crumb(app, "net", "GET https://files.example.test/api/file/AbCd1234?download")
        Diagnostics.crumb(app, "net", "redirect http://cdn.rom-host.test/game.nds")
        Diagnostics.op(app, Op.DOWNLOAD, "game.zip") { step("tai-ve"); throw IOException("HTTP 502") }
        val r = opFails().single()
        val everything = r.toText() + Diagnostics.reportJson(app, r) + sent.single().crumbs.joinToString("\n")
        assertFalse(everything.contains("example.test") || everything.contains("rom-host") || everything.contains("https://") || everything.contains("http://"))
        assertTrue(r.crumbs.any { it.contains("<link>") })
    }

    @Test fun sameOperationAndSignatureWithinTenMinutesReportsOnlyOnce() {
        repeat(5) { failInstall() }
        assertEquals(1, opFails().size)
        assertEquals(1, sent.size)
        now += Diagnostics.OP_THROTTLE_MS + 1
        failInstall()
        assertEquals("sau 10 phút: gộp vào cùng báo cáo, tăng đếm", 1, opFails().size)
        assertEquals(2, opFails().single().count)
        assertEquals(2, sent.size)
    }

    @Test fun differentOperationOrErrorIsReportedSeparately() {
        Diagnostics.op(app, Op.DOWNLOAD) { throw IOException("a") }
        Diagnostics.op(app, Op.EXTRACT) { throw IOException("a") }
        Diagnostics.op(app, Op.EXTRACT) { throw IllegalStateException("a") }
        assertEquals(3, opFails().size)
    }

    @Test fun successAndExpectedAndCancellationLeaveNoReport() = runBlocking {
        assertEquals(42, Diagnostics.op(app, Op.OPEN_GAME) { 42 }.getOrThrow())
        val expected = Diagnostics.op(app, Op.EXTRACT, expected = { it is SecurityException }) { throw SecurityException("cần mật khẩu") }
        assertTrue(expected.isFailure)
        val offline = Diagnostics.op(app, Op.FETCH_FEED, expected = Diagnostics::isOffline) { throw java.net.UnknownHostException("aow.vn") }
        assertTrue(offline.isFailure)
        try {
            Diagnostics.opSuspend(app, Op.OPEN_GAME) { throw CancellationException("hủy") }
            fail("hủy coroutine phải được ném lại")
        } catch (_: CancellationException) {}
        assertTrue(opFails().isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test fun suspendVariantRecordsFailureWithStep() = runBlocking {
        val r = Diagnostics.opSuspend(app, Op.OPEN_GAME) { step("nap-native"); throw UnsatisfiedLinkError("libx.so") }
        assertTrue(r.isFailure)
        val rep = opFails().single()
        assertEquals("op:mo-game", rep.component)
        assertTrue(rep.detail.contains("bước: nap-native") && rep.detail.contains("UnsatisfiedLinkError"))
    }

    @Test fun debugAndRobolectricNeverAutoSendToTheWorker() {
        var calls = 0
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain -> calls++; chain.proceed(chain.request()) }.build()
        assertTrue(Diagnostics.isTestDevice())
        assertFalse(Diagnostics.autoSendAllowedHere())
        Diagnostics.opFail(app, Op.FETCH_FEED, "tai-bai", IOException("HTTP 500"))
        val r = opFails().single()
        Diagnostics.autoSend(app, http, r, "https://crash.invalid/report", true, true)
        // autoSend thoát đồng bộ ở cổng autoSendAllowedHere() trước khi tạo luồng nền → không cần chờ
        assertEquals("không được gọi mạng", 0, calls)
        Diagnostics.allowDebugSend = true
        try { assertTrue("cờ thủ công bật lại được", Diagnostics.autoSendAllowedHere()) } finally { Diagnostics.allowDebugSend = false }
    }

    @Test fun opFailIgnoresCancellationAndOfflineButKeepsACrumb() {
        Diagnostics.opFail(app, Op.INSTALL_PACK, "pack:x", CancellationException("Worker dừng"))
        Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", IOException("Canceled"))
        Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", java.net.UnknownHostException("host"))
        Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", IOException("bọc", java.net.SocketTimeoutException("quá hạn")))
        assertTrue(opFails().isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue(vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid()).any { it.contains("không báo") })
        Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", IOException("HTTP 500")) // lỗi thật vẫn báo
        assertEquals(1, opFails().size)
    }

    /** Lỗi tự khai [vn.aow.monika.diag.KnownFailure]: chuyện thường chỉ ghi vệt; lỗi thật vẫn báo và mang mã gốc. */
    @Test fun knownFailuresClassifyThemselvesAndCarryTheirCode() {
        class Known(override val expected: Boolean, override val diagCode: String?) : IOException("câu cho người chơi"),
            vn.aow.monika.diag.KnownFailure
        Diagnostics.opFail(app, Op.OPEN_GAME, "tai-loi:x", Known(expected = true, diagCode = "play=CANCELED"))
        Diagnostics.opFail(app, Op.OPEN_GAME, "tai-loi:x", IOException("bọc", Known(expected = true, diagCode = null)))
        assertTrue(opFails().isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue(vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid()).any { it.contains("play=CANCELED") && it.contains("không báo") })
        Diagnostics.opFail(app, Op.OPEN_GAME, "tai-loi:x", Known(expected = false, diagCode = "play=OTHER mã=-100"))
        val r = opFails().single()
        assertTrue(r.detail, r.detail.contains("[play=OTHER mã=-100]"))
    }

    @Test fun opFailSkipsDeclaredExpectedErrorsButStillReportsRealOnes() {
        // V202 (L1-opfail): lỗi do người chơi chọn nhầm bản vá là luồng bình thường → chỉ ghi vệt.
        Diagnostics.opFail(app, Op.PATCH_ROM, "nhan-dang-ban-va", PatchException("không nhận ra định dạng bản vá"), "game.nds",
            expected = { it is PatchException })
        assertTrue(opFails().isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue(
            "lỗi mong đợi vẫn phải để lại vệt",
            vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid()).any { it.contains("mong đợi") }
        )
        // Cùng op, lỗi môi trường (không tạo được thư mục) thì vẫn phải báo.
        Diagnostics.opFail(app, Op.PATCH_ROM, "tao-thu-muc", IOException("mkdirs thất bại"), "game.nds",
            expected = { it is PatchException })
        assertEquals("op:va-rom", opFails().single().component)
    }

    @Test fun wrongOrCorruptPatchIsCoveredByTheExpectedPredicate() {
        // PatchFlow dùng đúng vị từ này ở catch(PatchException) — ROM khác bản / bản vá cụt đều là PatchException.
        val e = runCatching { RomPatcher.apply(ByteArray(16) { it.toByte() }, ByteArray(0)) }.exceptionOrNull()
        assertTrue("bản vá rỗng phải là PatchException, thực tế: $e", e is PatchException)
        Diagnostics.opFail(app, Op.PATCH_ROM, "ap-ban-va", e!!, "game.nds", expected = { it is PatchException })
        assertTrue(opFails().isEmpty())
    }

    @Test fun mixedDownloadAndExtractOpReportsEofFromLocalArchive() {
        // V166 lần 2 (Luna 3): op TRỘN tải + giải nén (mo-game / cai-goi-engine). EOF xảy ra khi ĐỌC ARCHIVE CỤC BỘ
        // là tệp cụt/hỏng → vẫn phải báo, dù cùng thao tác đó còn có bước tải qua mạng.
        val truncated = File(tmp.root, "core.zip").apply {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("lib.so"))
                z.write(ByteArray(64 * 1024) { (it * 37 + 11).toByte() })
                z.closeEntry()
            }
            val all = out.toByteArray()
            writeBytes(all.copyOf(all.size / 2)) // cắt giữa phần dữ liệu của entry
        }
        val local = Diagnostics.op(app, Op.OPEN_GAME) {
            step("tai-loi")
            step("giai-nen-loi")
            java.util.zip.ZipInputStream(truncated.inputStream()).use { z ->
                while (true) {
                    z.nextEntry ?: break
                    z.readBytes()
                }
            }
        }
        val error = local.exceptionOrNull()
        assertTrue("đọc archive cụt phải ném lỗi luồng đứt, thực tế: $error",
            generateSequence(error) { it.cause }.any { it is java.io.EOFException || "end of zlib" in it.message.orEmpty().lowercase() })
        val report = opFails().single()
        assertEquals("op:mo-game", report.component)
        assertTrue("bước đọc archive cục bộ phải nằm trong báo cáo", report.detail.contains("bước: giai-nen-loi"))

        // Cùng op trộn, nhưng đứt luồng ở bước GIẢI NÉN GÓI (cai-goi-engine) cũng phải báo.
        Diagnostics.resetOpThrottle()
        Diagnostics.op(app, Op.INSTALL_PACK) { step("giai-nen-goi"); throw java.io.EOFException("Unexpected end of ZLIB input stream") }
        assertEquals("EOF khi giải nén gói vẫn là lỗi thật", 2, opFails().size)
    }

    @Test fun mixedDownloadAndExtractOpIgnoresEofThatCameFromTheNetworkRead() {
        // Ngược lại: đứt luồng ở bước ĐỌC QUA MẠNG (đã đánh dấu nguồn) là chuyện mạng → chỉ ghi vệt.
        Diagnostics.op(app, Op.OPEN_GAME) {
            step("tai-loi")
            Diagnostics.networkRead { throw java.io.EOFException("unexpected end of stream") }
        }
        Diagnostics.op(app, Op.INSTALL_PACK) {
            step("tai-goi")
            Diagnostics.networkRead { throw java.io.IOException("unexpected end of stream") }
        }
        assertTrue("đứt luồng mạng không được thành báo cáo lỗi app", opFails().isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test fun truncatedFileOrArchiveStillReportsEvenThoughItIsAnEof() {
        // V166 (Luna 3): luồng đứt khi GIẢI NÉN / ĐỌC FILE là tệp cụt-hỏng (dữ liệu), không phải mạng → vẫn phải báo.
        Diagnostics.opFail(app, Op.EXTRACT, "giai-nen", java.io.EOFException("unexpected end of ZLIB input stream"))
        Diagnostics.opFail(app, Op.IMPORT, "chep-file", java.io.EOFException("unexpected end of stream"))
        Diagnostics.opFail(app, Op.PATCH_ROM, "doc-ghi", IOException("bọc", java.io.EOFException("hết file")))
        assertEquals("EOF ở thao tác tệp/archive vẫn là lỗi thật", 3, opFails().size)
        assertEquals(setOf("op:giai-nen", "op:nhap-game", "op:va-rom"), opFails().map { it.component }.toSet())
        // Cùng EOF nhưng ở thao tác đi qua mạng (tải về, tải feed) là chuyện mạng → chỉ ghi vệt.
        Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", java.io.EOFException("unexpected end of stream"))
        Diagnostics.opFail(app, Op.FETCH_FEED, "tai-bai", java.io.EOFException("unexpected end of stream"))
        assertEquals("EOF ở thao tác mạng không thêm báo cáo", 3, opFails().size)
    }

    @Test fun networkFailuresFromAutomaticFetchesAreNotFiledAsAppDefects() {
        // V166: mạng nhà/user chặn hoặc bóp Blogger → TLS lỗi, kết nối bị cắt, luồng đứt. Đây là chuyện mạng
        // (lặp lại mỗi lần mở app), không phải lỗi app → chỉ ghi vệt, không lập báo cáo op-fail.
        val network = listOf(
            javax.net.ssl.SSLHandshakeException("Trust anchor for certification path not found"),
            java.net.SocketException("Connection reset"),
            java.io.EOFException("unexpected end of stream"),
            java.net.ProtocolException("unexpected end of stream"),
            IOException("bọc", javax.net.ssl.SSLException("Connection closed by peer")),
        )
        network.forEach { Diagnostics.opFail(app, Op.FETCH_FEED, "tai-bai", it) }
        assertTrue("lỗi mạng không được thành báo cáo lỗi app", opFails().isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue(vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid()).any { it.contains("không báo") })
        // Lỗi thật vẫn phải báo: file hỏng, máy chủ trả mã lỗi.
        Diagnostics.opFail(app, Op.EXTRACT, "giai-nen", java.io.FileNotFoundException("hỏng file nén"))
        Diagnostics.opFail(app, Op.FETCH_FEED, "tai-bai", IOException("Không tải được bài viết (HTTP 503)"))
        assertEquals(2, opFails().size)
    }

    @Test fun concurrentSameFailureWinsTheThrottleExactlyOnce() {
        val threads = 12
        val gate = java.util.concurrent.CyclicBarrier(threads)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
        try {
            val futures = (1..threads).map {
                pool.submit {
                    gate.await()
                    Diagnostics.opFail(app, Op.DOWNLOAD, "tai-ve", IOException("HTTP 502"))
                }
            }
            futures.forEach { it.get() }
        } finally { pool.shutdown() }
        assertEquals("nhiều lượt tải cùng lỗi cùng lúc chỉ lập 1 báo cáo", 1, opFails().size)
        assertEquals(1, synchronized(sent) { sent.size })
    }

    @Test fun importUriOpenFailureLeavesOneImportOpFailAndStillThrows() {
        try {
            Importer.importUri(app, android.net.Uri.parse("content://vn.aow.khong-co/game.nds"), emptyList())
            fail("mở file lỗi phải ném lại để giao diện báo cho người dùng")
        } catch (_: Exception) {}
        val r = opFails().single()
        assertEquals("op:nhap-game", r.component)
        // Robolectric trả luồng rỗng báo lỗi lúc đọc (bước chep-file); thiết bị thật có thể lỗi ngay lúc mở (mo-file).
        assertTrue(Regex("bước: (mo|chep)-file").containsMatchIn(r.detail))
    }

    private fun ips(): ByteArray = "PATCH".toByteArray() + byteArrayOf(0, 0, 0, 0, 1, 0x41) + "EOF".toByteArray()

    @Test fun patchFileWriteFailureLeavesOpFailInsteadOfOnlyAMessage() = runBlocking {
        val rom = File(tmp.root, "rom.nds").apply { writeBytes(ByteArray(8)) }
        val patch = File(tmp.root, "vh.ips").apply { writeBytes(ips()) }
        // Thư mục games bị thay bằng 1 file → mkdirs() của thư mục bản vá trả false (không ném ngoại lệ).
        val games = vn.aow.monika.library.GameStorage.games(app)
        games.deleteRecursively(); games.createNewFile()
        try {
            val msg = vn.aow.monika.patch.PatchFlow.run(app, rom, android.net.Uri.fromFile(patch))
            assertTrue(msg.startsWith("Không tạo được thư mục"))
        } finally { games.delete(); games.mkdirs() }
        val r = opFails().single()
        assertEquals("op:va-rom", r.component)
        assertTrue(r.detail.contains("bước: tao-thu-muc") && r.detail.contains("đối tượng: rom.nds"))
    }

    @Test fun patchRejectedRomOrPatchLeavesOnlyACrumb() = runBlocking {
        // V202 (L1-opfail): chọn ROM quá lớn / bản vá sai định dạng là lựa chọn của người chơi, không phải lỗi app.
        val big = File(tmp.root, "big.nds").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(257L * 1024 * 1024) } }
        val patch = File(tmp.root, "vh.ips").apply { writeBytes(ips()) }
        val m1 = vn.aow.monika.patch.PatchFlow.run(app, big, android.net.Uri.fromFile(patch))
        assertTrue(m1.startsWith("File game quá lớn"))
        val rom = File(tmp.root, "rom2.nds").apply { writeBytes(ByteArray(8)) }
        val junk = File(tmp.root, "x.bin").apply { writeBytes(ByteArray(16) { 7 }) }
        val m2 = vn.aow.monika.patch.PatchFlow.run(app, rom, android.net.Uri.fromFile(junk))
        assertTrue(m2.startsWith("Không nhận ra định dạng"))
        assertTrue("chọn nhầm ROM/bản vá không được thành báo cáo op-fail", opFails().isEmpty())
        assertTrue(sent.isEmpty())
        val crumbs = vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid())
        assertTrue("vẫn để lại vệt bước kiểm ROM", crumbs.any { it.contains("kiem-tra-rom") && it.contains("mong đợi") })
        assertTrue("vẫn để lại vệt bước nhận dạng", crumbs.any { it.contains("nhan-dang-ban-va") && it.contains("mong đợi") })
    }

    @Test fun errorCodeShowsRootCause() {
        val e = IOException("ngoài", java.io.FileNotFoundException("gốc"))
        assertEquals("IOException <- FileNotFoundException", Diagnostics.errorCode(e))
    }

    // Gói nén vài nghìn tệp: mỗi tệp gọi lại cùng một bước, mà step() ghi tệp thật mỗi lần.
    @Test fun repeatedIdenticalStepIsWrittenOnce() {
        Diagnostics.op(app, Op.EXTRACT) {
            step("ghi-ra-dich")
            step("ghi-ra-dich")
            step("ghi-ra-dich")
        }

        val crumbs = vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid())
        assertEquals("cùng một bước chỉ được ghi một vệt: $crumbs", 1, crumbs.count { it.contains("giai-nen: ghi-ra-dich") })
    }

    // Xen kẽ k, g, k, g: chỉ bỏ lần lặp **liền kề** cùng tên; mỗi lần đổi tên đều ghi một vệt, quay lại tên cũ cũng ghi.
    @Test fun alternatingStepsAreWrittenOnEveryNameChange() {
        Diagnostics.op(app, Op.EXTRACT) {
            step("kiem-ten-tep")
            step("ghi-ra-dich")
            step("kiem-ten-tep")
            step("ghi-ra-dich")
        }

        val crumbs = vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid())
        assertEquals("mỗi lần đổi tên ghi một vệt: $crumbs", 2, crumbs.count { it.contains("giai-nen: kiem-ten-tep") })
        assertEquals("quay lại tên cũ vẫn ghi: $crumbs", 2, crumbs.count { it.contains("giai-nen: ghi-ra-dich") })
    }

    @Test fun importerExtractFailureLeavesOneOpFailButPasswordPromptDoesNot() {
        // Không chạy giải nén thật: SevenZipNative nạp thư viện native vào sandbox Robolectric và làm hỏng RarTest chạy sau trong cùng JVM.
        val err = Importer.extractOp(app, "Hong.zip") { throw IOException("file nén hỏng") }
        assertTrue(err is IOException)
        val r = opFails().single()
        assertEquals("op:giai-nen", r.component)
        assertTrue(r.detail.contains("đối tượng: Hong.zip") && r.detail.contains("bước: giai-nen"))
        val pw = Importer.extractOp(app, "Khoa.rar") { throw vn.aow.monika.library.ArchiveExtractor.PasswordException("cần mật khẩu") }
        assertTrue(pw is vn.aow.monika.library.ArchiveExtractor.PasswordException)
        assertEquals("cần mật khẩu không phải lỗi: không thêm báo cáo", 1, opFails().size)
    }

    @Test fun missingExtractorPackStaysOutOfReportsButBrokenArchiveStillReports() {
        // Máy thiếu gói 7-Zip và không có mạng lúc cần tải gói (#595): luồng bình thường → chỉ ghi vệt.
        val pack = Importer.extractOp(app, "Game.7z") {
            throw vn.aow.monika.library.ArchiveExtractor.NeedsExtractorPackException("cần tải bộ giải nén", IOException("mất mạng"))
        }
        assertTrue("vẫn trả lỗi về cho giao diện báo người chơi", pack is vn.aow.monika.library.ArchiveExtractor.NeedsExtractorPackException)
        assertTrue("thiếu gói giải nén không phải lỗi app", opFails().isEmpty())
        assertTrue(sent.isEmpty())
        assertTrue("vẫn để lại vệt để đọc log tại máy",
            vn.aow.monika.diag.Breadcrumbs.read(app, android.os.Process.myPid())
                .any { it.contains("giai-nen:7z") && it.contains("mong đợi") })

        // File nén hỏng thật → vẫn phải báo; bước có định dạng để biết hỏng ở bộ giải nào.
        val broken = Importer.extractOp(app, "Hong.7z") { throw IOException("File nén bị hỏng") }
        assertTrue(broken is IOException)
        val r = opFails().single()
        assertEquals("op:giai-nen", r.component)
        assertTrue(r.detail.contains("bước: giai-nen:7z") && r.detail.contains("đối tượng: Hong.7z"))

        // Gói có trên máy nhưng lib native nạp lỗi (sai ABI…) vẫn là lỗi thật, không được im lặng.
        Importer.extractOp(app, "Khoa.rar") { throw UnsatisfiedLinkError("dlopen failed: không nạp được") }
        assertEquals("chỉ đúng ca 'chưa tải được gói' mới bỏ báo", 2, opFails().size)
    }
}
