package vn.aow.monika.runner

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.splitinstall.SplitInstallManagerFactory
import com.google.android.play.core.splitinstall.model.SplitInstallSessionStatus

/**
 * V212 PR 2b: màn trong suốt chỉ để mở hộp thoại "đồng ý tải" của Google Play khi phiên cài module lõi ở trạng thái
 * REQUIRES_USER_CONFIRMATION (gói lớn hoặc đang dùng dữ liệu di động). Nhận số phiên qua intent rồi hỏi lại Play
 * trạng thái phiên, nên chạy được dù [CoreManager] ở tiến trình `:game`. Người chơi từ chối thì hủy phiên để màn chơi
 * nhận trạng thái "đã hủy" và báo lời thường; không mở được hộp thoại cũng hủy phiên đang đợi đồng ý.
 */
class CoreModuleConfirmActivity : ComponentActivity() {
    private val manager by lazy { SplitInstallManagerFactory.create(applicationContext) }
    private val sessionId get() = intent.getIntExtra(EXTRA_SESSION, -1)

    private val dialog = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != RESULT_OK) manager.cancelInstall(sessionId)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // xoay màn khi hộp thoại đang mở: kết quả vẫn về [dialog]
        if (sessionId <= 0) { finish(); return }
        // Không mở được hộp thoại mà phiên vẫn đợi đồng ý thì hủy phiên, nếu không màn chơi sẽ đợi không có hạn.
        manager.getSessionState(sessionId)
            .addOnSuccessListener { state ->
                val waiting = state.status() == SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION
                val shown = waiting && manager.startConfirmationDialogForResult(state, dialog)
                if (waiting && !shown) manager.cancelInstall(sessionId)
                if (!shown) finish()
            }
            .addOnFailureListener {
                // Không đọc được phiên (vừa được mở để hỏi đồng ý): hủy để màn chơi nhận "đã hủy" thay vì đợi mãi.
                manager.cancelInstall(sessionId)
                finish()
            }
    }

    companion object {
        private const val EXTRA_SESSION = "session"

        fun intent(context: Context, sessionId: Int): Intent =
            Intent(context, CoreModuleConfirmActivity::class.java)
                .putExtra(EXTRA_SESSION, sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
