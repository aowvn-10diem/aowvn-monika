package vn.aow.monika.pc

import vn.aow.monika.library.SavePack
import java.awt.EventQueue
import java.io.File
import kotlin.concurrent.thread

/** CI gọi: mở từng game trong [games] bằng đúng đường chạy thật, chụp khung hình cuối vào [out]; [config] để kiểm chữ ký; [inFrame] false là qua RetroArch. */
internal fun selfCheck(games: File, out: File, config: File, inFrame: Boolean): Int {
    out.mkdirs()
    val data = PcData()
    data.playInside = inFrame
    val retroArch = RetroArch(data = data)
    val found = GameScanner.scan(games)
    val report = found.mapIndexed { i, game ->
        val shot = File(out, "$i-${game.system.id}.png")
        val result = retroArch.play(game, found, RetroArch.Trial(300, shot)).let {
            val folder = game.system.coreFolder
            if (it != RetroArch.Result.Played || data.saves.walk().maxDepth(2).any { dir -> dir.isDirectory && dir.name == folder }) it
            else RetroArch.Result.Failed("Không lưu save vào thư mục $folder")
        }
        "${game.system.id}\t${game.title}\t$result\t${shot.name}\t${shot.isFile}"
    }
    File(out, "chuyen-save.txt").writeText(runCatching { checkSaves(SaveTransfer(data, retroArch), retroArch, found, out) }.fold({ "ĐẠT: $it" }, { "LỖI chuyển save: $it" }))
    File(out, "ban-moi.txt").writeText(UpdateCheck.selfCheck(config))
    File(out, "ket-qua.tsv").writeText(report.joinToString("\n", postfix = "\n"))
    return if (found.isNotEmpty() && report.all { "\tPlayed\t" in it && it.endsWith("true") }) 0 else 1
}

/**
 * CI gọi (kiem-java.py): mở lần lượt từng game Java bằng đúng đường của Thư viện; [pad] thì đóng giả tay cầm bấm lần lượt mọi nút.
 * [engine] khác null thì chọn trình chạy đó trước, như người chơi bấm đổi ở trang game. [inFrame] thì chơi trong khung: bấm lần lượt mọi phím, chạm giữa hình, chụp hình cạnh [out] rồi thoát.
 */
internal fun selfCheckJava(games: File, out: File, pad: Boolean, inFrame: Boolean, engine: JavaEngine?): Int {
    val data = PcData()
    data.playInside = inFrame
    val buttons = Pad.entries.map { PadState(it.mask, 0, 0, if (it == Pad.LT) 255 else 0, if (it == Pad.RT) 255 else 0) }
    val steps = generateSequence(0) { it + 1 }.map { if (it % 20 < 10) buttons[it / 20 % buttons.size] else PadState(0, 0, 0) }.iterator()
    val onSession = { session: CoreSession? ->
        if (session != null) thread(isDaemon = true) {
            while (session.frame == 0) Thread.sleep(50)
            Thread.sleep(2_000)
            session.withPicture { it.image.encodeToData()?.bytes }?.let { File(out.path + "-${session.game.file.parentFile.name}.png").writeBytes(it) }
            for (key in PhoneKey.entries) for (down in listOf(true, false)) { session.phoneKey(key, down); Thread.sleep(40) }
            for (touch in listOf(0.5f to 0.25f, null)) { session.input(0, true, touch); Thread.sleep(40) }
            Thread.sleep(8_000) // game xấu cần thì giờ thử hết cách của nó
            session.quit()
        }
    }
    val retroArch = RetroArch(data = data, onSession = onSession, java = if (pad) JavaPlayer(data, pad = { port -> if (port == 0) steps.next() else null }) else JavaPlayer(data))
    val found = GameScanner.scan(games).sortedBy { it.file.path }
    if (engine != null) found.forEach { retroArch.chooseEngine(it, found, engine) }
    out.writeText(found.joinToString("") { "${it.system.id}\t${it.file.name}\t${retroArch.play(it, found)}\t${retroArch.slots.filesOf(it)}\t${retroArch.engineOf(it, found)}\n" })
    return 0
}

private val TRIAL = RetroArch.Trial(300)

/** Xuất save game vừa ghi, sửa một byte, nhập lại, chơi tiếp: game thử tự ghi byte 1 = byte 0 + 1 nên biết nó có đọc save đã nhập không. */
private fun checkSaves(transfer: SaveTransfer, retroArch: RetroArch, found: List<PcGame>, out: File): String {
    val pack = File(out, "save-thu.zip")
    fun exported(game: PcGame): ByteArray {
        transfer.export(game, pack)
        return pack.inputStream().use { SavePack.read(pack.name, it) }.getValue(SavePack.RAM)
    }
    fun next(b: Byte) = (b + 1).toByte()
    // Trong bộ thử còn có game hỏng cùng hệ, chưa từng ghi save.
    fun played(system: String) = found.first { it.system.id == system && retroArch.slots.ramOf(it) != null }
    val sizes = listOf("gba", "nds").map { system ->
        val game = played(system)
        val name = game.system.name
        val first = exported(game)
        check(first[1] == next(first[0])) { "game $name ghi ${first[0]}, ${first[1]}" }
        val mine = first.copyOf().also { it[0] = 65; it[1] = 0 }
        pack.outputStream().use { SavePack.write(it, mapOf(SavePack.RAM to mine), transfer.manifest(game)) }
        val backup = checkNotNull(transfer.import(game, found, pack).backup) { "$name: không sao lưu save cũ" }
        check(backup.listFiles()!!.single().readBytes().contentEquals(first)) { "$name: bản sao lưu khác save cũ" }
        check(retroArch.play(game, found, TRIAL) == RetroArch.Result.Played) { "$name: không chơi tiếp được" }
        val after = exported(game)
        check(after[0] == 65.toByte() && after[1] == 66.toByte()) { "game $name không đọc save đã nhập: ${after[0]}, ${after[1]}" }
        check(after.size == mine.size) { "$name: cỡ save đổi từ ${mine.size} thành ${after.size}" }
        "$name ${after.size} byte"
    }

    val ps1 = played("ps1")
    val card = exported(ps1)
    transfer.import(ps1, found, pack)
    check(retroArch.play(ps1, found, TRIAL) == RetroArch.Result.Played && exported(ps1).contentEquals(card)) { "thẻ nhớ PS1 đổi sau khi nhập" }
    return "${sizes.joinToString()}, thẻ PS1 ${card.size} byte"
}

/** CI gọi (dich-thang/dich.py): mở lần lượt từng hộp của Windows với [dir] là thư mục đang đứng, ghi điều người dùng chọn vào [out]. */
internal fun selfCheckDialogs(dir: File, out: File): Int {
    EventQueue.invokeAndWait {
        val picked = listOf(
            Dialogs.file("Thử chọn tệp", "Tệp chữ", listOf("txt", "md"), dir), Dialogs.saveAs("Thử lưu tệp", "bản lưu.zip"),
            Dialogs.folder("Thử chọn thư mục", dir), Dialogs.confirm("Thử hỏi", "Có chạy không?"), Dialogs.confirm("Thử hỏi", "Còn lần này?"),
        )
        out.writeText(picked.joinToString("\n"))
    }
    return 0
}
