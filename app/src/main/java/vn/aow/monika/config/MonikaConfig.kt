package vn.aow.monika.config

import kotlinx.serialization.Serializable
import vn.aow.monika.BuildConfig

/**
 * Host được phép cho URL **tải mã/gói** trong config từ xa (lõi, module/engine, apk cập nhật,
 * script web player). Danh sách nằm trong APK — config từ xa **không thể tự mở rộng** nó, nên
 * một config bị đầu độc không trỏ được app sang host lạ. Thêm CDN mới = phát hành app mới.
 */
val ALLOWED_DOWNLOAD_HOSTS: Set<String> = setOf(
    "github.com",                       // releases của repo packs/app
    "objects.githubusercontent.com",    // CDN asset cũ của GitHub Releases
    "release-assets.githubusercontent.com", // đích 302 thật của asset GitHub Releases (kiểm 05/11/2026)
    "raw.githubusercontent.com",
    "codeload.github.com",
    "buildbot.libretro.com",            // lõi libretro nightly (đường tải cũ)
    "cdn.jsdelivr.net",                 // script web player (ruffle)
    "monika.aow.vn",                    // CDN/trang chính thức
    "api.monika.aow.vn",                // A85-C06: cổng G3 /pack/<tên> ký 1-hop R2 SigV4
    "aow.vn",                           // link mời cài app/plugin (externalApps, plugins)
    "www.aow.vn",
) + BuildConfig.EXTRA_DOWNLOAD_HOSTS
    .split(',', ';')
    .map { it.trim().lowercase() }
    .filter { it.isNotEmpty() }

/**
 * A85-C06: Endpoint S3 của Cloudflare R2 (`<32-hex-account-id>.r2.cloudflarestorage.com`) chỉ được
 * dùng làm đích redirect 302 từ cổng `/pack/<tên>`, không được đặt trực tiếp làm URL gốc trong config.
 */
private val R2_STORAGE_HOST_REGEX = Regex("^[0-9a-f]{32}\\.r2\\.cloudflarestorage\\.com$")
internal const val R2_PACKS_BUCKET_PREFIX = "/monika-packs/"

/** [host] đã hạ chữ thường trước khi truyền vào. */
internal fun isR2RedirectDownloadHost(host: String): Boolean = R2_STORAGE_HOST_REGEX.matches(host)

/** [host] đã hạ chữ thường trước khi truyền vào. */
internal fun isAllowedDownloadHost(host: String): Boolean =
    host in ALLOWED_DOWNLOAD_HOSTS || isR2RedirectDownloadHost(host)

/**
 * V206: tiền tố đường dẫn **bắt buộc** trên host dùng chung nhiều chủ sở hữu hoặc cổng chuyên biệt.
 *
 * `github.com`, `raw.githubusercontent.com`, `codeload.github.com` phục vụ mọi tài khoản, nên chỉ kiểm
 * tên miền là không đủ. Ghim tiền tố chủ sở hữu để URL tải mã/gói luôn nằm trong kho chính thức.
 * `api.monika.aow.vn` chỉ phục vụ tải gói qua tiền tố `/pack/`.
 */
val REQUIRED_DOWNLOAD_PATH_PREFIXES: Map<String, String> = mapOf(
    "github.com" to "/aowvn-10diem/",
    "raw.githubusercontent.com" to "/aowvn-10diem/",
    "codeload.github.com" to "/aowvn-10diem/",
    // Script web player (ruffle): chỉ đúng gói đã chốt, không nhận gói khác trên cùng CDN.
    "cdn.jsdelivr.net" to "/npm/@ruffle-rs/ruffle",
    // A85-C06: trên miền API của Worker, URL tải gói chỉ được đi qua cổng /pack/.
    "api.monika.aow.vn" to "/pack/",
)

/**
 * Host chỉ được xuất hiện như **hop redirect** từ một URL gốc hợp lệ, không được là URL gốc trong config
 * (asset GitHub Releases luôn 302 sang các host này; nội dung do GitHub ký nên không tự đặt được).
 */
