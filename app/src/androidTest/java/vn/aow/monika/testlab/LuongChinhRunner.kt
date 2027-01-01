package vn.aow.monika.testlab

import android.app.Instrumentation
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.system.Os
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import vn.aow.monika.AppGraph
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.ExtractProgress
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameSaveTransfer
import vn.aow.monika.library.GameStorage
import vn.aow.monika.library.ImportResult
import vn.aow.monika.library.Importer
import vn.aow.monika.ui.UserErrorText
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Luồng chính trên máy ảo thật (workflow `luong-chinh-may-ao.yml`): nhập game từ tệp nén qua đúng đường người chơi đi
 * (tài liệu do hệ thống cấp → [Importer]) và xuất/nhập save từng game. Chạy trong APK instrumentation, không thêm lối
 * vào app phát hành. Mọi tệp là mẫu tự tạo, không có game thật.
 *
 * Tham số `nhom`: `giai-nen` | `chuan-bi` | `save-tao` | `save-kiem`. Mỗi ca in một dòng `D2 <ca> DAT|HONG …` ra log của lượt chạy.
 */
class LuongChinhRunner : Instrumentation() {
    private var group = ""
    private lateinit var samples: File
    private val c get() = targetContext
    private val passwords get() = AppGraph.config.current.archivePasswords

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        group = arguments?.getString("nhom").orEmpty()
        samples = File(arguments?.getString("mau") ?: "/data/local/tmp/d2")
        start()
    }

    override fun onStart() {
        // Luồng này chạy song song với Application.onCreate: chờ luồng chính khởi tạo app xong rồi mới dùng AppGraph.
        runOnMainSync {}
        val cases: List<Pair<String, () -> Unit>> = when (group) {
            "giai-nen" -> extractCases()
            // Đặt game GBA mẫu vào Thư viện và in chỗ của nó để script mở bằng lõi thật trước khi thử save.
            "chuan-bi" -> listOf("dat-game-gba" to {
                val entry = gameFile("gba", GBA).entry!!
                sendStatus(0, Bundle().apply { putString("stream", "\nD2-GAME ${entry.path}") })
            })
            "save-tao" -> saveCases()
            "save-kiem" -> listOf("save-con-nguyen-sau-cai-de" to ::verifySaves)
            else -> error("tham số nhom không hợp lệ: $group")
        }
        var failed = 0
        for ((name, case) in cases) {
            val line = try {
                case()
                "D2 $name DAT"
            } catch (e: Throwable) {
                failed++
                "D2 $name HONG ${e.stackTraceToString().take(1500)}"
            }
            sendStatus(0, Bundle().apply { putString("stream", "\n$line") })
        }
        finish(if (failed == 0) -1 else 1, Bundle().apply { putString("stream", "\nD2-TONG $group ${cases.size - failed}/${cases.size}\n") })
    }

    // ---- Giải nén ----

    private val textName = "đọc tôi.txt"
    private val gameName = "Trò chơi/game.nds"

    private fun extractCases(): List<Pair<String, () -> Unit>> = listOf(
        "zip-ten-tieng-viet" to { ok(import(zip("Tên có dấu.zip", null))) },
        "zip-mat-khau-trong-danh-sach" to { ok(import(zip("co-mk.zip", passwords.first()))) },
        "zip-mat-khau-la-nhap-tay" to ::zipTypedPassword,
        "zip-ten-windows-1258" to ::zipWindows1258,
        "zip-cat-nhieu-phan" to { split(zip("cat.zip", null), "cat.zip") },
        "rar" to { ok(import(sample("plain.rar"))) },
        "rar-mat-khau" to { ok(import(sample("pass5.rar"))) },
        "rar-ma-hoa-ten-tep" to { ok(import(sample("header.rar"))) },
        "rar-nhieu-phan-tai-dan" to ::rarPartByPart,
        "7z" to { ok(import(sample("plain.7z"))) },
        "7z-mat-khau" to { ok(import(sample("pass.7z"))) },
        "7z-ma-hoa-ten-tep" to { ok(import(sample("pass-header.7z"))) },
        "7z-nhieu-phan" to ::sevenZipParts,
        "java-bi-them-duoi-zip" to ::jarNamedZip,
        "tep-hong-bao-loi-thuong" to ::brokenArchives,
        "thieu-cho-biet-truoc" to ::noSpaceKnown,
        "het-cho-giua-chung" to ::noSpaceMidway,
        "chep-game-het-cho" to ::noSpaceCopying,
    )

    private fun sample(name: String) = File(samples, name).also { check(it.isFile) { "thiếu tệp mẫu $name" } }

    /** Như người chơi bấm "Thêm game" rồi chọn tệp trong Tải xuống: tệp tới qua ContentResolver với tên hiển thị. */
    private fun document(file: File, name: String = file.name): Uri {
        val resolver = c.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/d2-${System.nanoTime()}")
        })) { "MediaStore không nhận $name" }
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        return uri
    }

    private fun import(file: File, name: String = file.name, progress: ExtractProgress? = null): ImportResult {
        val uri = document(file, name)
        return try { Importer.importUri(c, uri, passwords, progress) } finally { c.contentResolver.delete(uri, null, null) }
    }

    private fun work(name: String) = File(c.cacheDir, "d2/${System.nanoTime()}").apply { mkdirs() }.let { File(it, name) }

    private val gameBytes = ByteArray(300_000) { (it * 31 + it / 7).toByte() }

    /** Zip có thư mục và tên có dấu; [password] null = không mã hóa. */
    private fun zip(name: String, password: String?): File {
        val source = work("x").parentFile!!
        File(source, textName).writeText("Xin chào AowVN")
        File(source, gameName).apply { parentFile!!.mkdirs(); writeBytes(gameBytes) }
        val out = work(name)
        val zip = if (password == null) ZipFile(out) else ZipFile(out, password.toCharArray())
        val how = ZipParameters().apply {
            if (password != null) { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES }
        }
        zip.addFile(File(source, textName), how)
        zip.addFolder(File(source, gameName).parentFile, how)
        return out
    }

    private fun ok(result: ImportResult) {
        check(result.error == null && !result.pending) { "error=${result.error} pending=${result.pending}" }
        val files = files(result.dir)
        check(files.keys == setOf(textName, gameName)) { "tệp ra: ${files.keys}" }
        check(files.getValue(textName).readText() == "Xin chào AowVN") { "nội dung chữ sai" }
        check(files.getValue(gameName).length() in setOf(220_000L, 300_000L)) { "cỡ game ${files.getValue(gameName).length()}" }
        check(result.dir.deleteRecursively())
        clean()
    }

    private fun files(dir: File) = dir.walkTopDown().filter { it.isFile }
        .associateBy { Normalizer.normalize(it.relativeTo(dir).invariantSeparatorsPath, Normalizer.Form.NFC) }

    /** Không có thư mục tạm, nửa tệp hay phần chờ nào sót lại trong kho. */
    private fun clean() {
        val left = GameStorage.root(c).walkTopDown().filter { it.name.startsWith(".dang-") || (it.isFile && it.path.contains("/_phan/")) }.toList()
        check(left.isEmpty()) { "còn sót: ${left.map { it.name }}" }
    }

    private fun zipTypedPassword() {
        val first = import(zip("mk-la.zip", "mật khẩu lạ"))
        check(first.error.orEmpty().contains("mật khẩu")) { "câu báo: ${first.error}" }
        check(files(first.dir).keys == setOf("mk-la.zip")) { "phải còn đúng tệp nén: ${files(first.dir).keys}" }
        check(Importer.extractInPlace(first.dir, listOf("sai"), context = c).error.orEmpty().contains("mật khẩu"))
        ok(Importer.extractInPlace(first.dir, listOf("mật khẩu lạ"), context = c))
    }

    private fun zipWindows1258() {
        val file = work("cu.zip")
        ZipOutputStream(file.outputStream(), charset("windows-1258")).use {
            it.putNextEntry(ZipEntry("b\u0061\u0309n đe\u0323p.gba")); it.write(gameBytes); it.closeEntry()
        }
        val result = import(file)
        check(result.error == null) { "error=${result.error}" }
        check(files(result.dir).keys == setOf("bản đẹp.gba")) { "tệp ra: ${files(result.dir).keys}" }
        result.dir.deleteRecursively()
    }

    private fun split(file: File, base: String) {
        val bytes = file.readBytes()
        val half = bytes.size / 2
        val parts = listOf(bytes.copyOfRange(0, half), bytes.copyOfRange(half, bytes.size))
            .mapIndexed { i, b -> work("$base.00${i + 1}").apply { writeBytes(b) } }
        check(import(parts[0]).pending) { "phần 1 phải ở trạng thái chờ" }
        ok(import(parts[1]))
    }

    private fun rarPartByPart() {
        val parts = (1..3).map { sample("multi.part$it.rar") }
        for (part in parts.take(2)) {
            val r = import(part)
            check(r.pending) { "${part.name}: chưa đủ bộ mà không chờ: ${r.error}" }
            check("mật khẩu" !in r.error.orEmpty()) { "${part.name}: thiếu phần mà báo ${r.error}" }
        }
        ok(import(parts[2]))
    }

    private fun sevenZipParts() {
        check(import(sample("split.7z.001")).pending)
        ok(import(sample("split.7z.002")))
    }

    /** #986: trình duyệt thêm đuôi `.zip` vào game Java; app phải giữ nguyên tệp .jar, không bung ra. */
    private fun jarNamedZip() {
        val jar = SaveSamples.jar()
        val r = import(work("Mau.jar.zip").apply { writeBytes(jar) })
        check(r.error == null && !r.pending) { "error=${r.error} pending=${r.pending}" }
        val out = files(r.dir)
        check(out.keys == setOf("Mau.jar")) { "tệp ra: ${out.keys}" }
        check(out.getValue("Mau.jar").readBytes().contentEquals(jar)) { "nội dung .jar bị đổi" }
        r.dir.deleteRecursively(); clean()
    }

    private fun brokenArchives() {
        for (name in listOf("hong.zip", "hong.rar", "hong.7z")) {
            val r = import(work(name).apply { writeBytes(ByteArray(5_000) { 7 }) })
            val text = r.error.orEmpty()
            check(text.isNotBlank() && !r.pending) { "$name: không báo lỗi" }
            check(listOf("Exception", "zip4j", "HRESULT", "null", "/data", "/storage").none { it in text }) { "$name: câu kỹ thuật: $text" }
            check(files(r.dir).keys == setOf(name)) { "$name: phải giữ tệp nén để thử lại: ${files(r.dir).keys}" }
            r.dir.deleteRecursively()
        }
    }

    // ---- Hết chỗ: chiếm chỗ thật trên ổ của máy ảo, chỉ chừa lại đúng phần cần. ----

    private val ballast get() = File(c.filesDir, "d2-chiem-cho.bin")

    /** Phần chiếm qua bộ nhớ chung: hệ thống ghi hộ app ở đây nên dùng được cả chỗ dự trữ mà [File.getUsableSpace] không tính. */
    private var sharedBallast: File? = null

    /** Chiếm tới khi ghi thêm là lỗi, kể cả chỗ dự trữ, rồi nhả lại [megabytes]. */
    private fun leaveReally(megabytes: Long) {
        // Mở tệp trước khi làm đầy, mỗi lần một tên: ổ đã đầy thì hệ thống không ghi được sổ tệp nên từ chối tạo tệp mới (EACCES).
        val shared = File(GameStorage.root(c), "d2-chiem-cho-${System.nanoTime()}.bin").also { sharedBallast = it }
        val chunk = ByteArray(MB.toInt()) { it.toByte() }
        var written = 0L
        java.io.RandomAccessFile(shared, "rw").use { out ->
            leaveFree(8)
            try {
                while (written < 4_096) { out.write(chunk); out.fd.sync(); written++ }
            } catch (_: java.io.IOException) { // diag: bỏ qua — ổ đầy chính là điều đang tạo ra
            }
            out.setLength(maxOf(0L, out.length() - megabytes * MB))
        }
        room = "chiếm thêm $written MB qua bộ nhớ chung, app thấy còn ${c.filesDir.usableSpace / MB} MB"
    }

    private var room = ""

    private fun freeAll() { ballast.delete(); sharedBallast?.delete(); sharedBallast = null }

    private fun leaveFree(megabytes: Long) {
        val keep = megabytes * MB
        FileOutputStream(ballast, true).use { out ->
            repeat(40) {
                val extra = c.filesDir.usableSpace - keep
                if (extra < MB / 4) return
                // Hệ tệp giữ thêm chỗ cho mục lục nên lấn dần, lần sau nhỏ hơn lần trước.
                val step = if (extra > 64 * MB) extra - 32 * MB else extra / 2 + 1
                runCatching { Os.posix_fallocate(out.fd, ballast.length(), step) }
            }
        }
    }

    private fun <T> withFree(megabytes: Long, block: () -> T): T = try {
        leaveFree(megabytes)
        check(c.filesDir.usableSpace < (megabytes + 8) * MB) { "chưa chiếm được chỗ: còn ${c.filesDir.usableSpace / MB} MB" }
        block()
    } finally {
        ballast.delete()
    }

    /** 80 MB dữ liệu dễ nén: tệp nén chỉ vài trăm KB. */
    private fun bigZip(): File = work("to.zip").also { f ->
        ZipOutputStream(f.outputStream().buffered()).use { z ->
            val chunk = ByteArray(1024 * 1024)
            for (i in 1..8) { z.putNextEntry(ZipEntry("phan$i.bin")); repeat(10) { z.write(chunk) }; z.closeEntry() }
        }
    }

    private fun noSpaceKnown() {
        val big = bigZip()
        val r = withFree(40) { import(big) }
        check("Máy thiếu chỗ trống" in r.error.orEmpty()) { "câu báo: ${r.error}" }
        check(files(r.dir).keys == setOf("to.zip")) { "phải còn đúng tệp nén: ${files(r.dir).keys}" }
        val again = Importer.extractInPlace(r.dir, passwords, context = c)
        check(again.error == null) { "có chỗ rồi vẫn lỗi: ${again.error}" }
        check(files(r.dir).size == 8 && r.dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } == 80 * MB)
        r.dir.deleteRecursively(); clean()
    }

    private fun noSpaceMidway() {
        val big = bigZip()
        var filled = false
        val r = try {
            // Đủ chỗ lúc bắt đầu, tới 20% thì app khác ăn hết chỗ.
            import(big, progress = { p -> if (p >= 20 && !filled) { filled = true; leaveReally(2) } })
        } finally { freeAll() }
        check(filled) { "chưa kịp chiếm chỗ" }
        check("hết chỗ" in r.error.orEmpty()) { "câu báo: ${r.error}; $room; ra ${files(r.dir).mapValues { it.value.length() / MB }}" }
        check(files(r.dir).keys == setOf("to.zip")) { "phải còn đúng tệp nén: ${files(r.dir).keys}" }
        val again = Importer.extractInPlace(r.dir, passwords, context = c)
        check(again.error == null) { "có chỗ rồi vẫn lỗi: ${again.error}; app thấy còn ${c.filesDir.usableSpace / MB} MB" }
        r.dir.deleteRecursively(); clean()
    }

    /** Dòng MediaStore nhìn bằng quyền shell, để báo lỗi nói được dòng mất hay chỉ mất chủ sở hữu. */
    private fun row(uri: Uri): String {
        val command = "content query --uri $uri --projection owner_package_name:_size:is_pending"
        return ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString().trim() }
    }

    /** MediaStore còn quét lại tệp ở luồng nền sau khi đóng: chờ nó ghi xong rồi mới được làm đầy ổ. */
    private fun waitProvider(uri: Uri, size: Long) {
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (true) {
            c.contentResolver.call(MediaStore.AUTHORITY, "wait_for_idle", null, null)
            val seen = c.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else null }
            if (seen == size) return
            check(SystemClock.elapsedRealtime() < deadline) { "MediaStore chưa ghi xong: cỡ $seen, cần $size; ${row(uri)}" }
            SystemClock.sleep(200)
        }
    }

    private fun noSpaceCopying() {
        val before = GameStorage.games(c).list().orEmpty().toSet()
        val uri = document(work("to.nds").apply { outputStream().use { o -> repeat(60) { o.write(ByteArray(MB.toInt()) { 1 }) } } })
        waitProvider(uri, 60 * MB)
        var seen = ""
        val e = try {
            leaveReally(20)
            runCatching { Importer.importUri(c, uri, passwords) }.exceptionOrNull()
        } finally {
            freeAll()
            seen = row(uri)
            c.contentResolver.delete(uri, null, null)
        }
        val text = UserErrorText.of(e, UserErrorText.Action.ADD_GAME)
        check(e != null && ArchiveExtractor.isNoSpace(e) && "hết chỗ" in text) { "lỗi=$e câu=$text; $room; $seen" }
        check(GameStorage.games(c).list().orEmpty().toSet() == before) { "còn game dở trong Thư viện" }
        clean()
    }

    // ---- Save ----

    /** Nơi ghi mã SHA-256 để so sau khi cài đè bản mới. */
    private val ledger get() = File(c.filesDir, "d2-save.txt")

    private fun saveCases(): List<Pair<String, () -> Unit>> {
        ledger.delete()
        return listOf(
            "save-gba" to { roundTrip("gba", gameFile("gba", GBA)) },
            "save-nds" to { roundTrip("nds", gameFile("nds", "Mau NDS.nds")) },
            "save-ps1" to { roundTrip("ps1", gameFile("ps1", "Mau PS1.cue")) },
            "save-psp" to { roundTrip("psp", gameFile("psp", "Mau PSP.iso")) },
            "save-java" to { roundTrip("java", gameFile("java", "Mau Java.jar")) },
        )
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun gameFile(system: String, name: String): Game {
        val dir = File(GameStorage.games(c), "D2 $system")
        val file = File(dir, name)
        if (!file.isFile) {
            dir.mkdirs()
            val made = File(samples, name)
            when {
                made.isFile -> made.copyTo(file)
                system == "ps1" -> { File(dir, "Mau PS1.bin").writeBytes(ByteArray(2352 * 20)); file.writeText("FILE \"Mau PS1.bin\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n") }
                system == "psp" -> file.writeBytes(SaveSamples.pspIso())
                system == "java" -> file.writeBytes(SaveSamples.jar())
                else -> file.writeBytes(ByteArray(4096) { it.toByte() })
            }
        }
        if (system == "java") SaveSamples.installJava()
        return checkNotNull(AppGraph.library.list().firstOrNull { it.dir.canonicalPath == dir.canonicalPath && it.system?.id == system }) {
            "Thư viện không nhận ra game $system: ${AppGraph.library.list().map { it.name to it.system?.id }}"
        }
    }

    private fun roundTrip(system: String, game: Game) {
        val target = GameSaveTransfer.target(c, game)
        // GBA: save do lõi thật ghi ra khi chơi (script máy ảo chạy trước bước này). Hệ khác: mẫu đúng định dạng.
        val played = system == "gba" && target.ram!!.isFile
        if (!played) {
            check(system != "gba" || !File(samples, GBA).isFile) { "lõi GBA chưa ghi save: ${target.ram}" }
            SaveSamples.create(system).forEach { (name, bytes) -> target.destination(name).apply { parentFile!!.mkdirs(); writeBytes(bytes) } }
        }
        // Game mẫu (scripts/ci-luong-chinh-mau.py) ghi byte thứ i = 7i + 11: save trên máy phải đúng thứ game đã ghi.
        else check(target.ram!!.readBytes().let { b -> b.size == 32768 && b.indices.all { b[it] == (it * 7 + 11).toByte() } }) { "save GBA không đúng nội dung game đã ghi" }
        val before = GameSaveTransfer.snapshot(target).filterValues { it.isNotEmpty() }
        check(before.isNotEmpty()) { "chưa có save để thử" }
        val zip = ByteArrayOutputStream().also { GameSaveTransfer.export(c, game, it) }.toByteArray()

        // Gỡ save rồi nhập lại: phải trùng từng byte.
        before.keys.forEach { check(target.destination(it).delete()) { "không gỡ được $it" } }
        restore(game, zip)
        same(before, GameSaveTransfer.snapshot(target), "nhập lại sau khi gỡ")

        // Đang có save khác: nhập phải sao lưu bản đó trước, và bản sao lưu nhập ngược lại được.
        val newer = before.keys.first { !it.endsWith(".rsh") && !it.endsWith("PARAM.SFO") }
        val changed = before.getValue(newer).copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }
        target.destination(newer).writeBytes(changed)
        val current = before + (newer to changed)
        val backup = restore(game, zip)
        same(before, GameSaveTransfer.snapshot(target), "nhập đè")
        restore(game, backup.readBytes())
        same(current, GameSaveTransfer.snapshot(target), "nhập bản sao lưu")
        restore(game, zip)

        before.forEach { (name, bytes) -> ledger.appendText("$system\t${target.destination(name).path}\t${sha(bytes)}\t${if (played) "loi-ghi" else "mau"}\n") }
    }

    private fun restore(game: Game, zip: ByteArray): File {
        val plan = GameSaveTransfer.prepare(c, game, "save.zip", zip.inputStream())
        val backup = GameSaveTransfer.commit(c, plan).backup
        check(backup.isFile && backup.length() > 0) { "không có bản sao lưu" }
        return backup
    }

    private fun same(want: Map<String, ByteArray>, got: Map<String, ByteArray>, what: String) {
        val a = want.mapValues { sha(it.value) }
        val b = got.filterValues { it.isNotEmpty() }.mapValues { sha(it.value) }
        check(a == b) { "$what: SHA-256 lệch\n  trước $a\n  sau $b" }
    }

    /** Chạy sau `adb install -r` bản có versionCode cao hơn: mọi save ở [ledger] phải còn đúng mã. */
    private fun verifySaves() {
        val rows = ledger.readLines().map { it.split('\t') }
        check(rows.map { it[0] }.toSet() == setOf("gba", "nds", "ps1", "psp", "java")) { "thiếu hệ: $rows" }
        for ((system, path, want, from) in rows) {
            val file = File(path)
            check(file.isFile) { "$system: mất $path" }
            val got = sha(file.readBytes())
            check(got == want) { "$system: $path trước $want sau $got" }
            sendStatus(0, Bundle().apply { putString("stream", "\nD2-SHA $system $from ${file.name} $want") })
        }
    }

    private companion object {
        const val MB = 1024L * 1024
        const val GBA = "Mau GBA.gba"
    }
}

