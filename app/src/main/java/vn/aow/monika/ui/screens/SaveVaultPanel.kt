package vn.aow.monika.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.R
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.library.GameSaveBackup
import vn.aow.monika.library.SaveImportFailedException
import vn.aow.monika.library.SaveTransferException
import vn.aow.monika.library.SaveVault
import vn.aow.monika.library.SaveVaultFlow
import vn.aow.monika.library.WebViewSaveStore
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.SoftPillButton
import java.io.File

/** Nội dung mục "Save game" ở Cài đặt, dùng chung cho hai bản. */
@Composable
internal fun SaveVaultPanel() {
    val c = Monika.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<File?>(null) }
    var javaData by remember { mutableStateOf(SaveVaultFlow.javaData(context)) }
    var stat by remember { mutableStateOf(SaveVault.summary(context, javaData)) }

    // Người chơi đi cấp quyền rồi quay lại thì câu cảnh báo phải đổi theo.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) javaData = SaveVaultFlow.javaData(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun run(failure: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        message = "Đang xử lý…"
        scope.launch {
            message = try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SaveImportFailedException) {
                Diagnostics.recordHandled(context, "save", failure, e)
                backup = e.backup
                "Nhập dở dang, một số save có thể đã đổi. Save trước khi nhập nằm trong bản sao lưu, bấm nút bên dưới để gửi ra ngoài."
            } catch (e: Exception) {
                Diagnostics.recordHandled(context, "save", failure, e)
                if (e is SaveTransferException) e.message else failure
            }
            stat = withContext(Dispatchers.IO) { SaveVault.summary(context, SaveVaultFlow.javaData(context)) }
            busy = false
        }
    }

    fun missingText(missing: List<String>) = if (missing.isEmpty()) "" else ". CHƯA gồm ${missing.joinToString(", ")}"

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run("Xuất thất bại") {
            val result = SaveVaultFlow.export(context, uri, SaveVaultFlow.javaData(context), WebViewSaveStore(context))
            "Đã xuất ${result.files} mục" + missingText(result.missing)
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run("Nhập thất bại (tệp không đúng hoặc không ghi được)") {
            backup = null
            val result = SaveVaultFlow.import(context, uri, SaveVaultFlow.javaData(context), WebViewSaveStore(context))
            backup = result.backup
            "Đã nhập ${result.files} mục, save cũ đã được sao lưu" + missingText(result.missing)
        }
    }

    Text(
        "Đang giữ ${stat.first} file save · ${stat.second / 1024} KB. Tệp .zip gồm save pin, save state, cheat, " +
            "3DS, Ren'Py, game Java và game web (HTML5/Flash).",
        style = Monika.type.caption, color = c.textSecondary,
    )
    Text(SaveVaultFlow.NOT_INCLUDED, style = Monika.type.caption, color = c.textSecondary)
    if (javaData == null) {
        Text("Save game Java cũng chưa gồm: app chưa được cấp quyền truy cập tệp.", style = Monika.type.bodyStrong, color = c.text)
    }
    SoftPillButton("Xuất save ra file .zip", { export.launch("aow-monika-save.zip") }, R.drawable.ic_fluent_document_24_regular)
    SoftPillButton("Nhập save từ file .zip", { import.launch(arrayOf("application/zip", "application/octet-stream")) }, R.drawable.ic_fluent_document_24_regular)
    message?.let { Text(it, style = Monika.type.bodyStrong, color = c.text) }
    backup?.let { file ->
        SoftPillButton("Gửi bản sao lưu save cũ", { GameSaveBackup.share(context, file)?.let { message = it } }, R.drawable.ic_fluent_document_24_regular)
    }
}