val REDIRECT_ONLY_DOWNLOAD_HOSTS: Set<String> = setOf(
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
)

/** [host] đã hạ chữ thường trước khi truyền vào. */
internal fun isRedirectOnlyDownloadHost(host: String): Boolean =
    host in REDIRECT_ONLY_DOWNLOAD_HOSTS || isR2RedirectDownloadHost(host)

/**
 * V206 (CFG-01): [path] (đường dẫn đã chuẩn hoá, không gồm query) phải bắt đầu bằng tiền tố của [host].
 * Tiền tố kết thúc bằng `/` nên `/aowvn-10diem-khac/` không lọt; với jsDelivr còn chặn `ruffle.evil`.
 */
internal fun isAllowedDownloadPath(host: String, path: String): Boolean {
    val prefix = REQUIRED_DOWNLOAD_PATH_PREFIXES[host] ?: return true
    if (!path.startsWith(prefix)) return false
    if (prefix.endsWith("/")) return path.length > prefix.length && !path.contains("..")
    if (path.length == prefix.length) return true
    return path[prefix.length] == '/' || path[prefix.length] == '@'
}

/**
 * A85-C06: Kiểm tra cặp nguồn gốc [originHost]/[originPath] → đích redirect [targetHost]/[targetPath].
 * - CDN GitHub Releases (`objects.githubusercontent.com`, `release-assets.githubusercontent.com`)
 *   chỉ nhận redirect từ `github.com/aowvn-10diem/...`.
 * - Cloudflare R2 (`<32-hex>.r2.cloudflarestorage.com/monika-packs/...`) chỉ nhận redirect từ
 *   cổng G3 (`api.monika.aow.vn/pack/<tên>` hoặc `monika.aow.vn/pack/<tên>`).
 */
internal fun isAllowedRedirectHop(
    originHost: String,
    originPath: String,
    targetHost: String,
    targetPath: String,
): Boolean {
    if (targetHost in REDIRECT_ONLY_DOWNLOAD_HOSTS) {
        return originHost == "github.com" && isAllowedDownloadPath(originHost, originPath)
    }
    if (isR2RedirectDownloadHost(targetHost)) {
        val fromPackGate = (originHost == "api.monika.aow.vn" || originHost == "monika.aow.vn") &&
            originPath.startsWith("/pack/") && originPath.length > "/pack/".length &&
            !originPath.contains("..")
        val validR2Path = targetPath.startsWith(R2_PACKS_BUCKET_PREFIX) &&
            targetPath.length > R2_PACKS_BUCKET_PREFIX.length &&
            !targetPath.contains("..")
        return fromPackGate && validR2Path
    }
    return false
}


/**
 * V196b: host của **tệp người dùng** (`downloadHosts[].directUrl`, link dán vào để tải game/tài liệu).
 * Hẹp hơn danh sách host mã/gói ở trên: chỉ những host đã chốt cho luồng tải tệp.
 * Áp cả khi nạp config và trước khi đưa URL cho trình quản lý tải của hệ thống.
 */
val ALLOWED_DIRECT_URL_HOSTS: Set<String> = setOf(
    "pixeldrain.com",
)

/** [host] đã hạ chữ thường trước khi truyền vào. */
internal fun isAllowedDirectUrlHost(host: String): Boolean = host in ALLOWED_DIRECT_URL_HOSTS

/**
 * Ánh xạ 1-1 với config/monika-config.json.
 * Thêm trường mới: luôn cho giá trị mặc định để file cấu hình cũ vẫn đọc được.
 */