/** Save mẫu tự tạo, đúng định dạng app nhận; không lấy từ game nào. */
internal object SaveSamples {
    private fun noise(size: Int, seed: Int) = ByteArray(size) { ((it * 37 + seed) xor (it shr 5)).toByte() }

    fun create(system: String): Map<String, ByteArray> = when (system) {
        "gba" -> mapOf("ram.srm" to noise(32768, 3), "state/slot1.state" to noise(5000, 4))
        "nds" -> mapOf("ram.srm" to noise(65536, 5), "state/slot2.state" to noise(9000, 6))
        "ps1" -> mapOf("ram.srm" to card(), "state/slot1.state" to noise(7000, 8))
        "psp" -> mapOf("save/${DISC}DATA/PARAM.SFO" to sfo("SAVEDATA_DIRECTORY", "${DISC}DATA"), "save/${DISC}DATA/DATA.BIN" to noise(4096, 9))
        "java" -> rms().mapKeys { "rms/${it.key}" }
        else -> error(system)
    }

    private fun card() = noise(131072, 7).also { b ->
        b.fill(0, 0, 128); b[0] = 'M'.code.toByte(); b[1] = 'C'.code.toByte()
        b[127] = (b[0].toInt() xor b[1].toInt()).toByte()
    }

    private const val DISC = "ULUS12345"

