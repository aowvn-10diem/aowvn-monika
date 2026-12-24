package vn.aow.monika.ui.screens

import android.net.Uri
import android.os.Build
import vn.aow.monika.ui.theme.Spinner
import androidx.compose.runtime.collectAsState
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.onFocusChanged
import vn.aow.monika.ui.theme.LocalGamepadMode
import vn.aow.monika.ui.theme.LocalBottomBarExtra
import vn.aow.monika.ui.theme.LocalFocusMemory
import vn.aow.monika.ui.theme.GamepadHintHeight
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.config.ExternalApp
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameSaveBackup
import vn.aow.monika.library.LibraryDocument
import vn.aow.monika.library.documentViewIntent
import vn.aow.monika.library.GameStorage
import vn.aow.monika.library.ExtractProgress
import vn.aow.monika.library.Importer
import vn.aow.monika.runner.LaunchResult
import vn.aow.monika.ui.theme.ChipBar
import vn.aow.monika.ui.theme.CircleButton
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.EmptyState
import vn.aow.monika.ui.theme.dockContentClearance
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.MonikaHeader
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.SectionTabs
import androidx.compose.runtime.produceState
import vn.aow.monika.library.GameTask
import vn.aow.monika.library.GameTasks
import vn.aow.monika.ui.theme.MonikaMenuSheet
import vn.aow.monika.ui.theme.SheetAction
import vn.aow.monika.ui.theme.SheetChip
import vn.aow.monika.ui.theme.SheetRow