@Serializable
data class MonikaConfig(
    val configVersion: Int = 0,
    val app: AppInfo = AppInfo(),
    /** Nơi tải, hướng dẫn kiểm và kênh báo bản giả; bản Play lọc dữ liệu phân phối ngoài. */
    val official: OfficialConfig = OfficialConfig(),
    val feed: FeedConfig = FeedConfig(),
    val systems: List<SystemDef> = emptyList(),
    val engines: List<EngineRule> = emptyList(),
    val cores: Map<String, CoreDef> = emptyMap(),
    val webPlayers: Map<String, WebPlayerDef> = emptyMap(),
    val externalApps: List<ExternalApp> = emptyList(),
    val downloadHosts: List<DownloadHost> = emptyList(),
    /** Mật khẩu file nén app tự thử khi giải nén (vd. mật khẩu quen dùng của aow.vn). */
    val archivePasswords: List<String> = emptyList(),
    /** Lõi tải sẵn ngay lần đầu mở app (kèm thông báo tiến độ) → chơi được liền, không chờ tải khi bấm Chơi. */
    val prefetchCores: List<String> = emptyList(),
    /** Đuôi file → gói phụ trợ (id trong [modules]) tải trước ngay khi bắt đầu tải, vd. "7z" → ["archive"], "jar" → ["java"]. */
    val prefetchByExtension: Map<String, List<String>> = emptyMap(),
    /** Link cộng đồng AowVN (group Facebook, Discord). Để trống = ẩn nút. */
    val community: CommunityConfig = CommunityConfig(),
    val forum: ForumConfig = ForumConfig(),
    /** Chặn quảng cáo trong trình duyệt nhúng. */
    val adblock: AdBlockConfig = AdBlockConfig(),
    /** Tài khoản AowVN (Firebase của web aow.vn): đăng nhập, điểm danh, đánh giá, bình chọn. */
    val account: AccountConfig = AccountConfig(),
    /** Bản dịch tên/giá trị tùy chọn lõi giả lập (tiếng Anh → tiếng Việt). */
    val coreOptionText: CoreOptionText = CoreOptionText(),
    /** Báo lỗi game / lõi giả lập. */
    val crash: CrashConfig = CrashConfig(),
    /** Module engine tải khi cần (thư viện native ngoài lõi libretro), vd. "azahar" cho 3DS. */
    val modules: Map<String, ModuleDef> = emptyMap(),
    /** Tài liệu trong thư viện được mở bằng ứng dụng ngoài, không đưa vào danh sách game. */
    val documentExtensions: List<String> = listOf("pdf", "doc", "docx", "txt", "epub"),
    /** Xuất/nhập save theo hệ, mặc định tương thích cách lưu trước V134. */
    val saveTransfer: SaveTransferConfig = SaveTransferConfig(),
    /** V135: đoán độ phân giải game Java lần đầu mở; game đã có config thì giữ nguyên. */
    val j2meScreen: J2meScreenConfig = J2meScreenConfig(),
    /** [A78] V154: tự kiểm chứng thư ký APK lúc mở app để cảnh báo bản giả mạo. */
    val security: SecurityConfig = SecurityConfig(),
    /** G3 "Ghép bản Việt hóa": kho gợi ý bản vá theo ROM gốc (nhận diện bằng hash, không chứa ROM/link ROM). */
    val patches: List<PatchEntry> = emptyList(),
) {
    fun system(id: String): SystemDef? = systems.firstOrNull { it.id == id }

    /** Bản vá khớp ROM có CRC32 + kích thước này (so không phân biệt hoa/thường; kích thước 0 = không ràng buộc). */
    fun patchesForRom(crc32: String, size: Long): List<PatchEntry> {
        val c = crc32.trim().lowercase().trimStart('0')
        if (c.isEmpty()) return emptyList()
        return patches.filter { it.romCrc32.trim().lowercase().trimStart('0') == c && (it.romSize <= 0L || it.romSize == size) }
    }

    fun externalApp(id: String): ExternalApp? = externalApps.firstOrNull { it.id == id }

    /** Nhãn blog dùng làm bộ lọc, giữ thứ tự khai báo, bỏ trùng. */
    fun feedLabels(): List<String> = systems.flatMap { it.labels }.distinct()
}