    private fun put32(b: ByteArray, at: Int, v: Int) { for (i in 0..3) b[at + i] = (v shr (8 * i)).toByte() }

    private fun sfo(key: String, value: String): ByteArray {
        val keys = (key + "\u0000").toByteArray(); val data = (value + "\u0000").toByteArray()
        return ByteArray(36 + keys.size + data.size).also { b ->
            byteArrayOf(0, 80, 83, 70).copyInto(b); put32(b, 4, 0x101); put32(b, 8, 36); put32(b, 12, 36 + keys.size); put32(b, 16, 1)
            b[22] = 4; b[23] = 2; put32(b, 24, data.size); put32(b, 28, data.size)
            keys.copyInto(b, 36); data.copyInto(b, 36 + keys.size)
        }
    }

    /** Ảnh đĩa tối thiểu: chỉ có PSP_GAME/PARAM.SFO để app đọc mã đĩa. */
    fun pspIso(): ByteArray {
        val sfo = sfo("DISC_ID", DISC); val b = ByteArray(24 * 2048)
        fun record(at: Int, sector: Int, size: Int, name: ByteArray, dir: Boolean) {
            b[at] = (33 + name.size + (if (name.size % 2 == 0) 1 else 0)).toByte(); put32(b, at + 2, sector); put32(b, at + 10, size)
            b[at + 25] = if (dir) 2 else 0; b[at + 32] = name.size.toByte(); name.copyInto(b, at + 33)
        }
        val pvd = 16 * 2048; b[pvd] = 1; "CD001".toByteArray().copyInto(b, pvd + 1); b[pvd + 6] = 1
        record(pvd + 156, 20, 2048, byteArrayOf(0), true)
        record(20 * 2048, 21, 2048, "PSP_GAME".toByteArray(), true)
        record(21 * 2048, 22, sfo.size, "PARAM.SFO;1".toByteArray(), false); sfo.copyInto(b, 22 * 2048)
        return b
    }

