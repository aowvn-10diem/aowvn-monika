package vn.aow.monika.ui.screens

import vn.aow.monika.ui.theme.StatusBarCover
import androidx.compose.runtime.LaunchedEffect
import vn.aow.monika.ui.theme.MonikaWordmark
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import vn.aow.monika.feed.Thumbs
import vn.aow.monika.community.Community
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.feed.Post
import vn.aow.monika.ui.Routes
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.pressable
import vn.aow.monika.ui.theme.primaryGradient
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.aow.monika.library.Game

/** Số bài tải thêm ngoài thẻ lớn và "Mới đăng" để "Hôm nay chơi gì" có bài mà chọn, vẫn trong một lượt gọi. */
private const val DAILY_POOL = 15

@Composable
fun HomeScreen(onOpenPost: (Post) -> Unit, onGo: (String) -> Unit) {
    val context = LocalContext.current
    // [A109] bản chính chủ bật sẵn bài viết, bản khác mặc định tắt (V193 G1); bật/tắt ngay trên màn, không cần vào Cài đặt.
    var feedOn by remember { mutableStateOf(AppGraph.feedEnabled) }
    // V212: quyền thông báo xin lúc người chơi bật bài viết, không xin lúc mở app.
    val askNotifications = rememberNotificationAsk()
    val cfg by AppGraph.config.config.collectAsState()
    val home = cfg.home
    val prefs = AppGraph.prefs

    // Sống cùng Trang chủ: sang màn khác rồi quay lại không tải lại, chỗ đang cuộn giữ nguyên.
    val feed: HomeFeed = viewModel { HomeFeed() }
    val maxAge = home.refreshMinutes * 60_000L
    val loadHome = {
        val app = context.applicationContext
        feed.load(HOME_KEY, null, home.heroCount + home.shelfSize + DAILY_POOL, maxAge) { fresh ->
            feed.retryFailed() // Mạng đã có lại → các kệ từng hỏng được thử lại.
            vn.aow.monika.ui.Inbox.tick.value++ // Có bài mới → chấm đỏ trên nút Menu.
            prefetchImages(app, fresh, home.heroCount, home.shelfSize)
        }
    }
    LaunchedEffect(Unit) { feed.retryFailed() }

    // Thư viện quét ở nền; chơi xong (playedTick) thì tính lại.
    val playedTick by prefs.playedTick.collectAsState()
    val scanned by produceState<List<Game>?>(null, playedTick) {
        value = withContext(Dispatchers.IO) { runCatching { AppGraph.library.listShared() }.getOrNull() }
    }
    val games = scanned.orEmpty()
    val continueGame = remember(scanned, playedTick) {
        scanned?.let { AppGraph.library.lastPlayed(prefs, it) } ?: AppGraph.library.lastPlayed(prefs)
    }
    val sections = remember(home, scanned, playedTick, cfg.systems) { orderSections(home.sections, games, cfg.systems, prefs::playCount) }
    val unplayed = remember(scanned, playedTick, home) { unplayedGames(games, prefs::playCount, prefs::lastPlayed, home.shelfSize) }

    val latest = feed.list(HOME_KEY)
    val today = remember { System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / 86_400_000L } }
    val shift = feed.dailyShift
    val daily = remember(latest.posts, shift, home, today) {
        val posts = latest.posts.orEmpty()
        val labels = home.sections.filter { it.type == "shelf" }.map { it.label }.toSet()
        dailyPick(posts, labels, posts.take(home.heroCount + home.shelfSize).map { it.id }.toSet(), today, shift)
    }

    val launchGame = rememberGameLaunch { g, result ->
        if (result == vn.aow.monika.runner.LaunchResult.Started) prefs.markPlayed(g.key)
        else onGo(Routes.EMULATOR)
    }

    val ui = HomeUi(
        sections = sections, feedOn = feedOn, heroCount = home.heroCount, shelfSize = home.shelfSize, maxShelves = home.maxShelves,
        home = latest, shelf = { feed.list(shelfKey(it)) }, continueGame = continueGame, unplayed = unplayed,
        daily = daily, channels = cfg.community.shown(),
    )
    val actions = HomeActions(
        openPost = onOpenPost,
        openShelf = { label -> GamesFilter.request(label); onGo(Routes.GAMES) },
        openLibrary = { onGo(Routes.EMULATOR) },
        playGame = { launchGame(it) },
        openGame = { openGamePage(context, it) },
        nextDaily = { feed.dailyShift++ },
        openChannel = { Community.open(context, it.url) },
        loadHome = loadHome,
        loadShelf = { label -> feed.load(shelfKey(label), label, home.shelfSize, maxAge) },
    )
    val slots = HomeSlots(
        header = {
            // Header gọn: logo Monika bên trái, ủng hộ và avatar bên phải (menu + thông báo nằm ở nút Menu dưới đáy).
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { MonikaWordmark(Modifier.height(44.dp)) }
                vn.aow.monika.donate.DonationButton()
                Spacer(Modifier.width(8.dp))
                AvatarButton(onGo)
            }
        },
        // [A78] V154: bản bị đóng gói lại bằng khóa khác → cảnh báo đỏ (chỉ cảnh báo, vẫn chạy được).
        warning = { OfficialBuildWarning(vn.aow.monika.security.OfficialCertPin.OFFICIAL_APK_CERT_SHA256, OFFICIAL_BUILD_WARNING) },
        feedNotice = {
            if (!feedOn) FeedOff { AppGraph.setFeedEnabled(true); feedOn = true; askNotifications() }
            else FeedStatus(false) { feed.retry(HOME_KEY); feed.retryFailed(); loadHome() }
        },
        support = { SupportStrip() },
        checkin = { CheckinStrip() },
        chips = { SystemChips { label -> GamesFilter.request(label); onGo(Routes.GAMES) } },
        notify = { NewPostNotifyCard() },
    )

    Screen { HomeContent(ui, actions, slots, vn.aow.monika.ui.theme.dockContentClearance()); StatusBarCover() }
}