/** Module engine tải khi người chơi có game: gói .zip chứa thư viện native + manifest. */
@Serializable
data class ModuleDef(
    /** Đổi version → app tải lại module. */
    val version: String,
    /** Link gói .zip (vd. asset trong GitHub Releases của workflow build-engines). Trống = module chưa sẵn sàng. */
    val url: String = "",
    /** Kiến trúc CPU hỗ trợ; trống = mọi kiến trúc. */
    val abis: List<String> = emptyList(),
    /** SHA-256 (hex) của gói .zip tải về; trống = không kiểm (chỉ nên trống ở bản thử). */
    val sha256: String = "",
    /** Dung lượng gói (byte) để hỏi người dùng trước khi tải; 0 = chưa biết. */
    val size: Long = 0,
    /** Gói theo kiến trúc: [url] chứa "{abi}"; SHA-256 / dung lượng riêng từng ABI (khóa = arm64-v8a, armeabi-v7a…). */
    val sha256ByAbi: Map<String, String> = emptyMap(),
    val sizeByAbi: Map<String, Long> = emptyMap(),
    /**
     * Chỉ module "azahar" (3DS): true = gọi `initializeGpuDriver` (lớp nạp driver Vulkan tùy biến `libhook_impl.so`) trước khi chạy.
     * Mặc định false = dùng driver hệ thống. V98: lớp nạp này sập SIGSEGV (null 0x68) ngay sau khi nạp lõi trên Snapdragon SM8650 / Android 16
     * (21 báo cáo v0.8.2) và không bắt được bằng try/catch, nên chỉ bật khi thật sự có driver tùy biến.
     */
    val customGpuDriver: Boolean = false,
    /**
     * Chỉ module "azahar": thư viện của lớp nạp driver (adrenotools) — chỉ để `initializeGpuDriver` tự nạp theo đường dẫn, KHÔNG được `System.load` vào app.
     * V118: `libfile_redirect_hook.so` xuất `fopen` → `hook_fopen` (libhook_impl.so) đọc biến toàn cục chưa khởi tạo (null, lệch 0x68) nên
     * `createLogFile` sập ngay lúc mở lõi (fp 8be340e6, 214 lượt v0.8.2–0.8.3). Khi [customGpuDriver] = false các thư viện này bị bỏ qua lúc nạp.
     */
    val hookLibs: List<String> = listOf("libhook_impl.so", "libfile_redirect_hook.so", "libmain_hook.so", "libgsl_alloc_hook.so"),
)

@Serializable
data class CrashConfig(
    /** Địa chỉ nhận báo lỗi (POST JSON, ẩn danh). Trống = người chơi tự chép báo lỗi dán vào nhóm AowVN. */
    val endpoint: String = "",
    /** true = tự gửi báo lỗi game sập (nếu có endpoint) không cần hỏi. */
    val autoSend: Boolean = false,
)

/**
 * [A78] V154: chống app giả mạo. App so SHA-256 chứng thư đang ký với [officialCertSha256] lúc mở;
 * khác thì hiện thẻ cảnh báo đỏ trên Trang chủ — **chỉ cảnh báo, không chặn chạy** (GPLv3 cho phép bản tự build).
 * Bản debug luôn bỏ qua kiểm.
 */
@Serializable
data class SecurityConfig(
    /**
     * SHA-256 (hex thường) chứng thư ký bản chính thức. Bản Play ký bằng Play App Signing nên giá trị
     * khác bản GitHub; catalog Play để trống = bỏ qua kiểm khi chưa có chứng thư chính thức.
     */
    val officialCertSha256: String = OFFICIAL_CERT_SHA256,
) {
    companion object {
        /** Chứng thư khóa phát hành AowVN (bản GitHub) — PM chốt; chỉ đổi khi ký lại APK bằng khóa khác. */
        const val OFFICIAL_CERT_SHA256 = "c46902e97029a96593f43c38abd9871170a7519d90992a0b5466c752d45ab20c"
    }
}

@Serializable
data class CoreOptionText(
    val labels: Map<String, String> = emptyMap(),
    val values: Map<String, String> = emptyMap(),
)

@Serializable
data class AdBlockConfig(
    val enabled: Boolean = true,
    /** Bộ lọc: tên miền / hosts / ||domain^ và luật Adblock Plus (đường dẫn, tùy chọn, ẩn phần tử). */
    val lists: List<String> = emptyList(),
    /** Tên miền không bao giờ chặn (kể cả tên miền con). */
    val allow: List<String> = emptyList(),
    val updateHours: Int = 72,
    /** Ẩn khung quảng cáo còn sót bằng CSS (luật ẩn phần tử của bộ lọc). */
    val cosmetic: Boolean = true,
    /** Chặn cửa sổ bật lên / chuyển hướng quảng cáo không do người dùng bấm. */
    val popups: Boolean = true,
)

