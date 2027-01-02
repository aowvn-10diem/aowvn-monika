package vn.aow.monika.ui.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.library.Game
import vn.aow.monika.runner.LaunchResult
import vn.aow.monika.ui.screens.rememberGameLaunch
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.GamepadHintBar
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Illustration
import vn.aow.monika.ui.theme.LocalGamepadMode
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaDialog
import vn.aow.monika.ui.theme.MonikaIcon
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.SoftPillButton
import vn.aow.monika.ui.theme.isLargeText
import vn.aow.monika.ui.theme.rememberGamepadMode

/** Trạng thái màn chào (V212): mới mở, đang làm, đã có game để chơi, hoặc có chuyện cần báo. */
sealed interface OnboardingPhase {
    data object Start : OnboardingPhase
    data class Working(val message: String) : OnboardingPhase
    data class Found(val games: List<Game>) : OnboardingPhase
    data class Problem(val message: String) : OnboardingPhase
}

/** Phần khác nhau giữa hai bản: nút chính (GitHub tìm cả máy, Play mở trình chọn tệp) và nút phụ. */
data class OnboardingActions(
    val primaryLabel: String,
    @DrawableRes val primaryIcon: Int,
    /** Câu nói trước điều sắp xảy ra khi bấm nút chính (vd. vì sao Android hỏi quyền). */
    val primaryNote: String,
    val onPrimary: () -> Unit,
    /** Dòng thứ ba của phần giới thiệu: bắt đầu thế nào. */
    val startTip: String,
    val secondaryLabel: String? = null,
    val onSecondary: (() -> Unit)? = null,
)

/** Thứ tự quyết định có hiện màn chào: đã qua rồi hoặc mở từ nơi khác thì không; còn lại chỉ hiện khi máy chưa có game. */
internal fun onboardingStart(done: Boolean, skip: Boolean): Boolean? = if (done || skip) false else null

/**
 * Cửa vào app: lần đầu mở (chưa có game nào) hiện [onboarding]; xong thì vào [content] và không bao giờ hiện lại.
 * [skip]: mở từ thông báo, tệp từ app khác… thì vào thẳng nội dung, lần sau mới chào.
 * Người dùng cũ đã có game: ghi là đã chào, vào thẳng như trước.
 */
@Composable
fun OnboardingGate(
    skip: Boolean,
    onboarding: @Composable (onDone: (openLibrary: Boolean) -> Unit) -> Unit,
    onOpenLibrary: () -> Unit = {},
    /** Máy đã có game chưa (đọc trên luồng IO). Mặc định hỏi Thư viện; test truyền giá trị cố định. */
    hasGames: () -> Boolean = { AppGraph.library.listShared().isNotEmpty() },
    content: @Composable () -> Unit,
) {
    val prefs = AppGraph.prefs
    var show by rememberSaveable { mutableStateOf(onboardingStart(prefs.onboardingDone, skip)) }
    LaunchedEffect(show) {
        if (show != null) return@LaunchedEffect
        val owned = withContext(Dispatchers.IO) { runCatching { hasGames() }.getOrDefault(false) }
        if (owned) prefs.onboardingDone = true
        show = !owned
    }
    when (show) {
        null -> Screen {}
        true -> onboarding { openLibrary ->
            prefs.onboardingDone = true
            show = false
            if (openLibrary) onOpenLibrary()
        }
        else -> content()
    }
}

/**
 * Bấm "Chơi" ở màn chào: dùng đúng cửa mở game của Thư viện ([rememberGameLaunch]).
 * Game chạy → [onStarted]; còn lại báo một câu có hướng xử lý qua [onProblem].
 */
@Composable
internal fun rememberOnboardingLaunch(onStarted: () -> Unit, onProblem: (String) -> Unit): (Game) -> Unit =
    rememberGameLaunch { game, r ->
        when (r) {
            LaunchResult.Started -> { AppGraph.prefs.markPlayed(game.key); onStarted() }
            is LaunchResult.OpenedApp -> {
                AppGraph.prefs.markPlayed(game.key)
                onProblem("Đã mở ${r.app.name}. Trong app đó, chọn thư mục:\n${r.gamePath}")
            }
            is LaunchResult.NeedApp -> onProblem("Game này cần cài thêm ${r.app.name}. Vào Thư viện, mở trang game để xem cách cài.")
            is LaunchResult.Failed -> onProblem(r.message)
            is LaunchResult.NeedExperimentalConfirmation -> Unit // hộp xác nhận đã hiện trong rememberGameLaunch
        }
    }

