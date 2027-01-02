package vn.aow.monika

import android.content.Context

/** Thiết lập nhỏ lưu trên máy (SharedPreferences). */
class Prefs(private val context: Context) {
    private val sp = context.getSharedPreferences("monika", Context.MODE_PRIVATE)

    /**
     * Cài đặt do TIẾN TRÌNH GAME (":game") ghi (tay cầm ảo…) nằm file riêng: SharedPreferences không an toàn khi 2 tiến trình
     * cùng ghi 1 file (tiến trình ghi sau đè mất dữ liệu của tiến trình kia). Game chỉ ĐỌC file "monika" chính.
     */
    private val gsp = context.getSharedPreferences("monika_game", Context.MODE_PRIVATE)

    /**
     * Đọc lại thiết lập nếu tiến trình chính vừa đổi. Tiến trình ":game" có thể được dựng sẵn từ trước lúc người chơi
     * sửa Cài đặt, nên mỗi lần mở màn chơi phải gọi hàm này (cờ cũ nhưng là cách duy nhất của Android để nạp lại tệp đã mở).
     */
    @Suppress("DEPRECATION")
    fun reread() {
        context.getSharedPreferences("monika", Context.MODE_MULTI_PROCESS)
    }

    /** Đã giới thiệu quyền quét ở lần đầu vào Thư viện; từ chối không bị hỏi lại. */
    var libraryStorageExplained: Boolean
        get() = sp.getBoolean("library_storage_explained", false)
        set(value) = sp.edit().putBoolean("library_storage_explained", value).apply()

    /** V212: đã qua màn chào lần đầu (bấm Chơi, Để sau, hoặc máy đã có game) → không hiện lại. */
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(value) = sp.edit().putBoolean("onboarding_done", value).apply()

    /** Đã đóng thẻ "Báo khi có bài mới" ở Trang chủ (hoặc từ chối quyền từ thẻ đó) → không hiện lại. */
    var notifyCardDismissed: Boolean
        get() = sp.getBoolean("notify_card_dismissed", false)
        set(value) = sp.edit().putBoolean("notify_card_dismissed", value).apply()

    var supportHiddenUntil: Long
        get() = sp.getLong("support_hidden_until", 0L)
        set(value) = sp.edit().putLong("support_hidden_until", value).apply()

    /** V211: luôn bật chế độ tay cầm (khung chọn, gợi ý nút). Tắt = chỉ tự bật khi cắm tay cầm. */
    var gamepadUi: Boolean
        get() = sp.getBoolean("gamepad_ui", false)
        set(value) = sp.edit().putBoolean("gamepad_ui", value).apply()

    /** V211: cách xếp game ở mục Chơi (xem LibrarySort). */
    var librarySort: String
        get() = sp.getString("library_sort", null) ?: "added"
        set(value) = sp.edit().putString("library_sort", value).apply()

    /** Mục đang chọn ở Thư viện: "play" (Chơi) | "read" (Đọc) | "files" (Tệp). Mở lại vẫn đúng mục cũ. */
    var librarySection: String
        get() = sp.getString("library_section", "play") ?: "play"
        set(value) = sp.edit().putString("library_section", value).apply()

    /**
     * Trang đang đọc dở của một tài liệu (0-based), khoá theo đường dẫn/tên tệp.
     * Màn đọc PDF (module :reader) ghi qua đây để lần sau mở lại đúng trang [V142].
     */
    fun readingPage(key: String): Int = vn.aow.monika.reader.ReadingProgress(context).page(key)

    fun setReadingPage(key: String, page: Int) =
        vn.aow.monika.reader.ReadingProgress(context).setPage(key, page)

    /** Mã các bài đã thấy, để biết bài nào mới. Rỗng = chưa chạy lần nào. */
    var seenPostIds: Set<String>
        get() = sp.getStringSet("seen_post_ids", emptySet())!!.toSet()
        set(value) = sp.edit().putStringSet("seen_post_ids", value).apply()