@Serializable
data class CommunityConfig(
    val facebookGroup: String = "",
    val discord: String = "",
    /** Các kênh cộng đồng hiện ở Trang chủ (mỗi kênh 1 emoji 3D Fluent). Trống = tự dựng từ facebookGroup + discord. */
    val channels: List<CommunityChannel> = emptyList(),
) {
    /** Danh sách kênh để hiển thị (bỏ kênh trống link). */
    fun shown(): List<CommunityChannel> = channels.ifEmpty {
        listOf(
            CommunityChannel("facebook", "Group Facebook", "Hỏi đáp, xin game", facebookGroup, "fluent3d_busts_in_silhouette"),
            CommunityChannel("discord", "Discord", "Chat, nhóm dịch", discord, "fluent3d_speech_balloon"),
        )
    }.filter { it.url.isNotBlank() }
}

/** 1 kênh cộng đồng: tên, mô tả ngắn, link và tên emoji 3D (tệp drawable `fluent3d_*`). */
@Serializable
data class CommunityChannel(
    val id: String,
    val name: String,
    val subtitle: String = "",
    val url: String,
    val emoji: String = "fluent3d_speech_balloon",
)

/** Diễn đàn AowVN (Flarum): Trang chủ hiện chủ đề mới nhất + lối tắt chuyên mục. */
@Serializable
data class ForumConfig(
    val enabled: Boolean = true,
    val baseUrl: String = "https://forum.aowvn.org",
    /** Số chủ đề hiện ở Trang chủ. */
    val limit: Int = 6,
    /** Tên chuyên mục (tag) không hiện ở app. */
    val hiddenTags: List<String> = emptyList(),
)

@Serializable
data class AppInfo(
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val minVersionCode: Int = 0,
    val apkUrl: String = "",
    val changelog: String = "",
)

@Serializable
data class FeedConfig(
    /** V193 G1: mặc định tắt — bản tự build không tự gọi aow.vn; người dùng bật trong Cài đặt. */
    val enabled: Boolean = false,
    val url: String = "https://www.aow.vn/feeds/posts/default",
    val pageSize: Int = 20,
    val pollMinutes: Long = 60,
)

@Serializable
data class SystemDef(
    val id: String,
    val name: String,
    /** libretro | web | apk | external */
    val runner: String,
    val core: String? = null,
    val webPlayer: String? = null,
    val externalApp: String? = null,
    val extensions: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    /** Kho ảnh bìa libretro-thumbnails (vd. "Nintendo - Nintendo DS"). Trống = mặc định theo id hệ máy. */
    val thumbnails: List<String> = emptyList(),
    /** Engine nhúng thay cho lõi libretro (vd. "azahar" cho 3DS). Chưa sẵn sàng / máy không hợp → tự dùng [core] libretro. */
    val engine: String? = null,
    /** Bố cục tay cầm ảo: gb | gba | nds | ps | rpg. Null = tự chọn theo lõi. */
    val pad: String? = null,
    /** Lõi thay thế user được chọn trong Cài đặt (vd. NDS: desmume, melonds). */
    val altCores: List<String> = emptyList(),
    /**
     * false = hệ này KHÔNG bao giờ mở app ngoài: có engine nhúng (và gói hỗ trợ máy) thì chạy nhúng, không thì báo lỗi rõ.
     * Mặc định true để đọc được config cũ; bật tắt theo từng hệ khi engine nhúng của hệ đó đã phát hành.
     */
    val allowExternalApp: Boolean = true,
    /**
     * Đuôi chỉ nhận khi file đúng loại thật (vd. kirikiri: "exe" phải là exe có XP3 gắn trong hoặc có .xp3 cùng thư mục;
     * exe thường của Windows/RPG Maker/Ren'Py thì không). Để RIÊNG khỏi [extensions] để app cũ không nhận nhầm mọi file .exe.
     */
    val extensionsSniffed: List<String> = emptyList(),
    /** Tên file (regex, so với tên đầy đủ) KHÔNG được làm lối vào game, vd. bản vá "^patch\\d*\\.xp3$". */
    val entryExclude: List<String> = emptyList(),
    /** Cách chọn lối vào khi một thư mục có nhiều file hợp đuôi: first = đầu tiên · largest = lớn nhất · paired = trùng tên với file đi kèm ([entryPairExt]) rồi lớn nhất. */
    val entryPick: String = "first",
    /** Với entryPick = paired: đuôi file đi kèm, vd. ["exe"] (karanoshojo.exe ↔ karanoshojo.xp3). */
    val entryPairExt: List<String> = emptyList(),
    /** Gắn nhãn và hỏi trước khi mở hệ thử nghiệm. Config cũ giữ hành vi cũ. */
    val experimental: Boolean = false,
)