/** Màn "Giả lập": thư viện game trong máy, lọc theo hệ, tiếp tục chơi. */
@Composable
fun LibraryScreen(onSettings: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val c = Monika.colors
    var scanned by remember { mutableStateOf(AppGraph.library.cached) } // null = đang quét lần đầu
    var documents by remember { mutableStateOf(AppGraph.library.cachedDocuments) }
    var documentToDelete by remember { mutableStateOf<LibraryDocument?>(null) }
    // V141: mục Tệp — tệp đang chờ xác nhận xoá (game/tài liệu app quản lý).
    var fileToDelete by remember { mutableStateOf<LibraryFileEntry?>(null) }
    // Bản sao lưu save vừa tạo (nếu có) để người dùng chia sẻ/lưu ra ngoài.
    var backupToShare by remember { mutableStateOf<java.io.File?>(null) }
    val games = scanned.orEmpty()
    var reloadKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var systemFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var systemSheet by rememberSaveable { mutableStateOf(false) }
    var libMenu by rememberSaveable { mutableStateOf(false) }
    // Game đang chọn lưu bằng khóa để khôi phục được sau khi tạo lại.
    var gameMenuKey by rememberSaveable { mutableStateOf<String?>(null) }
    val gameMenu = games.firstOrNull { it.key == gameMenuKey }
    var taskSheet by rememberSaveable { mutableStateOf(false) }
    // Game đang tải / giải nén: mỗi game 1 ô riêng có tiến độ (không còn thanh chung trên đầu).
    val extracting by GameTasks.running.collectAsState()
    val downloading by produceState(emptyList<GameTask>()) {
        while (true) {
            value = withContext(Dispatchers.IO) { GameTasks.downloads(context) }
            // Có lượt tải đang chạy → cập nhật nhanh; không có → hỏi thưa.
            kotlinx.coroutines.delay(if (value.isEmpty()) 4_000 else 1_000)
        }
    }
    val tasks = downloading + extracting.values
    var needApp by remember { mutableStateOf<ExternalApp?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var toDeleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    val toDelete = games.firstOrNull { it.key == toDeleteKey }
    var toExtractKey by rememberSaveable { mutableStateOf<String?>(null) }
    val toExtract = games.firstOrNull { it.key == toExtractKey }
    var password by remember { mutableStateOf("") }
    var pinned by remember { mutableStateOf(AppGraph.prefs.pinnedGames) }
    // V138: Thư viện chia 3 mục Chơi / Đọc / Tệp; mục đang chọn nhớ trong Prefs cho lần mở sau.
    var section by remember { mutableStateOf(LibrarySection.of(AppGraph.prefs.librarySection)) }
    var addSheet by rememberSaveable { mutableStateOf(false) }
    fun selectSection(target: LibrarySection) {
        section = target
        AppGraph.prefs.librarySection = target.key
    }
    // V141: mục Tệp — chỉ dựng từ game + tài liệu app đã nhận diện (không liệt kê thư mục lạ).
    // null = đang dựng danh sách (không nháy "Chưa có tệp nào" rồi mới hiện tệp).
    val fileEntries by produceState<List<LibraryFileEntry>?>(null, section, games, documents, reloadKey) {
        if (section != LibrarySection.FILES) return@produceState
        value = withContext(Dispatchers.IO) { libraryFileEntries(games, documents) }
    }

    val playedTick by AppGraph.prefs.playedTick.collectAsState()
    val infoTick by AppGraph.gameInfo.updated.collectAsState()
    // V132: cấu hình từ xa tăng bản → quét lại danh sách, không cần khởi động lại app.
    val config by AppGraph.config.config.collectAsState()
    val ghepTick by vn.aow.monika.ghep.GhepRequests.completed.collectAsState()
    val firstGhepTick = remember { ghepTick }
    LaunchedEffect(reloadKey, playedTick, ghepTick, config.configVersion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Mở màn lần đầu: dùng chung lượt quét lúc mở app. Vừa thêm/đổi game (reloadKey) hay ghép xong (ghepTick) thì quét mới.
            val listed = withContext(Dispatchers.IO) { AppGraph.library.run { if (reloadKey == 0 && ghepTick == firstGhepTick) listShared() else list() } to AppGraph.library.cachedDocuments }
            documents = listed.second
            scanned = listed.first
            // Tải sẵn lõi giả lập cho các hệ đang có game (ngầm) → bấm Chơi vào game ngay.
            AppGraph.app.let { app -> (app as? vn.aow.monika.MonikaApp)?.scope?.launch(Dispatchers.IO) { AppGraph.cores.prefetch(coreIdsOf(scanned.orEmpty())) } }
            // Tự tìm tên + ảnh cho game chưa có (đọc trong file game, rồi tra aow.vn) — xong thì infoTick đổi → vẽ lại.
            (AppGraph.app as? vn.aow.monika.MonikaApp)?.scope?.launch(Dispatchers.IO) { AppGraph.gameInfo.resolveAll(scanned.orEmpty()) }
        }
    }
    // Có thêm tên/ảnh thì chỉ gắn vào danh sách đang hiện, không quét lại đĩa (thư viện lớn: mỗi lượt quét đọc hàng trăm thư mục).
    LaunchedEffect(infoTick) {
        val named = withContext(Dispatchers.IO) { AppGraph.library.refreshInfo() } ?: return@LaunchedEffect
        scanned = named
        (AppGraph.app as? vn.aow.monika.MonikaApp)?.scope?.launch(Dispatchers.IO) { AppGraph.gameInfo.resolveAll(named) } // tra tiếp phần còn lại
    }

    // Giữ tham chiếu hàm play (khai báo phía dưới) — mảng thường, không phải state, để không gây vẽ lại.
    val playRef = remember { arrayOfNulls<(Game) -> Unit>(1) }

    /** Nhận file vào thư viện. [autoPlay]: mở từ app khác → nhận diện xong thì chạy luôn đúng giả lập. */
    fun importAll(uris: List<android.net.Uri>, autoPlay: Boolean) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch {
            val messages = mutableListOf<String>()
            var added: java.io.File? = null
            for (uri in uris) {
                val taskId = "add:$uri"
                val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Game mới"
                GameTasks.put(GameTask(taskId, name, null, "Đang thêm vào Thư viện", null))
                runCatching {
                    withContext(Dispatchers.IO) {
                        Importer.importUri(context, uri, AppGraph.config.current.archivePasswords, ExtractProgress { p -> GameTasks.put(GameTask(taskId, name, null, "Đang giải nén", p)) })
                    }
                }.also { GameTasks.remove(taskId) }
                    .onSuccess { r ->
                        when {
                            r.pending -> messages += r.error.orEmpty()
                            r.error == null -> { messages += "Đã thêm: ${r.dir.name}"; added = r.dir }
                            else -> messages += "\"${r.dir.name}\" chưa giải nén được: " + r.extractFailureText("Bấm \"Giải nén\" ở game đó để thử lại.")
                        }
                    }
                    .onFailure { messages += vn.aow.monika.ui.UserErrorText.of(it, vn.aow.monika.ui.UserErrorText.Action.ADD_GAME) }
            }
            busy = false
            reloadKey++
            val game = added?.let { d -> withContext(Dispatchers.IO) { AppGraph.library.list().firstOrNull { it.dir == d } } }
            if (autoPlay && uris.size == 1 && game?.system != null) { playRef[0]?.invoke(game); return@launch }
            // Chỉ báo dòng cuối cho mỗi bộ (tránh lặp "đang chờ phần" khi đã đủ).
            val last = messages.lastOrNull().orEmpty()
            if (uris.size == 1 && last.startsWith("Đã thêm")) Toast.makeText(context, last, Toast.LENGTH_SHORT).show()
            else info = messages.distinct().takeLast(4).joinToString("\n\n")
        }
    }

    // Chọn được nhiều file cùng lúc (vd. đủ các phần part1/part2 của 1 game).
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> importAll(uris, autoPlay = false) }
    val storageAsk = rememberStorageWriteAsk() // V212: Android 10 trở xuống hỏi quyền ghi ngay trước lần thêm game đầu

    var scanAccess by remember { mutableStateOf(AppGraph.library.scanner.canScanAll()) }
    var deviceScanning by remember { mutableStateOf(false) }
    var scanDirs by remember { mutableStateOf(0) }
    fun scanDevice() {
        if (deviceScanning) return
        deviceScanning = true
        scope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching { AppGraph.library.scanner.scan(AppGraph.config.current) { d -> scanDirs = d } }.getOrDefault(0)
            }
            deviceScanning = false
            reloadKey++
            Toast.makeText(context, if (n > 0) "Tìm thấy $n game trong máy" else "Không tìm thấy game nào khác trong máy", Toast.LENGTH_SHORT).show()
        }
    }
    fun accessReturned() {
        scanAccess = AppGraph.library.scanner.canScanAll()
        if (scanAccess) scanDevice()
    }
    val settingsAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { accessReturned() }
    val legacyAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { accessReturned() }
    fun requestScanAccess() {
        if (AppGraph.library.scanner.canScanAll()) { accessReturned(); return }
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching { settingsAccess.launch(allFilesAccessIntent(context)) }.onFailure {
                runCatching { settingsAccess.launch(allFilesAccessIntent(context, appSpecific = false)) }.onFailure {
                    Toast.makeText(context, "Không mở được cài đặt quyền. Bạn vẫn có thể thêm game từ máy.", Toast.LENGTH_LONG).show()
                }
            }
        } else {
            legacyAccess.launch(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }
    // Đọc lại quyền mỗi khi quay từ cài đặt Android; chỉ quét khi quyền thực sự đã được cấp.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val sc = AppGraph.library.scanner
            scanAccess = sc.canScanAll()
            if (scanAccess && System.currentTimeMillis() - sc.lastScan > 24 * 3_600_000L) scanDevice()
            kotlinx.coroutines.awaitCancellation()
        }
    }

    // File mở từ app khác ("Mở bằng Aow Monika").
    val pending by AppGraph.pendingImports.collectAsState()
    LaunchedEffect(pending) {
        if (pending.isNotEmpty()) {
            val list = pending
            AppGraph.pendingImports.value = emptyList()
            importAll(list, autoPlay = true)
        }
    }

    val play = rememberGameLaunch { game, r ->
        when (r) {
            is LaunchResult.NeedApp -> needApp = r.app
            is LaunchResult.OpenedApp -> { AppGraph.prefs.markPlayed(game.key); info = "Đã mở ${r.app.name}. Trong app đó, chọn thư mục:\n${r.gamePath}" }
            is LaunchResult.Failed -> info = r.message
            LaunchResult.Started -> AppGraph.prefs.markPlayed(game.key)
            is LaunchResult.NeedExperimentalConfirmation -> Unit // thành phần chung đã giữ lại trước khi gọi callback
        }
    }
    playRef[0] = play

    /** Mở tài liệu bằng ứng dụng đọc có trong máy; thiếu app thì báo rõ thay vì im lặng. */
    fun openDocument(document: LibraryDocument) {
        try {
            context.startActivity(documentViewIntent(context, document))
        } catch (_: android.content.ActivityNotFoundException) {
            info = "Chưa có ứng dụng mở loại tài liệu này. Hãy cài ứng dụng đọc tài liệu rồi thử lại."
        } catch (_: Exception) {
            info = "Chưa mở được tài liệu. Kiểm tra quyền đọc tệp rồi thử lại."
        }
    }

    /** Bấm một dòng ở mục Tệp: game thì chạy, tài liệu (và tệp khác) thì mở bằng ứng dụng phù hợp. */
    fun openFile(entry: LibraryFileEntry) {
        entry.game?.let { play(it); return }
        openDocument(entry.document ?: LibraryDocument(entry.file))
    }

    // Bộ lọc: Tất cả · Chơi gần đây · Chơi thường xuyên · Theo hệ máy (bấm → menu chọn hệ).
    val prefs = AppGraph.prefs
    val systems = games.mapNotNull { it.system?.name }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }
    val byFilter = when (filter) {
        FILTER_RECENT -> games.filter { prefs.lastPlayed(it.key) > 0 }.sortedByDescending { prefs.lastPlayed(it.key) }
        FILTER_FREQUENT -> games.filter { prefs.playCount(it.key) >= 2 || prefs.playTime(it.key) > 10 * 60_000 }
            .sortedWith(compareByDescending<Game> { prefs.playTime(it.key) }.thenByDescending { prefs.playCount(it.key) })
        FILTER_SYSTEM -> games.filter { it.system?.name == systemFilter }
        else -> games
    }
    val arrange = rememberLibraryArrange(games)
    val shown = vn.aow.monika.library.GameSearch.filter(arrange.apply(byFilter), query)
    val lastPlayed = AppGraph.library.lastPlayed(AppGraph.prefs, games)
    // Tải trước: game "Tiếp tục chơi" là game có khả năng được bấm nhất.
    LaunchedEffect(lastPlayed?.key) { lastPlayed?.let { vn.aow.monika.runner.GamePreload.warm(context, it) } }

    // Tay cầm: khung chọn bắt đầu ở nội dung trang; LB/RB, Y, X xử lý ở cả cột.
    val gamepad = LocalGamepadMode.current
    val focus = rememberLibraryFocus(section, loaded = scanned != null)
    Screen {
      CompositionLocalProvider(
          LocalBottomBarExtra provides if (gamepad) GamepadHintHeight else 0.dp,
          LocalFocusMemory provides focus.memory,
      ) {
      Column(
          Modifier.fillMaxSize().onFocusChanged { focus.within = it.hasFocus }.libraryGamepadKeys(
              section, ::selectSection, onAdd = { addSheet = true },
              onTasks = if (tasks.isEmpty()) null else ({ taskSheet = true }),
          ),
      ) {
        // Mọi nút của Thư viện gom vào 1 menu popup (cùng kiểu menu trung tâm).
        Column(Modifier.focusRequester(focus.top).focusGroup()) {
            LibraryTopBar(
                subtitle = when {
                    scanned == null -> "Đang quét…"
                    deviceScanning -> "Đang quét máy… ($scanDirs thư mục)"
                    else -> "${games.size} game trong máy" + if (documents.isNotEmpty()) " · ${documents.size} tài liệu" else ""
                },
                section = section, onSection = ::selectSection,
                onMenu = { libMenu = true }, onAdd = { addSheet = true },
                left = { vn.aow.monika.donate.DonationButton() },
            )
        }
        // Giải thích quyền đọc bộ nhớ một lần; nút cấp quyền nằm trong "+ Thêm".
        LibraryStorageAccess(scanAccess, AppGraph.prefs, ::requestScanAccess, onManual = { storageAsk { picker.launch(arrayOf("*/*")) } })
        Box(Modifier.weight(1f).focusRequester(focus.page).focusGroup()) {
            if (section == LibrarySection.PLAY) LibraryPlayPage(
                LibraryPlayState(
                    loaded = scanned != null, games = games, shown = shown, lastPlayed = lastPlayed,
                    query = query, filter = filter, systemFilter = systemFilter,
                    lockedCount = if (scanAccess) 0 else games.count { it.locked }, hasTasks = tasks.isNotEmpty(),
                    arrange = arrange,
                ),
                LibraryPlayActions(
                    onQuery = { query = it }, onFilter = { filter = it }, onPickSystem = { systemSheet = true },
                    onPlay = { play(it) }, onExtract = { password = ""; toExtractKey = it.key },
                    onMenu = { vn.aow.monika.runner.GamePreload.warm(context, it); gameMenuKey = it.key },
                    onRedownload = { redownload(context, it) }, onRequestAccess = ::requestScanAccess,
                    onAddGame = { addSheet = true },
                ),
                lockedHint = "Do gỡ app rồi cài lại nên Android chặn đọc game cũ. Không cần tải lại.", lockedAction = "Cấp quyền",
                emptyMessage = "Tải game ở tab Game, hoặc thêm file (.zip .rar .7z .nds .gba .iso…) có sẵn trong máy.",
            )
            // Mục Đọc: dùng danh sách tài liệu sẵn có (LibraryDocuments), chưa có thì hiện trạng thái rỗng.
            if (section == LibrarySection.READ) LibraryReadPage(documents,
                onOpen = ::openDocument,
                onDelete = { documentToDelete = it },
                hasTasks = tasks.isNotEmpty(),
            )
            // Mục Tệp: game + tài liệu app quản lý, bấm để mở đúng hành động.
            if (section == LibrarySection.FILES) {
                val entries = fileEntries
                if (entries == null) Box(Modifier.fillMaxWidth().height(240.dp), Alignment.Center) { Spinner() }
                else LibraryFilesPage(
                    entries = entries,
                    onOpen = ::openFile,
                    onDelete = { fileToDelete = it },
                    hasTasks = tasks.isNotEmpty(),
                    onAdd = { addSheet = true },
                    onRequestAccess = if (scanAccess) null else ::requestScanAccess,
                )
            }
        }
      }

        LibraryTaskBar(tasks, { taskSheet = true }, Modifier.align(Alignment.BottomCenter).padding(bottom = dockContentClearance()))
      }
        LibraryHintBar(hasTasks = tasks.isNotEmpty())

        // ---- Menu popup (cùng thiết kế menu trung tâm) ----
        MonikaMenuSheet(
            systemSheet, { systemSheet = false }, emptyList(),
            title = "Chọn hệ máy", subtitle = "${systems.size} hệ máy trong Thư viện",
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    systems.forEach { (name, count) ->
                        SheetRow(
                            name + (if (games.any { it.system?.name == name && gameIsExperimental(it) }) " · Thử nghiệm" else ""),
                            subtitle = "$count game", icon = R.drawable.ic_fluent_xbox_controller_24_regular,
                            trailing = if (filter == FILTER_SYSTEM && systemFilter == name) ({ SheetChip("Đang xem", true) {} }) else null,
                            onClick = { systemFilter = name; filter = FILTER_SYSTEM; systemSheet = false },
                        )
                    }
                }
            },
        )
        MonikaMenuSheet(
            libMenu, { libMenu = false },
            title = "Thư viện", subtitle = "${games.size} game · ${systems.size} hệ máy",
            actions = listOf(
                SheetAction("Cài đặt giả lập", R.drawable.ic_fluent_settings_24_regular, onClick = onSettings),
                SheetAction("Tải lại danh sách", R.drawable.ic_fluent_arrow_clockwise_24_regular) { reloadKey++ },
            ),
        )
        // Một cửa duy nhất để đưa game/tài liệu vào Thư viện (dùng lại picker + scanner sẵn có).
        LibraryAddSheet(
            addSheet, { addSheet = false }, scanAccess, deviceScanning,
            onPickFiles = { storageAsk { picker.launch(arrayOf("*/*")) } },
            onScanDevice = ::scanDevice,
            onRequestAccess = ::requestScanAccess,
        )
        GameMenuSheet(gameMenu, { gameMenuKey = null }, pinned,
            onPatched = { reloadKey++ },
            onRequestAccess = ::requestScanAccess,
            onPlay = { play(it) },
            onExtract = { password = ""; toExtractKey = it.key },
            onDelete = { toDeleteKey = it.key },
            onTogglePin = { g ->
                pinned = if (g.key in pinned) pinned - g.key else pinned + g.key
                AppGraph.prefs.pinnedGames = pinned
                Toast.makeText(context, if (g.key in pinned) "Đã giữ lại: không tự dọn game này" else "Đã bỏ giữ lại", Toast.LENGTH_SHORT).show()
            },
        )
        LibraryTaskSheet(taskSheet, tasks) { taskSheet = false }
        LibraryFilterSheet(
            arrange, systems, system = systemFilter.takeIf { filter == FILTER_SYSTEM },
            onSystem = { name -> systemFilter = name; filter = if (name == null) FILTER_ALL else FILTER_SYSTEM },
            onClear = { arrange.clear(); filter = FILTER_ALL; systemFilter = null },
            resultCount = shown.size,
        )
    }

    needApp?.let { app ->
        AlertDialog(
            onDismissRequest = { needApp = null },
            confirmButton = { DarkButton("Đóng", { needApp = null }) },
            title = { Text("Cần cài ${app.name}", style = Monika.type.sectionTitle) },
            text = { ExternalAppDetails(app, installed = false) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
    // V141: xoá an toàn — chỉ xoá thứ app quản lý, sao lưu save trước khi xoá game [A54].
    fileToDelete?.let { entry ->
        val game = entry.game
        val document = entry.document
        val external = game?.external == true
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = {
                Text(
                    when {
                        external -> "Ẩn khỏi Thư viện?"
                        game != null -> "Xoá game?"
                        else -> "Xoá tài liệu?"
                    },
                    style = Monika.type.cardTitle,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        external -> Text(
                            "Chỉ ẩn \"${entry.name}\" khỏi danh sách. Tệp game trong máy và save không bị xoá.",
                            style = Monika.type.body, color = c.textSecondary,
                        )
                        game != null -> {
                            Text(
                                "Sẽ xoá: thư mục game \"${entry.name}\" (${formatFileSize(entry.sizeBytes)}) trong kho Monika.",
                                style = Monika.type.body, color = c.text,
                            )
                            Text(
                                "Được giữ lại: save của giả lập và mọi thư mục khác trong kho. " +
                                    "Toàn bộ thư mục game (mọi tệp, kể cả save đuôi lạ) được sao lưu vào ${GameSaveBackup.DIR} trước khi xoá.",
                                style = Monika.type.caption, color = c.textSecondary,
                            )
                        }
                        else -> {
                            Text(
                                "Sẽ xoá: tệp \"${entry.name}\" (${formatFileSize(entry.sizeBytes)}).",
                                style = Monika.type.body, color = c.text,
                            )
                            Text(
                                "Được giữ lại: các tệp khác trong thư mục, save và mọi thư mục khác trong kho.",
                                style = Monika.type.caption, color = c.textSecondary,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                GradientButton(if (external) "Ẩn" else "Xoá", {
                    fileToDelete = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            when {
                                game != null -> deleteGameWithSaveBackup(context, game)
                                document != null -> deleteDocumentFile(document)
                                else -> FileDeleteResult(false, null, "Không xác định được tệp để xoá.")
                            }
                        }
                        info = result.message
                        backupToShare = result.backup
                        reloadKey++
                    }
                }, height = 44.dp)
            },
            dismissButton = { DarkButton("Hủy", { fileToDelete = null }) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
    documentToDelete?.let { document ->
        AlertDialog(
            onDismissRequest = { documentToDelete = null },
            title = { Text("Xóa tài liệu?", style = Monika.type.cardTitle) },
            text = { Text("Xóa \"${document.name}\" khỏi máy. Các tệp khác trong thư mục được giữ lại.", style = Monika.type.body, color = c.text) },
            confirmButton = { GradientButton("Xóa", {
                documentToDelete = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { AppGraph.library.deleteDocument(document) }
                    if (!ok) info = "Chưa xóa được tài liệu. Kiểm tra quyền đọc tệp rồi thử lại."
                    reloadKey++
                }
            }, height = 44.dp) },
            dismissButton = { DarkButton("Hủy", { documentToDelete = null }) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
    info?.let { text ->
        AlertDialog(
            onDismissRequest = { info = null; backupToShare = null },
            confirmButton = {
                GradientButton("OK", { info = null; backupToShare = null }, height = 44.dp)
            },
            // Bản sao lưu nằm trong filesDir: cho người dùng gửi/lưu ra ngoài (Drive, Zalo, Files…).
            dismissButton = backupToShare?.let { file ->
                { DarkButton("Chia sẻ bản sao lưu", { shareBackup(context, file)?.let { info = it } }) }
            },
            text = { Text(text, style = Monika.type.body, color = c.text) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
    toExtract?.let { game ->
        AlertDialog(
            onDismissRequest = { toExtractKey = null },
            title = { Text("Giải nén \"${game.name}\"", style = Monika.type.cardTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nhập mật khẩu nếu có (thường ghi cuối bài). App đã tự thử mật khẩu quen dùng của AowVN.", style = Monika.type.body, color = c.textSecondary)
                    OutlinedTextField(password, { password = it }, label = { Text("Mật khẩu") }, singleLine = true, shape = Radius.small)
                }
            },
            confirmButton = {
                GradientButton("Giải nén", {
                    val target = game
                    toExtractKey = null
                    busy = true
                    val taskId = "extract:${target.key}"
                    GameTasks.put(GameTask(taskId, target.name, target.meta?.cover, "Đang giải nén", null))
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            Importer.extractInPlace(target.dir, listOf(password) + AppGraph.config.current.archivePasswords, ExtractProgress { p -> GameTasks.progress(taskId, p) }, context.applicationContext)
                        }
                        GameTasks.remove(taskId)
                        busy = false
                        if (r.error == null) Toast.makeText(context, "Giải nén xong", Toast.LENGTH_SHORT).show() else info = r.error
                        reloadKey++
                    }
                }, height = 44.dp)
            },
            dismissButton = { DarkButton("Hủy", { toExtractKey = null }) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
    toDelete?.let { game ->
        AlertDialog(
            onDismissRequest = { toDeleteKey = null },
            title = { Text(if (game.external) "Ẩn khỏi Thư viện?" else "Xóa game?", style = Monika.type.cardTitle) },
            text = {
                Text(
                    if (game.external) "Ẩn \"${game.name}\" khỏi Thư viện. File game trong máy KHÔNG bị xóa:\n${game.entry?.path}"
                    else "Xóa \"${game.name}\" khỏi máy. Dữ liệu lưu game vẫn giữ.",
                    style = Monika.type.body, color = c.textSecondary,
                )
            },
            confirmButton = {
                GradientButton(if (game.external) "Ẩn" else "Xóa", {
                    toDeleteKey = null
                    scanned = scanned?.filterNot { it.key == game.key } // Ẩn ngay, không chờ quét lại.
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { AppGraph.library.delete(game) }
                        if (!ok) info = "Chưa xóa hết \"${game.name}\": một số file do lần cài app trước tạo ra nên Android không cho xóa.\n\n" +
                            "Cấp quyền \"Truy cập mọi tệp\" (thẻ đầu Thư viện) rồi xóa lại, hoặc xóa thư mục bằng trình quản lý file:\n${game.dir.absolutePath}"
                        reloadKey++
                    }
                }, height = 44.dp)
            },
            dismissButton = { DarkButton("Hủy", { toDeleteKey = null }) },
            containerColor = c.surface, shape = Radius.large,
        )
    }
}
