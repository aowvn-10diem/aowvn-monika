package vn.aow.monika.ui.screens.onboarding

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.Importer
import java.io.File

/**
 * "Chọn tệp game" ở màn chào: đưa tệp người chơi chọn vào Thư viện bằng đúng [Importer] mà Thư viện dùng,
 * rồi trả về các game vừa thêm (để hiện nút Chơi) hoặc một câu báo có hướng xử lý.
 */
internal suspend fun importForOnboarding(context: Context, uris: List<Uri>): OnboardingPhase = withContext(Dispatchers.IO) {
    val added = mutableListOf<File>()
    var waiting = false
    var failed = 0
    var full = false
    for (uri in uris) {
        if (full) break // máy hết chỗ: chép tiếp cũng hỏng
        runCatching { Importer.importUri(context, uri, AppGraph.config.current.archivePasswords) }
            .onSuccess { r ->
                full = r.noSpace
                when {
                    r.pending -> waiting = true
                    r.error == null -> added += r.dir
                    else -> failed++
                }
            }
            .onFailure { failed++; full = ArchiveExtractor.isNoSpace(it) }
    }
    val games = runCatching { AppGraph.library.list() }.getOrDefault(emptyList())
    val fresh = games.filter { g -> added.any { it == g.dir } }
    onboardingImportPhase(fresh, waiting, failed, full)
}

/** Kết quả thêm tệp → trạng thái màn chào. Tách riêng để test không cần tệp thật. */
internal fun onboardingImportPhase(fresh: List<vn.aow.monika.library.Game>, waiting: Boolean, failed: Int, full: Boolean = false): OnboardingPhase = when {
    fresh.isNotEmpty() -> OnboardingPhase.Found(fresh)
    full -> OnboardingPhase.Problem("Máy hết chỗ trống nên chưa thêm được game. Xoá bớt tệp hoặc ứng dụng không dùng rồi chọn lại.")
    waiting -> OnboardingPhase.Problem("Game này chia thành nhiều phần. Hãy chọn đủ các phần cùng lúc rồi thử lại.")
    failed > 0 -> OnboardingPhase.Problem("Chưa thêm được tệp này. Kiểm tra lại tệp game (có thể bị hỏng hoặc chưa tải xong) rồi chọn lại.")
    else -> OnboardingPhase.Problem("Chưa thấy game nào trong tệp vừa chọn. Hãy chọn tệp game, ví dụ .gba, .nds, .iso, .jar.")
}