@Serializable
data class EngineRule(
    val system: String,
    val markers: List<String>,
    val entry: List<String> = emptyList(),
    /** Mẫu chuỗi lỗi trong log engine, so khớp không phân biệt hoa thường. Config cũ mặc định tắt. */
    val errorPatterns: List<String> = emptyList(),
)

/** Ảnh chụp lõi cố định theo ABI. sha256 của ZIP, version là định danh ảnh chụp. */
@Serializable
data class CoreArtifact(val url: String, val sha256: String, val version: String)

@Serializable
data class CoreDef(
    val version: String,
    val url: String,
    val artifacts: Map<String, CoreArtifact> = emptyMap(),
    val systemFiles: String? = null,
    /** Tỉ lệ khung hình (rộng/cao) để xếp màn chơi dọc. Null = dùng mặc định theo lõi. */
    val aspectRatio: Float? = null,
    /** Tùy chọn lõi mặc định (key libretro → giá trị). User chỉnh trong game sẽ đè lên. */
    val options: Map<String, String> = emptyMap(),
    /** Kiến trúc CPU lõi hỗ trợ (vd. ["arm64-v8a"] cho Citra). Trống = mọi kiến trúc. */
    val abis: List<String> = emptyList(),
    /** Bộ lọc hình: "sharp" (nét, hợp game điểm ảnh), "crt", "lcd" hoặc trống = mặc định. */
    val shader: String = "",
    /**
     * Tùy chọn riêng theo sức máy, đè lên [options] (user chỉnh trong game vẫn đè lên cuối cùng):
     * "lite" = máy yếu (RAM < 3,5 GB, ít nhân hoặc đang bật tiết kiệm pin) · "full" = máy mạnh (RAM ≥ 7 GB, ≥ 8 nhân).
     * Máy trung bình dùng [options] như cũ. Khóa/giá trị phải có thật trong lõi — `scripts/audit-cores.py` kiểm.
     */
    val perf: Map<String, Map<String, String>> = emptyMap(),
    /** Âm thanh độ trễ thấp (Oboe). Lõi nặng đặt false để bộ đệm âm thanh lớn hơn, đỡ rè khi máy chưa kịp. */
    val lowLatencyAudio: Boolean = true,
    /** Các "kiểu hiển thị" người chơi đổi được trong game (vd. GBA: LCD cổ điển / Sắc nét / Mượt). Null = chỉ dùng [shader]. */
    val display: CoreDisplay? = null,
    /** Mục "Màn hình" trong Cài đặt Monika cho lõi nhiều màn hình (NDS): bố cục, tỉ lệ, khoảng cách. Null = không có mục. */
    val screen: CoreScreen? = null,
)

/**
 * Cách Cài đặt Monika → "Màn hình" ghi vào tùy chọn lõi (V78c). Mỗi lựa chọn của người chơi chỉ là một giá trị của
 * một khóa tùy chọn libretro; khóa/giá trị phải có thật trong lõi (kiểm bằng `scripts/audit-cores.py`).
 */