    private const val MANIFEST = "Manifest-Version: 1.0\r\nMIDlet-Name: Mau D2\r\nMIDlet-Vendor: AowVN\r\nMIDlet-Version: 1.0\r\n" +
        "MIDlet-1: Mau D2,,Mau\r\nMicroEdition-Configuration: CLDC-1.1\r\nMicroEdition-Profile: MIDP-2.0\r\n\r\n"

    fun jar(): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry("META-INF/MANIFEST.MF")); it.write(MANIFEST.toByteArray()); it.closeEntry() }
    }.toByteArray()

    /** Thư mục mà J2ME Loader tạo khi cài game: app dựa vào manifest ở đây để tìm kho RMS. */
    fun installJava() {
        val dir = File(ru.playsoftware.j2meloader.config.Config.getAppDir(), "Mau_D2").apply { mkdirs() }
        File(dir, "converted.dex.conf").writeText(MANIFEST)
        File(ru.playsoftware.j2meloader.config.Config.getDataDir(), "Mau_D2").mkdirs()
    }

    private fun rms(): Map<String, ByteArray> {
        fun bytes(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { o -> DataOutputStream(o).use(write) }.toByteArray()
        return mapOf(
            "progress.rsh" to bytes {
                writeBytes("MIDRMS"); write(byteArrayOf(3, 0, 0)); writeUTF("progress"); writeLong(0); writeInt(1)
                writeInt(0); writeByte(0); writeInt(1); writeInt(1)
            },
            "progress.1.rsr" to bytes { writeInt(1); writeInt(0); writeInt(3); write(byteArrayOf(1, 2, 3)) },
        )
    }
}