internal const val HOME_KEY = "home"

/** Tải trước ảnh (thẻ lớn + bìa "Mới đăng") vào bộ đệm → vuốt thẻ / mở bài hiện ảnh ngay. */
private fun prefetchImages(context: android.content.Context, posts: List<Post>, heroCount: Int, shelfSize: Int) {
    val loader = coil.Coil.imageLoader(context)
    posts.take(heroCount).forEach { loader.enqueue(coil.request.ImageRequest.Builder(context).data(Thumbs.hero(it.thumbnail)).build()) }
    posts.drop(heroCount).take(shelfSize).forEach { loader.enqueue(coil.request.ImageRequest.Builder(context).data(Thumbs.cover(it.thumbnail)).build()) }
}

/** "Game NDS Việt Hóa" → "NDS". */
fun shortLabel(label: String): String =
    label.removePrefix("Game ").removeSuffix(" Việt Hóa").removeSuffix(" Việt Hoá").ifBlank { label }

/** "2026-09-03T05:49:26..." → "03/09/2026". */
fun formatDate(iso: String): String =
    iso.take(10).split("-").takeIf { it.size == 3 }?.let { (y, m, d) -> "$d/$m/$y" } ?: iso

/** Avatar góc phải: ảnh tài khoản AowVN (đã đăng nhập) hoặc emoji 3D. Bấm → tài khoản / đăng nhập. */
@Composable
private fun AvatarButton(onGo: (String) -> Unit) {
    val session by AppGraph.account.session.collectAsState()
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).clip(Radius.pill).background(primaryGradient()).padding(2.dp).clip(Radius.pill)
            .background(Monika.colors.surface)
            .pressable(interaction, {
                if (session != null) onGo(Routes.SETTINGS)
                else (context as? android.app.Activity)?.let { AppGraph.account.startLogin(it) }
            }),
        contentAlignment = Alignment.Center,
    ) {
        val photo = session?.photo?.takeIf { it.isNotBlank() }
        if (photo != null) AsyncImage(photo, session?.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(Radius.pill))
        else androidx.compose.foundation.Image(painterResource(R.drawable.fluent3d_smiling_face), "Đăng nhập", Modifier.size(34.dp))
    }
}