@Serializable
data class CoreScreen(
    /** Tên hiện ở đầu mục. */
    val title: String = "",
    /** Khóa tùy chọn lõi chứa bố cục các màn hình. Trống = không có lựa chọn bố cục. */
    val layoutKey: String = "",
    val layouts: List<ScreenChoice> = emptyList(),
    /** [ScreenChoice.id] bố cục mặc định; không khớp thì lấy bố cục đầu tiên. */
    val defaultLayout: String = "",
    /** Khóa tùy chọn tỉ lệ màn lớn / màn nhỏ. Trống = không có lựa chọn tỉ lệ. */
    val ratioKey: String = "",
    val ratios: List<ScreenChoice> = emptyList(),
    val defaultRatio: String = "",
    /** Khóa tùy chọn khoảng cách giữa hai màn (giá trị là số điểm ảnh). Trống = không có lựa chọn khoảng cách. */
    val gapKey: String = "",
    /** Khoảng cách tối đa (điểm ảnh) cho thanh kéo; nhỏ hơn 1 = không có thanh kéo. */
    val gapMax: Int = 0,
    val defaultGap: Int = 0,
    /**
     * V160: tay cầm ảo che lên nửa dưới khung game (kiểu DraStic ở màn dọc) thay vì chiếm chỗ riêng bên dưới.
     * true = khung game rộng hết cỡ, phím trong suốt đè lên màn dưới.
     */
    val overlayPad: Boolean = false,
    /** Độ mờ mặc định của phím khi che (0,2–1). 0 = theo lựa chọn của người chơi. */
    val padOpacity: Float = 0f,
    /** Bố cục dùng ở màn ngang (một giá trị của [layoutKey], vd. "left-right"). Trống = giữ bố cục người chơi chọn. */
    val landscapeLayout: String = "",
)

/** 1 lựa chọn trong mục "Màn hình": [id] ổn định để lưu/tham chiếu, [value] là giá trị gửi cho lõi. */
@Serializable
data class ScreenChoice(
    val id: String,
    val label: String,
    val value: String,
    /** Bố cục này dùng tỉ lệ màn lớn / nhỏ (vd. Hybrid) nên hiện lựa chọn tỉ lệ khi được chọn. */
    val usesRatio: Boolean = false,
)

/** Màn hình của máy gốc + các kiểu hiển thị của lõi. Hết kiểu cuối thì quay lại kiểu đầu tiên trong [styles]. */
@Serializable
data class CoreDisplay(
    /** Độ phân giải gốc [rộng, cao] của màn máy gốc (GBA 240×160) — dùng để co giãn theo bội số nguyên và căn lưới LCD. */
    val native: List<Int> = emptyList(),
    /** Khóa kiểu mặc định; không khớp thì lấy kiểu đầu tiên. */
    val default: String = "",
    val styles: Map<String, DisplayStyle> = emptyMap(),
)

@Serializable
data class DisplayStyle(
    /** Tên hiện cho người chơi. */
    val label: String,
    /** Bộ lọc hình: "sharp" | "lcd" | "crt" | trống = nội suy mượt mặc định của LibretroDroid. */
    val shader: String = "",
    /** Co giãn theo bội số nguyên của độ phân giải gốc: điểm ảnh vuông đều, không nhòe/không gợn (hình nhỏ hơn khung vài %, viền đen). */
    val integer: Boolean = false,
    /** Độ đậm lưới điểm ảnh LCD phủ lên hình (0 = tắt, ~0,3 = vừa). Chỉ vẽ khi co giãn số nguyên ≥ 3×, vì lưới lệch nhịp sẽ gợn. */
    val grid: Float = 0f,
    /** Tùy chọn lõi đi kèm (vd. mgba_color_correction). Người chơi chỉnh tay trong "Tùy chọn giả lập" thì đè lên. */
    val options: Map<String, String> = emptyMap(),
)

@Serializable
data class WebPlayerDef(
    val script: String = "",
    /** Trình chạy nằm trong gói tải khi cần (id trong [MonikaConfig.modules]), vd. "onsyuri" cho ONScripter. */
    val module: String? = null,
)

