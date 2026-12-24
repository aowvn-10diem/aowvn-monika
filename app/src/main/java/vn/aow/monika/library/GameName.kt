package vn.aow.monika.library

/**
 * Tên đã tách sẵn thành từ khóa để so khớp nhiều lần. Một kho ảnh bìa có hàng nghìn tên; tách lại cho từng game
 * làm Thư viện 500 game chạy hết công suất một nhân CPU trong nhiều phút.
 */
internal class GameName(clean: String) {
    /** Một từ khóa (chỉ gồm a-z, 0-9) và tập ký tự của nó, để loại nhanh hai từ khác hẳn nhau trước khi so từng chữ. */
    data class Word(val text: String) {
        private val letters: Long = text.fold(0L) { set, c -> set or (1L shl (if (c in 'a'..'z') c - 'a' else 26 + (c - '0'))) }
        val hasDigit get() = letters ushr 26 != 0L

        /** Sai tối đa [edits] chữ thì tập ký tự lệch nhau nhiều nhất hai lần số đó. */
        fun mayDifferBy(edits: Int, other: Word) = java.lang.Long.bitCount(letters xor other.letters) <= 2 * edits
    }

    /** Từ khóa theo đúng thứ tự trong tên. */
    val words: List<Word> = GameInfoResolver.tokenList(clean).map(::Word)
    /** Từ khóa không trùng nhau. Danh sách ngắn (vài từ) nên không cần tập băm. */
    val keys: List<Word> = words.distinct()
    /** Hai từ liền nhau ghép lại: "Mega Man" ≈ "Megaman". */
    val joined: List<Word> = words.zipWithNext { x, y -> Word(x.text + y.text) }

    fun sameKeys(other: GameName) = keys.size == other.keys.size && other.keys.containsAll(keys)
}

/** Danh sách tên ảnh bìa kèm [entries] đã tách sẵn, chỉ tách khi có người hỏi tới. */
internal class NameIndex(private val names: List<String>) : List<String> by names {
    val entries: List<GameName> by lazy { names.map { GameName(GameInfoResolver.cleanName(it)) } }

    override fun equals(other: Any?) = names == other
    override fun hashCode() = names.hashCode()
    override fun toString() = names.toString()

    companion object {
        fun of(names: List<String>): NameIndex = names as? NameIndex ?: NameIndex(names)
    }
}