/** Số game liệt kê ở màn chào; phần còn lại nằm trong Thư viện. */
internal const val ONBOARDING_MAX_GAMES = 20

/**
 * Màn chào lần đầu: Aow Monika là gì, game lấy từ đâu, một nút chính. Có game rồi thì mỗi game một nút "Chơi".
 * Dọc: một cột cuộn. Ngang (≥ 600dp): giới thiệu bên trái, nút và danh sách bên phải, mỗi bên tự cuộn.
 * Tay cầm: mọi nút nhận khung chọn, D-pad đi hết, A bấm, B = Để sau.
 */
@Composable
fun OnboardingScreen(
    phase: OnboardingPhase,
    actions: OnboardingActions,
    onPlay: (Game) -> Unit,
    onFinish: () -> Unit,
    gamepad: Boolean = rememberGamepadMode(),
) {
    val primaryFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val found = phase as? OnboardingPhase.Found
    BackHandler { onFinish() }
    // Khung chọn bắt đầu ở nút người chơi cần bấm tiếp: nút chính, hoặc "Chơi" của game đầu tiên.
    LaunchedEffect(phase, gamepad) {
        runCatching { if (found != null && found.games.isNotEmpty()) playFocus.requestFocus() else primaryFocus.requestFocus() }
    }
    CompositionLocalProvider(LocalGamepadMode provides gamepad) {
        Screen {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().testTag("onboarding")) {
                val side = maxWidth > maxHeight && maxWidth >= 600.dp
                val short = maxHeight < 480.dp
                val bottom = if (gamepad) 56.dp else 16.dp
                if (side) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = bottom),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) { OnboardingIntro(actions.startTip, compact = short, points = true) }
                        Column(
                            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = bottom),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) { OnboardingActionsColumn(phase, actions, onPlay, onFinish, primaryFocus, playFocus) }
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Đã có game thì rút gọn giới thiệu để danh sách nằm ngay trên màn.
                        // Chữ phóng to: phần giới thiệu dài hơn một màn, nên nút chính đứng trước để thấy ngay.
                        val actionsFirst = isLargeText() && found == null
                        OnboardingIntro(actions.startTip, compact = short || found != null || actionsFirst, points = found == null && !actionsFirst)
                        OnboardingActionsColumn(phase, actions, onPlay, onFinish, primaryFocus, playFocus)
                        if (actionsFirst) OnboardingPoints(actions.startTip, compact = true)
                    }
                }
                if (gamepad) GamepadHintBar(
                    listOf("A" to "Chọn", "B" to "Để sau"),
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.OnboardingIntro(startTip: String, compact: Boolean, points: Boolean) {
    val c = Monika.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Illustration(R.drawable.monika_logo, Modifier.size(if (compact) 48.dp else 72.dp))
        Column(Modifier.weight(1f)) {
            Text("Chào bạn đến với Aow Monika", style = if (compact) Monika.type.cardTitle else Monika.type.pageTitle, color = c.text)
            Text("Chơi game của bạn ngay trên điện thoại.", style = Monika.type.body, color = c.textSecondary)
        }
    }
    if (points) OnboardingPoints(startTip, compact)
}

@Composable
private fun OnboardingPoints(startTip: String, compact: Boolean) {
    OnboardingPoint(R.drawable.fluent3d_joystick, "Aow Monika là gì?", "Một app chơi được nhiều loại game: máy cầm tay, máy chơi game cũ, game Java, game web.", compact)
    OnboardingPoint(R.drawable.fluent3d_file_folder, "Game lấy từ đâu?", "Bạn dùng tệp game của chính mình, ví dụ trong thư mục Tải xuống. Monika không kèm sẵn game.", compact)
    OnboardingPoint(R.drawable.fluent3d_sparkles, "Bắt đầu thế nào?", startTip, compact)
}