    /** Mốc "published" của bài mới nhất đã xem trong menu Thông báo. Rỗng = chưa mở lần nào. */
    var inboxSeen: String
        get() = sp.getString("inbox_seen", "").orEmpty()
        set(value) = sp.edit().putString("inbox_seen", value).apply()

    /** Lịch sử tìm kiếm (mới nhất trước, tối đa 12). */
    var searchHistory: List<String>
        get() = sp.getString("search_history", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(value) = sp.edit().putString("search_history", value.take(12).joinToString("\n")).apply()

    fun addSearch(q: String) {
        val t = q.trim().takeIf { it.length >= 2 } ?: return
        searchHistory = listOf(t) + searchHistory.filterNot { it.equals(t, ignoreCase = true) }
    }

    private val postListSer = kotlinx.serialization.builtins.ListSerializer(vn.aow.monika.feed.Post.serializer())
    private val lenientJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** Bài/game đã xem gần đây (hiện ở màn Tìm kiếm). */
    val recentPosts: List<vn.aow.monika.feed.Post>
        get() = runCatching { lenientJson.decodeFromString(postListSer, sp.getString("recent_posts", "[]")!!) }.getOrDefault(emptyList())

    fun addRecentPost(p: vn.aow.monika.feed.Post) {
        val lite = p.copy(contentHtml = "")
        val list = (listOf(lite) + recentPosts.filterNot { it.id == p.id }).take(12)
        sp.edit().putString("recent_posts", lenientJson.encodeToString(postListSer, list)).apply()
    }

    /** Nhãn muốn nhận thông báo. Rỗng = nhận tất cả. */
    var subscribedLabels: Set<String>
        get() = sp.getStringSet("subscribed_labels", emptySet())!!.toSet()
        set(value) = sp.edit().putStringSet("subscribed_labels", value).apply()

    /**
     * V193 G1: người dùng bật/tắt bài viết & thông báo bài mới. `null` = theo `config.feed.enabled`
     * (mặc định tắt); true/false = lựa chọn rõ của người dùng, thắng config.
     */
    var feedEnabled: Boolean?
        get() = if (sp.contains("feed_enabled")) sp.getBoolean("feed_enabled", false) else null
        set(value) {
            if (value == null) sp.edit().remove("feed_enabled").apply()
            else sp.edit().putBoolean("feed_enabled", value).apply()
        }

    /** Nơi lưu file tải từ trình duyệt nhúng lần trước: "lib" (Thư viện game) | "dl" (Tải xuống) | "folder" (thư mục tự chọn). */
    var dlDest: String
        get() = sp.getString("dl_dest", "lib") ?: "lib"
        set(v) = sp.edit().putString("dl_dest", v).apply()
    var dlFolder: String?
        get() = sp.getString("dl_folder", null)
        set(v) = sp.edit().putString("dl_folder", v).apply()
    var dlFolderLabel: String?
        get() = sp.getString("dl_folder_label", null)
        set(v) = sp.edit().putString("dl_folder_label", v).apply()

    /** Lượt tải là app/plugin (cài đặt ngay) chứ không phải game. */
    fun markToolDownload(id: Long) = sp.edit().putBoolean("tool_$id", true).apply()
    fun isToolDownload(id: Long) = sp.getBoolean("tool_$id", false)
    /** V204: nhớ ID do chính app đặt vào DownloadManager để DownloadReceiver không xử lý ID lạ. */
    fun markDownload(id: Long) = sp.edit().putBoolean("own_$id", true).apply()
    fun isOwnDownload(id: Long) = sp.getBoolean("own_$id", false)
    fun clearDownload(id: Long) = sp.edit().remove("tool_$id").remove("meta_$id").remove("own_$id").apply()

    /** Thông tin bài viết gắn với lượt tải (JSON của GameMeta), để game tải xong có ảnh bìa + tên đẹp. */
    fun setDownloadMeta(id: Long, json: String) = sp.edit().putString("meta_$id", json).apply()
    fun downloadMeta(id: Long): String? = sp.getString("meta_$id", null)

    /** Mức hiệu ứng: "auto" (tự theo cấu hình máy) | "FULL" | "LITE" | "OFF". */
    var motionMode: String
        get() = sp.getString("motion_mode", "auto")!!
        set(value) = sp.edit().putString("motion_mode", value).apply()

    /** Thiết lập chung do app ghi; tiến trình game chỉ đọc lúc mở lớp phủ. */
    var controllerOptions: vn.aow.monika.ui.controls.ControllerOptions
        get() = vn.aow.monika.ui.controls.ControllerOptions(
            haptic = vn.aow.monika.ui.controls.HapticLevel.stored(sp.getString("controller_haptic", null)),
            pressAnimation = sp.getBoolean("controller_press", true),
            size = sp.getFloat("controller_size", 1f),
            opacity = sp.getFloat("controller_opacity", 1f),
            labels = sp.getBoolean("controller_labels", true),
        ).bounded()
        set(value) {
            val v = value.bounded()
            sp.edit().putString("controller_haptic", v.haptic.name).putBoolean("controller_press", v.pressAnimation)
                .putFloat("controller_size", v.size).putFloat("controller_opacity", v.opacity)
                .putBoolean("controller_labels", v.labels).apply()
        }

    /** Đồng hồ của Prefs (ms). Mặc định là giờ hệ thống; test thay bằng đồng hồ giả để kiểm thời gian chơi. */
    internal var nowMillis: () -> Long = { System.currentTimeMillis() }

    /** Lần chơi gần nhất của từng game (theo đường dẫn thư mục). */
    fun markPlayed(gameDir: String) {
        val now = nowMillis()
        sp.edit().putLong("playedprev_$gameDir", lastPlayed(gameDir)).putLong("played_$gameDir", now)
            .putInt("playcount_$gameDir", playCount(gameDir) + 1)
            // Phiên chơi: game chạy ở app/tiến trình khác (Java, app ngoài) → tính giờ khi quay lại Monika.
            .putString("session_key", gameDir).putLong("session_start", now).apply()
        playedTick.value++
    }

    /** Lần bấm Chơi vừa rồi không vào được game: trả về như trước khi bấm, để game hỏng không đứng đầu "Tiếp tục chơi". */
    fun undoPlayed(gameDir: String) {
        val before = sp.getLong("playedprev_$gameDir", -1L)
        if (before < 0) return
        sp.edit().remove("playedprev_$gameDir").putInt("playcount_$gameDir", (playCount(gameDir) - 1).coerceAtLeast(0))
            .apply { if (before == 0L) remove("played_$gameDir") else putLong("played_$gameDir", before) }.apply()
        playedTick.value++
    }

    /** Game đã lên hình sau một lần hỏng (đổi lõi rồi mở lại ngay trong màn chơi): tính là đã chơi. */
    private fun confirmPlayed(gameDir: String, at: Long) {
        sp.edit().remove("playedprev_$gameDir").putLong("played_$gameDir", maxOf(at, lastPlayed(gameDir))).apply()
        playedTick.value++
    }

    /** Tổng thời gian đã chơi (ms). */
    fun playTime(key: String): Long = sp.getLong("playtime_$key", 0L)

    fun addPlayTime(key: String, ms: Long) {
        if (ms < 3_000) return
        sp.edit().putLong("playtime_$key", playTime(key) + ms).apply()
        playedTick.value++
    }

    /** Giả lập tự đếm giờ chính xác (theo lúc màn game hiện) → bỏ phiên ước lượng. */
    fun cancelSession() = sp.edit().remove("session_key").remove("session_start").apply()

    /** Quay lại Monika: cộng thời gian phiên đang mở (tối đa 4 giờ, tránh tính cả lúc bỏ máy). */
    fun endSession() {
        val key = sp.getString("session_key", null) ?: return
        val start = sp.getLong("session_start", 0L)
        cancelSession()
        val ms = nowMillis() - start
        if (start > 0 && ms in 10_000..4 * 3_600_000L) addPlayTime(key, ms)
    }
    /** Số lần mở chơi (cho mục "Thường xuyên chơi"). */
    fun playCount(gameDir: String): Int = sp.getInt("playcount_$gameDir", 0)
    /** Tăng mỗi lần chơi 1 game → Trang chủ / Thư viện tự cập nhật "Đang chơi dở". */
    val playedTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun lastPlayed(gameDir: String): Long = sp.getLong("played_$gameDir", 0L)

    /**
     * Bộ nhớ đệm (kiểu Telegram). Giới hạn tính bằng byte, -1 = vô hạn. Mặc định 2GB.
     * Số ngày tự xóa khi không dùng, 0 = không bao giờ.
     */
    var cacheLimitBytes: Long
        get() = sp.getLong("cache_limit", 2L * 1024 * 1024 * 1024)
        set(value) = sp.edit().putLong("cache_limit", value).apply()
    var autoDeleteGameDays: Int
        get() = sp.getInt("auto_del_game", 0)
        set(value) = sp.edit().putInt("auto_del_game", value).apply()
    var autoDeleteCoreDays: Int
        get() = sp.getInt("auto_del_core", 30)
        set(value) = sp.edit().putInt("auto_del_core", value).apply()
    var autoDeleteMediaDays: Int
        get() = sp.getInt("auto_del_media", 7)
        set(value) = sp.edit().putInt("auto_del_media", value).apply()

    /** Lõi user chọn cho 1 hệ máy (null = dùng mặc định trong config). */
    fun coreOverride(systemId: String): String? = sp.getString("core_$systemId", null)

    /** "auto" | "lite" | "mid" | "full" — ép mức hiệu năng giả lập thay vì tự đoán theo RAM/nhân (xem [vn.aow.monika.runner.EmuTier]). */
    var emuPerf: String
        get() = sp.getString("emu_perf", "auto") ?: "auto"
        set(v) = sp.edit().putString("emu_perf", v).apply()

    /** Tải trước game: đọc sẵn file game vào bộ nhớ đệm + dựng sẵn tiến trình chạy giả lập khi sắp chơi. Mặc định bật. */
    var preloadGame: Boolean
        get() = sp.getBoolean("preload_game", true)
        set(v) = sp.edit().putBoolean("preload_game", v).apply()
    /** Tự gửi báo lỗi game (lõi sập/không lên hình) về AowVN, ẩn danh. Mặc định bật; cũng cần config `crash.autoSend` = true. */
    var autoSendCrash: Boolean
        get() = sp.getBoolean("auto_send_crash", true)
        set(v) = sp.edit().putBoolean("auto_send_crash", v).apply()
    /** Chỉ cho dev: bản debug mặc định KHÔNG tự gửi báo lỗi lên Worker (làm bẩn số liệu); bật cờ này để thử đường gửi. */
    var debugSendCrash: Boolean
        get() = sp.getBoolean("debug_send_crash", false)
        set(v) = sp.edit().putBoolean("debug_send_crash", v).apply()
    fun setCoreOverride(systemId: String, core: String?) = sp.edit().putString("core_$systemId", core).apply()

    /** Game được "Giữ lại": không bao giờ bị dọn bộ đệm. */
    var pinnedGames: Set<String>
        get() = sp.getStringSet("pinned_games", emptySet())!!.toSet()
        set(value) = sp.edit().putStringSet("pinned_games", value).apply()

    /** Cỡ tay cầm ảo (0.8 / 1.0 / 1.2) và độ lệch vị trí (px) của cụm D-pad và cụm nút. */
    var padScale: Float
        get() = gsp.getFloat("pad_scale", sp.getFloat("pad_scale", 1f))
        set(value) = gsp.edit().putFloat("pad_scale", value).apply()
    // Khóa "pad2_": bộ nút máy cầm tay đổi bố cục, độ lệch lưu cho bố cục cũ không còn đúng → về mặc định một lần.
    fun padOffset(group: String): Pair<Float, Float> = gsp.getFloat("pad2_${group}_x", 0f) to gsp.getFloat("pad2_${group}_y", 0f)
    fun setPadOffset(group: String, x: Float, y: Float) = gsp.edit().putFloat("pad2_${group}_x", x).putFloat("pad2_${group}_y", y).apply()

    /** Kiểu hiển thị đã chọn cho từng lõi ("lcd" | "sharp" | "smooth"…); ghi từ tiến trình game nên dùng file riêng của game. */
    fun displayStyle(coreId: String): String? = gsp.getString("display_$coreId", null) ?: sp.getString("display_$coreId", null)
    fun setDisplayStyle(coreId: String, key: String) = gsp.edit().putString("display_$coreId", key).apply()

    /** Độ mờ tay cầm ảo (0.2–1.0). */
    var padOpacity: Float
        get() = gsp.getFloat("pad_opacity", sp.getFloat("pad_opacity", 0.65f))
        set(value) = gsp.edit().putFloat("pad_opacity", value).apply()

    /** Độ mờ người chơi đã tự chỉnh (null = chưa chỉnh, dùng mặc định từ config). */
    fun savedPadOpacity(): Float? =
        if (gsp.contains("pad_opacity") || sp.contains("pad_opacity")) padOpacity else null

    /**
     * V162: người chơi tự ẩn phím ảo bằng nút nhỏ trong game. Ghi từ tiến trình game; J2ME cũng ghi
     * cùng file "monika_game" với khoá này → cắm/rút tay cầm không tự hiện lại khi người chơi đã tự ẩn.
     */
    var padHidden: Boolean
        get() = gsp.getBoolean("pad_hidden", sp.getBoolean("pad_hidden", false))
        set(value) = gsp.edit().putBoolean("pad_hidden", value).apply()

    /** Đã nhắc cách mở menu bằng tay cầm (chỉ nhắc một lần). Ghi từ tiến trình game. */
    var padMenuHintShown: Boolean
        get() = gsp.getBoolean("pad_menu_hint_shown", false)
        set(value) = gsp.edit().putBoolean("pad_menu_hint_shown", value).apply()

    // ---- Sự kiện từ tiến trình game gửi về (ghi vào file nối đuôi, tiến trình chính nhặt khi quay lại) ----

    private fun eventsFile() = java.io.File(context.filesDir, "game-events.log")

    /** Tiến trình game gọi: ghi 1 dòng sự kiện. */
    fun postGameEvent(line: String) { runCatching { synchronized(GAME_EVENTS) { eventsFile().appendText(line + "\n") } } }

    /** Tiến trình chính gọi lúc quay lại: cộng giờ chơi, hủy phiên ước lượng… */
    fun mergeGameEvents() {
        val f = eventsFile()
        val lines = runCatching { synchronized(GAME_EVENTS) { f.takeIf { it.isFile }?.readLines().also { f.delete() } } }.getOrNull().orEmpty()
        for (l in lines) {
            val p = l.split('\t')
            when (p.firstOrNull()) {
                "play" -> p.getOrNull(2)?.toLongOrNull()?.let { addPlayTime(p[1], it) }
                "cancel" -> cancelSession()
                "fail" -> p.getOrNull(1)?.let(::undoPlayed)
                "open" -> p.getOrNull(2)?.toLongOrNull()?.let { confirmPlayed(p[1], it) }
            }
        }
    }

    private companion object { val GAME_EVENTS = Any() }
}