@Serializable
data class ExternalApp(
    val id: String,
    val name: String,
    val description: String = "",
    val packageNames: List<String> = emptyList(),
    val downloadUrl: String = "",
    val plugins: List<Plugin> = emptyList(),
    val guide: List<String> = emptyList(),
)

@Serializable
data class Plugin(val name: String, val downloadUrl: String = "")

@Serializable
data class DownloadHost(
    val name: String,
    val host: String,
    /** direct | browser */
    val mode: String,
    val pattern: String? = null,
    val directUrl: String? = null,
    /**
     * V193 G2: chỉ tự tải thẳng khi host đã được duyệt. Mặc định false — Pixeldrain chỉ tải khi
     * người dùng chủ động dán link + xác nhận cảnh báo.
     */
    val autoDirect: Boolean = false,
)

/**
 * V135: đoán độ phân giải màn hình game Java (J2ME) khi mở lần đầu.
 * Chỉ dùng cho cấu hình MỚI của J2ME Loader — game đã có `config.json` (kể cả sếp đã chỉnh tay) thì không ghi đè.
 */
@Serializable
data class J2meScreenConfig(
    /** Thuộc tính trong JAD/manifest chứa kích thước game được thiết kế, theo thứ tự ưu tiên. */
    val attributes: List<String> = emptyList(),
    /** Độ phân giải điện thoại J2ME thường gặp ([rộng, cao]); dùng khi jar không khai báo mà có ảnh trùng khớp. */
    val presets: List<List<Int>> = emptyList(),
    /** Số tệp ảnh tối đa đọc trong jar khi đoán. */
    val maxImages: Int = 200,
    /** Số byte đầu mỗi tệp ảnh được đọc (đủ cho header PNG/GIF/JPEG); <= 0 = không đoán theo ảnh. */
    val maxImageBytes: Int = 128 * 1024,
    /** Không đoán được thì dùng kích thước này (mặc định cũ của J2ME Loader). */
    val defaultWidth: Int = 240,
    val defaultHeight: Int = 320,
)


/**
 * G3: 1 bản Việt hóa cho 1 ROM gốc. Chỉ khai báo hash để nhận diện — KHÔNG ghi tên tệp/link tải ROM
 * (luật bảo vệ repo, A65: bản Play không dẫn link ngoài). [patchUrl] rỗng = người chơi tự có tệp vá (mở `.monikapatch`/`.ips`/`.bps`/`.ups`).
 */
@Serializable
data class PatchEntry(
    val id: String,
    /** Tên game hiện cho người chơi, vd "Pokémon Fire Red". */
    val title: String,
    /** Id hệ máy trong `systems` (gba, nes, snes…). */
    val system: String = "",
    /** CRC32 ROM gốc, hex không phân biệt hoa/thường. */
    val romCrc32: String,
    val romSha1: String = "",
    /** Kích thước ROM gốc (byte), sau khi bỏ header SNES 512B/iNES; 0 = không kiểm. */
    val romSize: Long = 0,
    val patchUrl: String = "",
    val patchSha256: String = "",
    /** Phiên bản Việt hóa, vd "1.2". */
    val version: String = "",
    /** Lời nhắn ngắn cho người chơi (không chứa link ROM). */
    val note: String = "",
) {
    /**
     * URL tải patch đã qua kiểm: bản Play ([allowDownload] = false) và URL rỗng/sai → null. Chỉ `https://` và
     * host + đường dẫn nằm trong danh sách cứng của APK (`ALLOWED_DOWNLOAD_HOSTS`, config từ xa không mở rộng được).
     */
    fun safePatchUrl(allowDownload: Boolean): String? {
        if (!allowDownload || patchUrl.isBlank()) return null
        val uri = runCatching { java.net.URI(patchUrl.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) return null
        val host = uri.host?.lowercase() ?: return null
        if (!isAllowedDownloadHost(host) || isRedirectOnlyDownloadHost(host)) return null
        val path = uri.normalize().path.orEmpty()
        if (!isAllowedDownloadPath(host, path) || path.contains("..")) return null
        return patchUrl.trim()
    }
}
