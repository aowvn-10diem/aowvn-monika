package vn.aow.monika.ghep

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.TestApp
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.WrongRom
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Chạy trọn luồng bộ nối: mở gói → quét ROM trong Thư viện theo hash → ghép → game mới, ROM gốc không đổi. Dữ liệu giả tạo trong test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GhepEngineImplTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val rom = ByteArray(64) { it.toByte() }
    // IPS: ghi 2 byte 0xAA 0xBB tại offset 4.
    private val ips = "PATCH".toByteArray() + byteArrayOf(0, 0, 4, 0, 2, 0xAA.toByte(), 0xBB.toByte()) + "EOF".toByteArray()
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun crc(b: ByteArray) = "%08x".format(CRC32().also { it.update(b) }.value)

    private fun engine() = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false)

    private fun pack(crc: String, game: String = "Game thu", sized: Boolean = true): File {
        val manifest = """{"formatVersion":1,"id":"test-vi","game":"$game","system":"gba","patchFormat":"IPS","patchFile":"patch.ips",
            "patchSha256":"${sha256(ips)}","version":"1.0","outputName":"game.gba",
            "sources":[{"crc32":"$crc",${if (sized) "\"size\":${rom.size}," else ""}"nameHint":"Game (USA).gba"}]}"""
        val f = File(app.cacheDir, "test.monikapatch")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(manifest.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("patch.ips")); z.write(ips); z.closeEntry()
        }
        return f
    }

    @Test fun `mo goi, tim ROM theo hash trong Thu vien, ghep ra game moi`() = runBlocking {
        val games = GameStorage.games(app)
        val src = File(games, "Game goc").apply { mkdirs() }.let { File(it, "goc.gba") }.also { it.writeBytes(rom) }
        val e = engine()
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        assertEquals("Game thu", info.game)
        assertEquals(crc(rom), info.wanted.single().crc32)
        val found = e.findRoms(info, emptyList()) {}
        assertEquals(1, found.size)
        val msg = e.apply(info, found.single())
        assertTrue(msg, msg.contains("Đã ghép"))
        val out = File(games, "Game thu (Việt hóa)/game.gba")
        assertTrue(out.isFile)
        val expected = rom.copyOf().also { it[4] = 0xAA.toByte(); it[5] = 0xBB.toByte() }
        assertArrayEquals(expected, out.readBytes())
        assertArrayEquals("ROM gốc phải giữ nguyên", rom, src.readBytes())
        // Ghép xong thì APK Monika Pack cùng mục không tự mở màn ghép nữa.
        GhepRequests.pending.value = null
        val packed = vn.aow.monika.config.PatchEntry(id = "test-vi", title = "Game thu", romCrc32 = crc(rom), version = "1.0")
        PackLaunch.onLauncherStart(app, android.content.Intent(android.content.Intent.ACTION_MAIN)) { listOf(packed) }
        org.junit.Assert.assertNull(GhepRequests.pending.value)
    }

    private fun zip(name: String, entry: String, bytes: ByteArray): File {
        val f = File(app.cacheDir, name)
        ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry(entry)); z.write(bytes); z.closeEntry() }
        return f
    }

    @Test fun `chon tep zip chua ROM thi giai nen tam roi ghep, tep zip giu nguyen`() = runBlocking {
        val picked = zip("goc.zip", "Thu muc/Game (USA).gba", rom)
        val before = picked.readBytes()
        val e = engine()
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        val percents = mutableListOf<Int>()
        val found = e.findRoms(info, listOf(Uri.fromFile(picked))) { percents += it }
        assertEquals("Game (USA).gba", found.single().name)
        assertEquals(percents.toString(), percents.sorted(), percents)
        assertTrue(e.apply(info, found.single()).contains("Đã ghép"))
        val expected = rom.copyOf().also { it[4] = 0xAA.toByte(); it[5] = 0xBB.toByte() }
        assertArrayEquals(expected, File(GameStorage.games(app), "Game thu (Việt hóa)/game.gba").readBytes())
        assertArrayEquals(before, picked.readBytes())
        assertTrue("ROM giải nén tạm phải được xóa", !File(app.cacheDir, "ghep/nen").exists())
    }

    @Test fun `tep nen chon qua trinh chon tep (content) cung doc duoc`() = runBlocking {
        FakeFiles.file = zip("goc2.zip", "goc.gba", rom)
        org.robolectric.Robolectric.setupContentProvider(FakeFiles::class.java, "thu.tep")
        val e = engine()
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        val found = e.findRoms(info, listOf(Uri.parse("content://thu.tep/1"))) {}
        assertEquals("goc.gba", found.single().name)
    }

    @Test fun `tep nen khong co ROM dung thi rong, tep nen nhieu phan thi bao cach lam`() = runBlocking {
        val e = engine()
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        val wrong = zip("sai.zip", "sai.gba", ByteArray(64) { 9 })
        assertTrue(e.findRoms(info, listOf(Uri.fromFile(wrong))) {}.isEmpty())
        val part = zip("game.part1.rar", "x.gba", rom)
        try { e.findRoms(info, listOf(Uri.fromFile(part))) {}; fail("phải báo lỗi") } catch (x: GhepException) { assertTrue(x.message!!.contains("nhiều phần")) }
    }

    @Test fun `tu quet Tai ve va tu mo tep nen chua ROM, bo qua tep khong lien quan`() = runBlocking {
        val tai = File(app.cacheDir, "Download").apply { deleteRecursively(); mkdirs() }
        zip("khac.zip", "anh.png", ByteArray(10)).copyTo(File(tai, "khac.zip"))
        zip("rom.zip", "Game (USA).gba", rom).copyTo(File(File(tai, "Zalo").apply { mkdirs() }, "rom.zip"))
        File(tai, "hong.zip").writeText("khong phai zip")
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false, downloads = { tai })
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        val found = e.findRoms(info, emptyList()) {}
        assertEquals("Game (USA).gba", found.single().name)
        assertTrue(e.apply(info, found.single()).contains("Đã ghép"))
        assertTrue("tệp người chơi giữ nguyên", File(tai, "Zalo/rom.zip").isFile && File(tai, "hong.zip").isFile)
    }

    @Test fun `khong co quyen Tai ve thi khong quet, muc goi ghi ro nuoc phat hanh`() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(ips.toResponseBody()).build()
        }.build()
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), http, allowDownload = true, downloads = { null })
        val info = e.openEntry(
            vn.aow.monika.config.PatchEntry(id = "a", title = "Game thu", system = "gba", romCrc32 = crc(rom), romRegion = "USA",
                patchUrl = "https://github.com/aowvn-10diem/x/a.ips", patchSha256 = sha256(ips)),
        )
        assertEquals("Mỹ (USA)", info.wanted.single().region)
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
    }

    @Test fun `tep va kem trong APK Pack dung duoc khong can mang va van phai khop ma`() = runBlocking {
        val entry = vn.aow.monika.config.PatchEntry(id = "a", title = "Game thu", system = "gba", romCrc32 = crc(rom), patchSha256 = sha256(ips))
        fun engine(packed: ByteArray) = GhepEngineImpl(
            app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false,
            downloads = { null }, packedPatch = { if (it == sha256(ips)) packed.inputStream() else null },
        )
        assertEquals("Game thu", engine(ips).openEntry(entry).game)
        val bad = runCatching { engine("PATCHsai".toByteArray()).openEntry(entry) }.exceptionOrNull()
        assertTrue(bad?.message.orEmpty(), bad?.message.orEmpty().contains("trong gói không khớp"))
    }

    @Test fun `ma nguon app co tep danh dau de buoc dung goi nhet tep va`() {
        assertTrue(runCatching { app.assets.open("monika-patch/ho-tro.txt").close() }.isSuccess)
    }

    private fun device(downloads: File? = null, storage: File?) = GhepEngineImpl(
        app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false,
        downloads = { downloads }, storage = { listOfNotNull(storage) },
    )

    private fun fresh(name: String) = File(app.cacheDir, name).apply { deleteRecursively(); mkdirs() }

    private fun File.put(path: String, bytes: ByteArray): File = File(this, path).also { it.parentFile!!.mkdirs(); it.writeBytes(bytes) }

    @Test fun `co quyen thi quet ca may, chi bam tep dung duoi va khong vao DCIM`() = runBlocking {
        val may = fresh("may")
        may.put("DCIM/anh.gba", rom)
        may.put("Tai lieu/ghi-chu.dat", rom)
        val e = device(storage = may)
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
        may.put("Zalo/nhan/bat-ky.gba", rom)
        assertEquals("bat-ky.gba", e.findRoms(info, emptyList()) {}.single().name)
    }

    @Test fun `goi khong ghi co thi quet ca may van khong bam tep nen hay tep la`() = runBlocking {
        val may = fresh("may-khong-co")
        may.put("Sao luu/la.zip", zip("la.zip", "anh.png", ByteArray(10)).readBytes())
        may.put("Phim/phim.mp4", ByteArray(100))
        may.put("x/khac.gba", ByteArray(8))
        val cache = File(app.cacheDir, "rom-hash-cache.tsv").apply { delete() }
        val e = device(storage = may)
        val info = e.open(Uri.fromFile(pack(crc(rom), sized = false)))
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
        val hashed = cache.readText()
        assertTrue("tệp đúng đuôi vẫn được băm", hashed.contains("khac.gba"))
        assertTrue("không băm tệp nén, phim", !hashed.contains("la.zip") && !hashed.contains("phim.mp4"))
    }

    @Test fun `quet ca bo nho trong lan the nho, goc trung nhau chi tinh mot lan`() = runBlocking {
        val trong = fresh("trong")
        val the = fresh("the-nho")
        the.put("roms/nds/tren-the.gba", rom)
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = false,
            downloads = { null }, storage = { listOf(trong, the, the) })
        val info = e.open(Uri.fromFile(pack(crc(rom))))
        assertEquals("tren-the.gba", e.findRoms(info, emptyList()) {}.single().name)
    }

    @Test fun `dung game sai ban thi bao tung tep, khong ghep, khong dung tep goc`() = runBlocking {
        val may = fresh("may-sai")
        val other = ByteArray(rom.size) { 7 }
        val eu = may.put("Dragon Quest (Europe).gba", other)
        may.put("x/dragon_quest_japan.gba", ByteArray(32))
        may.put("x/Dragon Quest 2.gba", other)
        may.put("x/Khac han.gba", other)
        may.put("Dragon Quest (Việt hóa)/Dragon Quest.gba", other)
        zip("tai.zip", "Dragon Quest (Korea).gba", other).copyTo(File(may, "tai.zip"))
        val e = device(storage = may)
        val info = e.open(Uri.fromFile(pack(crc(rom), game = "Dragon Quest")))
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
        assertEquals(
            setOf(
                WrongRom("Dragon Quest (Europe).gba", WrongRom.Reason.HASH, crc(other)),
                WrongRom("dragon_quest_japan.gba", WrongRom.Reason.SIZE, crc(ByteArray(32))),
                WrongRom("Dragon Quest (Korea).gba (trong tai.zip)", WrongRom.Reason.HASH, crc(other)),
            ),
            e.wrongRoms().toSet(),
        )
        assertArrayEquals(other, eu.readBytes())
        // Có ROM đúng thì không còn cảnh báo.
        may.put("dung.gba", rom)
        assertEquals("dung.gba", e.findRoms(info, emptyList()) {}.single().name)
        assertTrue(e.wrongRoms().isEmpty())
    }

    /** ROM NDS tối thiểu: header trỏ tới banner có tên game và một điểm ảnh. */
    private fun nds(title: String): ByteArray = ByteArray(0x200 + 0x440).also { b ->
        b[0x69] = 0x02
        val banner = 0x200
        b[banner + 0x20] = 0x11
        b[banner + 0x222] = 0x1f
        title.toByteArray(Charsets.UTF_16LE).copyInto(b, banner + 0x340)
    }

    @Test fun `ROM NDS doi ten van nhan ra qua banner va lay duoc icon`() = runBlocking {
        val may = fresh("may-nds")
        val goc = nds("Plants vs. Zombies\nPopCap")
        may.put("abc.nds", goc.copyOf().also { it[0x100] = 1 })
        may.put("def.nds", nds("Game khac\nHang"))
        val entry = vn.aow.monika.config.PatchEntry(id = "p", title = "Plants vs. Zombies", system = "nds", romCrc32 = crc(goc),
            romSize = goc.size.toLong(), romRegion = "USA", patchUrl = "https://github.com/aowvn-10diem/x/a.ips", patchSha256 = sha256(ips))
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(ips.toResponseBody()).build()
        }.build()
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), http, allowDownload = true,
            downloads = { null }, storage = { listOf(may) })
        val info = e.openEntry(entry)
        assertTrue("ảnh bìa theo tên game và vùng", info.covers.first().endsWith("/Plants%20vs.%20Zombies%20(USA).png"))
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
        assertEquals(listOf(WrongRom("abc.nds", WrongRom.Reason.HASH, crc(goc.copyOf().also { it[0x100] = 1 }))), e.wrongRoms())
        org.junit.Assert.assertNotNull(e.gameIcon())
    }

    /** ROM đủ cỡ 128 byte: nửa đầu là dữ liệu, nửa sau là đệm 0xFF. */
    private val full = ByteArray(128) { if (it < 64) it.toByte() else 0xFF.toByte() }
    private val patched = full.copyOf().also { it[4] = 0xAA.toByte(); it[5] = 0xBB.toByte() }
    private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }

    private fun fullPack(sha1: String = sha1(full)) = vn.aow.monika.config.PatchEntry(
        id = "du", title = "Dragon Quest", system = "gba", romCrc32 = crc(full), romSha1 = sha1, romSize = full.size.toLong(),
        patchSha256 = sha256(ips),
    )

    private fun packedDevice(storage: File) = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(),
        allowDownload = false, downloads = { null }, storage = { listOf(storage) }, packedPatch = { ips.inputStream() })

    private fun patchOne(may: File, name: String, bytes: ByteArray, pick: Boolean = false): ByteArray? = runBlocking {
        val src = may.put(name, bytes)
        val e = packedDevice(if (pick) fresh("trong-rong") else may)
        val info = e.openEntry(fullPack())
        val found = e.findRoms(info, if (pick) listOf(Uri.fromFile(src)) else emptyList()) {}
        val out = found.singleOrNull()?.let {
            val msg = e.apply(info, it)
            File(GameStorage.games(app), msg.substringAfter('"').substringBefore('"')).listFiles()!!.single { f -> f.extension == "gba" }.readBytes()
        }
        assertArrayEquals("ROM gốc phải giữ nguyên", bytes, src.readBytes())
        out
    }

    @Test fun `ROM bi cat duoi hoac dem thua FF van ghep ra dung ban, khong sua tep goc`() {
        assertArrayEquals(patched, patchOne(fresh("cat"), "Dragon Quest (USA).gba", full.copyOf(70)))
        assertArrayEquals(patched, patchOne(fresh("dem"), "Dragon Quest (USA).gba", full + ByteArray(200_000) { 0xFF.toByte() }))
        // Tên lạ nhưng người chơi chọn thẳng tệp này.
        assertArrayEquals(patched, patchOne(fresh("chon"), "abc.gba", full.copyOf(64), pick = true))
    }

    @Test fun `ROM bi cat duoi nam trong tep nen cung ghep duoc`() = runBlocking {
        val may = fresh("cat-zip")
        zip("cat.zip", "Dragon Quest (USA).gba", full.copyOf(70)).copyTo(File(may, "cat.zip"))
        val e = packedDevice(may)
        val info = e.openEntry(fullPack())
        val found = e.findRoms(info, emptyList()) {}
        assertEquals("Dragon Quest (USA).gba", found.single().name)
        assertTrue(e.apply(info, found.single()).contains("Đã ghép"))
    }

    @Test fun `duoi thua co du lieu khac FF hoac goi chi co CRC32 thi khong nhan va bao CRC32`() = runBlocking {
        val may = fresh("du-lieu")
        val extra = full + ByteArray(10) { 1 }
        may.put("Dragon Quest (USA).gba", extra)
        val e = packedDevice(may)
        assertTrue(e.findRoms(e.openEntry(fullPack()), emptyList()) {}.isEmpty())
        assertEquals(listOf(WrongRom("Dragon Quest (USA).gba", WrongRom.Reason.SIZE, crc(extra))), e.wrongRoms())

        val cut = fresh("chi-crc")
        cut.put("Dragon Quest (USA).gba", full.copyOf(70))
        val f = packedDevice(cut)
        assertTrue(f.findRoms(f.openEntry(fullPack(sha1 = "")), emptyList()) {}.isEmpty())
        assertEquals(listOf(WrongRom("Dragon Quest (USA).gba", WrongRom.Reason.SIZE, crc(full.copyOf(70)))), f.wrongRoms())
    }

    @Test fun `nhan ra cung game theo ten tep, khong nham phan tiep theo`() {
        val names = listOf("Plants vs. Zombies", "Plants vs. Zombies (USA)")
        assertTrue(GameArt.sameGame("plants_vs_zombies_europe", names))
        assertTrue(GameArt.sameGame("1234 - PlantsVsZombies (U)", names))
        assertTrue(!GameArt.sameGame("Plants vs. Zombies 2", names))
        assertTrue(!GameArt.sameGame("Zombies Ate My Neighbors", names))
        assertTrue(!GameArt.sameGame("Mario", listOf("Mario Kart DS")))
    }

    @Test fun `chep tep nen de xem co tran so tep va tong byte`() {
        val budget = CopyBudget(files = 3, bytes = 100)
        fun copy(n: Int, size: Long = n.toLong()) = budget.copy(ByteArray(n).inputStream(), java.io.ByteArrayOutputStream(), size)
        assertTrue(copy(60))
        assertTrue("khai cỡ quá phần còn lại thì không chép", !copy(50))
        assertTrue("cỡ không biết mà vượt trần thì dừng", !copy(50, size = -1))
        assertTrue("đã hết byte", !copy(1))
    }

    /** Nhà cung cấp tệp giả như trình chọn tệp của Android: chỉ trả tên hiển thị và nội dung. */
    class FakeFiles : android.content.ContentProvider() {
        companion object { var file: File? = null }
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) =
            android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(file!!.name)) }
        override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor =
            android.os.ParcelFileDescriptor.open(file!!, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    @Test fun `khong co ROM dung hash thi findRoms rong`() = runBlocking {
        File(GameStorage.games(app), "Khac").apply { mkdirs() }.let { File(it, "khac.gba") }.writeBytes(ByteArray(64) { 9 })
        val e = engine()
        val info = e.open(Uri.fromFile(pack("deadbeef")))
        assertTrue(e.findRoms(info, emptyList()) {}.isEmpty())
    }

    @Test fun `tep va tran khong kem hash thi bao loi tieng Viet`() {
        val f = File(app.cacheDir, "tran.ips").also { it.writeBytes(ips) }
        try { runBlocking { engine().open(Uri.fromFile(f)) }; fail("phải báo lỗi") } catch (e: GhepException) { assertTrue(e.message!!.contains("hash")) }
    }

    @Test fun `ban Play khong tai ban va`() {
        val entry = vn.aow.monika.config.PatchEntry(id = "a", title = "A", romCrc32 = "11223344", patchUrl = "https://github.com/aowvn-10diem/x/a.ips")
        try { runBlocking { engine().openEntry(entry) }; fail("phải báo lỗi") } catch (e: GhepException) { assertTrue(e.message!!.contains("không tự tải")) }
    }

    @Test fun `muc config thieu patchSha256 bi tu choi truoc khi tai`() {
        val entry = vn.aow.monika.config.PatchEntry(id = "a", title = "A", romCrc32 = "11223344", patchUrl = "https://github.com/aowvn-10diem/x/a.ips")
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), OkHttpClient(), allowDownload = true)
        try { runBlocking { e.openEntry(entry) }; fail("phải báo lỗi") } catch (x: GhepException) { assertTrue(x.message!!.contains("mã kiểm tra")) }
    }

    @Test fun `ROM SNES co header 512 byte, goi headerless khong khai size van bo header dung`() = runBlocking {
        val body = ByteArray(2048) { (it % 251).toByte() }
        val withHeader = ByteArray(512) { 7 } + body // size % 1024 == 512
        val games = GameStorage.games(app)
        File(games, "Snes goc").apply { mkdirs() }.let { File(it, "goc.sfc") }.writeBytes(withHeader)
        val manifest = """{"formatVersion":1,"id":"snes-vi","game":"Snes thu","system":"snes","patchFormat":"IPS","patchFile":"patch.ips",
            "patchSha256":"${sha256(ips)}","version":"1.0","outputName":"snes.sfc",
            "sources":[{"crc32":"${crc(body)}","headerless":true,"nameHint":"Snes.sfc"}]}"""
        val f = File(app.cacheDir, "snes.monikapatch")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(manifest.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("patch.ips")); z.write(ips); z.closeEntry()
        }
        val e = engine()
        val info = e.open(Uri.fromFile(f))
        val found = e.findRoms(info, emptyList()) {}
        assertEquals(1, found.size)
        e.apply(info, found.single())
        val out = File(games, "Snes thu (Việt hóa)/snes.sfc").readBytes()
        val expected = body.copyOf().also { it[4] = 0xAA.toByte(); it[5] = 0xBB.toByte() }
        assertArrayEquals("đầu ra phải là ROM đã bỏ header + vá", expected, out)
    }

    @Test fun `muc config hoac Pack ghep ra tep giu duoi cua ROM goc`() = runBlocking {
        val games = GameStorage.games(app)
        File(games, "Game goc").apply { mkdirs() }.let { File(it, "goc.gba") }.writeBytes(rom)
        // Trả tệp vá ngay trong test, không ra mạng.
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(ips.toResponseBody()).build()
        }.build()
        val e = GhepEngineImpl(app, ConfigRepository(app, OkHttpClient(), configPublicKeyHex = ""), http, allowDownload = true)
        val entry = vn.aow.monika.config.PatchEntry(id = "a", title = "Game thu", system = "gba", romCrc32 = crc(rom), romSize = rom.size.toLong(),
            patchUrl = "https://github.com/aowvn-10diem/x/a.ips", patchSha256 = sha256(ips))
        val info = e.openEntry(entry)
        e.apply(info, e.findRoms(info, emptyList()) {}.single())
        val dir = File(games, "Game thu (Việt hóa)")
        assertEquals(listOf("Game thu.gba"), dir.listFiles().orEmpty().map { it.name }.filter { !it.startsWith(".") && !it.endsWith(".json") })
    }

    @Test fun `ten game dai chu nhieu byte van ghep duoc`() = runBlocking {
        val games = GameStorage.games(app)
        File(games, "Game goc").apply { mkdirs() }.let { File(it, "goc.gba") }.writeBytes(rom)
        val f = pack(crc(rom))
        val long = "ゲ".repeat(120)
        val manifest = java.util.zip.ZipFile(f).use { z -> z.getInputStream(z.getEntry("manifest.json")).readBytes().toString(Charsets.UTF_8) }
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(manifest.replace("Game thu\"", "$long\"").toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("patch.ips")); z.write(ips); z.closeEntry()
        }
        val e = engine()
        val info = e.open(Uri.fromFile(f))
        e.apply(info, e.findRoms(info, emptyList()) {}.single())
        val dir = games.listFiles().orEmpty().single { it.name.startsWith("ゲ") }
        assertTrue(dir.name.toByteArray().size <= 255)
        assertTrue(File(dir, "game.gba").isFile)
    }

    /** Gói do trang web monika.aow.vn/ghep/tao-goi.html tạo ra (ROM giả 64 byte 0..63, bản vá BPS đổi byte 4 và 5). */
    @Test fun `goi do trang web tao ra mo va ghep duoc trong app`() = runBlocking {
        val zip = java.util.Base64.getDecoder().decode(
            "UEsDBBQAAAgAAAAAIQCkklfBLgIAAC4CAAANAAAAbWFuaWZlc3QuanNvbnsKICAiZm9ybWF0VmVyc2lvbiI6IDEsCiAgImlkIjog" +
            "ImRhby10aHUtdmkiLAogICJnYW1lIjogIsSQ4bqjbyBUaOG7rSIsCiAgInN5c3RlbSI6ICJnYmEiLAogICJwYXRjaEZvcm1hdCI6" +
            "ICJCUFMiLAogICJwYXRjaEZpbGUiOiAicGF0Y2guYnBzIiwKICAicGF0Y2hTaGEyNTYiOiAiMTlkMjc5OWEyMDc0OTIxNTY5ODBi" +
            "YWQ4MDUzNzcwNDU2MzFjOWIxYWQ0ZDMxNGU3YzBjY2EzMTQzYjI5YWI0MiIsCiAgInZlcnNpb24iOiAiMS4wIiwKICAib3V0cHV0" +
            "TmFtZSI6ICLEkOG6o28gVGjhu60gKFZp4buHdCBow7NhKS5nYmEiLAogICJzb3VyY2VzIjogWwogICAgewogICAgICAiY3JjMzIi" +
            "OiAiMTAwZWNlOGMiLAogICAgICAic2hhMSI6ICJjNjEzOGQ1MTRmZmEyMTM1YmZjZTBlZDBiOGZhYzY1NjY5OTE3ZWM3IiwKICAg" +
            "ICAgInNpemUiOiA2NCwKICAgICAgIm5hbWVIaW50IjogImdvYy5nYmEiCiAgICB9CiAgXSwKICAicGF0Y2hVcmwiOiAiaHR0cHM6" +
            "Ly9naXRodWIuY29tL2Fvd3ZuLTEwZGllbS9hb3d2bi1tb25pa2EtcGFja3MvcmVsZWFzZXMvZG93bmxvYWQvdGh1L3ZhLmJwcyIK" +
            "fVBLAwQUAAAIAAAAACEAHN9EIVUAAABVAAAACQAAAHBhdGNoLmJwc0JQUzHAwIB9gAABAgOquwYHCAkKCwwNDg8QERITFBUWFxgZ" +
            "GhscHR4fICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj+Mzg4QhVQbMnF5BQlQSwECFAAUAAAIAAAAACEApJJXwS4CAAAu" +
            "AgAADQAAAAAAAAAAAAAAAAAAAAAAbWFuaWZlc3QuanNvblBLAQIUABQAAAgAAAAAIQAc30QhVQAAAFUAAAAJAAAAAAAAAAAAAAAA" +
            "AFkCAABwYXRjaC5icHNQSwUGAAAAAAIAAgByAAAA1QIAAAAA",
        )
        val games = GameStorage.games(app)
        File(games, "Game goc").apply { mkdirs() }.let { File(it, "goc.gba") }.writeBytes(rom)
        val f = File(app.cacheDir, "web.monikapatch").also { it.writeBytes(zip) }
        val e = engine()
        val info = e.open(Uri.fromFile(f))
        assertEquals("Đảo Thử", info.game)
        e.apply(info, e.findRoms(info, emptyList()) {}.single())
        val expected = rom.copyOf().also { it[4] = 0xAA.toByte(); it[5] = 0xBB.toByte() }
        assertArrayEquals(expected, File(games, "Đảo Thử (Việt hóa)/Đảo Thử (Việt hóa).gba").readBytes())
    }
}