@Composable
private fun OnboardingPoint(@DrawableRes image: Int, title: String, text: String, compact: Boolean) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth(), shape = Radius.medium, padding = androidx.compose.foundation.layout.PaddingValues(if (compact) 10.dp else 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Illustration(image, Modifier.size(if (compact) 32.dp else 40.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Monika.type.bodyStrong, color = c.text)
                Text(text, style = Monika.type.caption, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun ColumnScope.OnboardingActionsColumn(
    phase: OnboardingPhase,
    actions: OnboardingActions,
    onPlay: (Game) -> Unit,
    onFinish: () -> Unit,
    primaryFocus: FocusRequester,
    playFocus: FocusRequester,
) {
    val c = Monika.colors
    when (phase) {
        is OnboardingPhase.Found -> {
            val games = phase.games
            val title = if (games.size == 1) "Có 1 game sẵn sàng" else "Có ${games.size} game sẵn sàng"
            // "Vào Thư viện" nằm trên danh sách: máy có nhiều game thì không phải cuộn hết mới thấy.
            if (isLargeText()) {
                Text(title, style = Monika.type.sectionTitle, color = c.text)
                DarkButton("Vào Thư viện", onFinish, Modifier.fillMaxWidth())
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = Monika.type.sectionTitle, color = c.text, modifier = Modifier.weight(1f))
                DarkButton("Vào Thư viện", onFinish)
            }
            Text("Bấm Chơi để vào game ngay. Mọi game đều nằm trong Thư viện.", style = Monika.type.caption, color = c.textSecondary)
            games.take(ONBOARDING_MAX_GAMES).forEachIndexed { i, game ->
                OnboardingGameRow(game, { onPlay(game) }, if (i == 0) Modifier.focusRequester(playFocus) else Modifier)
            }
            if (games.size > ONBOARDING_MAX_GAMES) Text(
                "Và ${games.size - ONBOARDING_MAX_GAMES} game khác trong Thư viện.", style = Monika.type.caption, color = c.textSecondary,
            )
            actions.secondaryLabel?.let { label -> SoftPillButton(label, { actions.onSecondary?.invoke() }, R.drawable.ic_fluent_folder_add_24_regular) }
        }
        else -> {
            when (phase) {
                is OnboardingPhase.Working -> Text(phase.message, style = Monika.type.bodyStrong, color = c.text, modifier = Modifier.testTag("onboarding-working"))
                is OnboardingPhase.Problem -> MonikaCard(Modifier.fillMaxWidth(), shape = Radius.medium) {
                    Text(phase.message, style = Monika.type.body, color = c.text)
                }
                else -> Unit
            }
            GradientButton(
                actions.primaryLabel, actions.onPrimary,
                Modifier.fillMaxWidth().focusRequester(primaryFocus),
                icon = actions.primaryIcon, enabled = phase !is OnboardingPhase.Working,
            )
            Text(actions.primaryNote, style = Monika.type.caption, color = c.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                actions.secondaryLabel?.let { label -> SoftPillButton(label, { actions.onSecondary?.invoke() }, R.drawable.ic_fluent_folder_add_24_regular) }
                SoftPillButton("Để sau", onFinish)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun OnboardingGameRow(game: Game, onPlay: () -> Unit, playModifier: Modifier) {
    val c = Monika.colors
    MonikaCard(Modifier.fillMaxWidth(), shape = Radius.medium, padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MonikaIcon(R.drawable.ic_fluent_games_24_regular, null, Modifier.size(24.dp), tint = c.textSecondary)
            Column(Modifier.weight(1f)) {
                Text(game.name, style = Monika.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(game.system?.name ?: "Chưa rõ loại game", style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.widthIn(min = 96.dp)) {
                GradientButton("Chơi", onPlay, playModifier, icon = R.drawable.ic_fluent_play_24_filled, height = 44.dp, horizontalPadding = 16.dp)
            }
        }
    }
}

/** Hộp báo một câu khi bấm Chơi mà game chưa chạy được: đóng, hoặc vào Thư viện để xem tiếp. */
@Composable
fun OnboardingNotice(message: String?, onDismiss: () -> Unit, onOpenLibrary: () -> Unit) {
    message ?: return
    MonikaDialog(
        onDismissRequest = onDismiss,
        title = "Chưa vào được game",
        confirm = { GradientButton("Vào Thư viện", onOpenLibrary, height = 52.dp) },
        dismiss = { DarkButton("Đóng", onDismiss) },
    ) { Text(message, style = Monika.type.body, color = Monika.colors.textSecondary) }
}
