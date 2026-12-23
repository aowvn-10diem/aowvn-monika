package vn.aow.monika.ghep

import android.net.Uri
import vn.aow.monika.library.GameInfoResolver

/**
 * Hai việc phụ của màn Ghép: nhận ra "đúng game nhưng sai bản" theo tên, và tìm ảnh bìa để hiện.
 * Ảnh bìa lấy từ kho libretro-thumbnails (như Thư viện của app), không đóng kèm ảnh nào vào app hay repo.
 */
internal object GameArt {
    /** "Game (USA).nds" → "Game (USA)"; chuỗi không có đuôi (vd tên game "Plants vs. Zombies") giữ nguyên. */
    fun stem(name: String): String = name.replace(Regex("""\.[A-Za-z0-9]{1,4}$"""), "")

    /**
     * [candidate] (tên tệp đã bỏ đuôi, hoặc tên trong ROM) có phải cùng game với một trong [names] không.
     * Chặt tay: đủ mọi từ của tên game và cùng các con số, để "Game 2" không bị coi là "Game".
     */
    fun sameGame(candidate: String, names: List<String>): Boolean {
        val c = GameInfoResolver.tokens(GameInfoResolver.cleanName(candidate))
        if (c.isEmpty()) return false
        return names.any { name ->
            val q = GameInfoResolver.tokens(GameInfoResolver.cleanName(name))
            val joined = q.joinToString("")
            when {
                joined.length < 4 || numbers(q) != numbers(c) -> false
                // Tên một từ dễ trúng nhầm ("Pokemon …"): tên tệp không được dài hơn nhiều.
                q.size == 1 -> c.size <= 2 && c.containsAll(q)
                else -> c.containsAll(q) || c.joinToString("").contains(joined)
            }
        }
    }

    private fun numbers(tokens: Set<String>) = tokens.filter { t -> t.all(Char::isDigit) }.toSet()

    /**
     * Địa chỉ ảnh bìa để thử lần lượt. Kho đặt tên ảnh theo tên No-Intro "Game (Vùng).png".
     * [romNames]: tên tệp ROM gói gợi ý; gói không ghi thì ghép từ tên game + mã vùng.
     */
    fun coverUrls(repos: List<String>, game: String, romNames: List<String>, region: String): List<String> {
        val hinted = romNames.map(::stem).filter { "(" in it }
        val names = hinted.ifEmpty { listOf("$game (${region.ifBlank { "USA" }})") }
        return names.distinct().take(2).flatMap { raw ->
            val file = Uri.encode(raw.replace(Regex("""[&*/:`<>?\\|"]"""), "_")) + ".png"
            repos.flatMap { repo ->
                // GitHub trước: máy chủ ảnh của libretro đang trả 404 (12/2026).
                listOf(
                    "https://raw.githubusercontent.com/libretro-thumbnails/${repo.replace(' ', '_')}/master/Named_Boxarts/$file",
                    "https://thumbnails.libretro.com/${Uri.encode(repo)}/Named_Boxarts/$file",
                )
            }
        }
    }
}
