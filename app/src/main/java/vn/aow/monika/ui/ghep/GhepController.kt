package vn.aow.monika.ui.ghep

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import vn.aow.monika.ghep.GhepRequests
import kotlinx.coroutines.launch

/**
 * Máy trạng thái của luồng ghép. Không giữ Context/Activity: [scope] do màn hình cấp (rememberCoroutineScope hoặc viewModelScope).
 * Mọi chuyển trạng thái đi qua đây để test được bằng [GhepEngine] giả.
 */
class GhepController(private val engine: GhepEngine, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<GhepState>(GhepState.Idle)
    val state: StateFlow<GhepState> = _state.asStateFlow()

    private val extraRoots = mutableListOf<Uri>()
    private var job: Job? = null
    private var lastEntry: vn.aow.monika.config.PatchEntry? = null

    /** Mở gói patch → đọc → quét ROM. [label] là tên tệp hiện trong lúc đọc. */
    fun open(source: Uri, label: String = "") {
        lastEntry = null
        extraRoots.clear()
        run {
            _state.value = GhepState.Reading(label)
            val info = engine.open(source)
            scan(info)
        }
    }

    /** G4a/G3: mở từ lời mời (gói Pack hoặc thông báo "có bản Việt hóa"). */
    fun openEntry(entry: vn.aow.monika.config.PatchEntry) {
        lastEntry = entry
        extraRoots.clear()
        run {
            _state.value = GhepState.Reading(entry.title)
            scan(engine.openEntry(entry))
        }
    }

    /** Mở lại lời mời vừa lỗi (thường do mất mạng lúc tải bản vá). */
    fun retry() {
        if ((_state.value as? GhepState.Invalid)?.retry == true) lastEntry?.let(::openEntry)
    }

    /** Người chơi chọn thêm thư mục (SAF) rồi quét lại cùng gói patch. */
    fun addFolderAndRescan(folder: Uri) {
        val info = infoOrNull() ?: return
        if (folder !in extraRoots) extraRoots += folder
        run(failInfo = info) { scan(info) }
    }

    /**
     * Người chơi chọn thẳng một tệp (ROM hoặc tệp nén chứa ROM). Tệp không dùng được thì ở lại màn chọn kèm lý do,
     * và bỏ khỏi danh sách quét để lần "Quét lại" sau không vấp lại.
     */
    fun addFileAndRescan(file: Uri) {
        val info = infoOrNull() ?: return
        if (file !in extraRoots) extraRoots += file
        run(failInfo = info) {
            try {
                scan(info, note = PICKED_NOT_MATCH)
                if (_state.value is GhepState.NeedRom) extraRoots.remove(file)
            } catch (e: GhepException) {
                extraRoots.remove(file)
                _state.value = GhepState.NeedRom(info, e.message)
            }
        }
    }

    fun rescan() {
        // Đang quét vẫn quét lại được: người chơi vừa cấp thêm quyền thì lượt cũ chưa nhìn thấy chỗ mới.
        val info = infoOrNull() ?: (_state.value as? GhepState.Scanning)?.info ?: return
        run(failInfo = info) { scan(info) }
    }

    /** Dừng lượt quét đang chạy; vẫn chọn tệp tay hoặc quét lại được. */
    fun stopScan() {
        val s = _state.value as? GhepState.Scanning ?: return
        job?.cancel()
        _state.value = GhepState.NeedRom(s.info, SCAN_STOPPED)
    }

    /** Chọn 1 trong nhiều ROM trùng hash. */
    fun choose(rom: FoundRom) {
        val s = _state.value as? GhepState.Choose ?: return
        _state.value = GhepState.Ready(s.info, rom)
    }

    /** Bấm "Ghép". Chỉ chạy được từ [GhepState.Ready] (chặn bấm đúp). */
    fun apply() {
        val s = _state.value as? GhepState.Ready ?: return
        _state.value = GhepState.Patching(s.info)
        run(failInfo = s.info) {
            _state.value = GhepState.Done(s.info, engine.apply(s.info, s.rom))
            GhepRequests.completed.update { it + 1 }
        }
    }

    fun close() {
        job?.cancel()
        extraRoots.clear()
        _state.value = GhepState.Idle
    }

    private suspend fun scan(info: PatchInfo, note: String? = null) {
        _state.value = GhepState.Scanning(info, 0)
        val roms = engine.findRoms(info, extraRoots.toList()) { p ->
            // Chỉ ghi đè khi vẫn đang quét: tiến độ muộn không được kéo màn về lại sau khi đã có kết quả.
            (_state.value as? GhepState.Scanning)?.let { _state.value = it.copy(percent = p.coerceIn(0, 100)) }
        }
        val shown = engine.gameIcon()?.let { info.copy(icon = it) } ?: info
        _state.value = when (roms.size) {
            0 -> GhepState.NeedRom(shown, listOfNotNull(note, engine.scanNote()).joinToString("\n").ifEmpty { null }, engine.wrongRoms())
            1 -> GhepState.Ready(shown, roms.single())
            else -> GhepState.Choose(shown, roms)
        }
    }

    companion object {
        const val SCAN_STOPPED = "Đã dừng quét. Bạn có thể chọn thẳng tệp ROM hoặc quét lại."
        const val PICKED_NOT_MATCH = "Tệp vừa chọn không có đúng bản ROM cần dùng. Hãy so lại mã hash ở dưới."
    }

    private fun infoOrNull(): PatchInfo? = when (val s = _state.value) {
        is GhepState.NeedRom -> s.info
        is GhepState.Choose -> s.info
        is GhepState.Ready -> s.info
        is GhepState.Failed -> s.info
        else -> null
    }

    private fun run(failInfo: PatchInfo? = null, block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GhepException) {
                _state.value = failInfo?.let { GhepState.Failed(it, e.message ?: "Không ghép được.") } ?: GhepState.Invalid(e.message ?: "Không đọc được gói patch.", retry = lastEntry != null)
            } catch (e: Exception) {
                // Lỗi bất ngờ: không lộ chi tiết kỹ thuật cho người chơi; bộ nối thật đã ghi Diagnostics.
                _state.value = failInfo?.let { GhepState.Failed(it, "Không ghép được. Thử lại hoặc báo lỗi trong Cài đặt.") } ?: GhepState.Invalid("Không đọc được gói patch này.", retry = lastEntry != null)
            }
        }
    }
}
