package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Số lần chơi và lần chơi cuối của từng game, để xếp Trang chủ và "Tiếp tục chơi". Sổ hỏng thì coi như chưa chơi. */
class PlayLog(data: PcData) {
    @Serializable
    data class Played(val count: Int = 0, val last: Long = 0)

    private val file = File(data.dir, "luot-choi.json")
    private var book: Map<String, Played> =
        runCatching { if (file.isFile) Json.decodeFromString<Map<String, Played>>(file.readText()) else emptyMap() }.getOrDefault(emptyMap())

    @Synchronized
    operator fun get(game: PcGame): Played = book[game.file.absolutePath] ?: Played()

    @Synchronized
    fun mark(game: PcGame, now: Long = System.currentTimeMillis()) {
        book = book + (game.file.absolutePath to Played(this[game].count + 1, now))
        runCatching { file.replaceSafely { it.write(Json.encodeToString(book)) } }
    }
}
