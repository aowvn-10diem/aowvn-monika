/*
 *     Copyright (C) 2022  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.swordfish.libretrodroid

import android.app.ActivityManager
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.opengl.EGL14
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.OnLifecycleEvent
import androidx.lifecycle.coroutineScope
import com.swordfish.libretrodroid.gamepad.GamepadsManager
import com.swordfish.libretrodroid.gamepad.PadKeyMap
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.properties.Delegates

class GLRetroView(
    context: Context,
    private val data: GLRetroViewData,
) : GLSurfaceView(context), LifecycleObserver {

    var audioEnabled: Boolean by Delegates.observable(true) { _, _, value ->
        LibretroDroid.setAudioEnabled(value)
    }

    /**
     * Aow Monika (L1-anr): setter chạy trên UI Thread (nút tua nhanh) và JNI `setFrameSpeed` giữ `coreLock`
     * suốt `retro_run` của melondsds → chỉ xếp việc, không chờ (xem [EmulationCall.post]).
     */
    var frameSpeed: Int by Delegates.observable(1) { _, _, value ->
        EmulationCall.post(deliverToGlThread) { LibretroDroid.setFrameSpeed(value) }
    }

    /** Aow Monika (L1-anr): cùng lý do với [frameSpeed] — đổi kiểu hiển thị không được chờ lõi. */
    var shader: ShaderConfig by Delegates.observable(data.shader) { _, _, value ->
        val config = buildShader(value)
        EmulationCall.post(deliverToGlThread) { LibretroDroid.setShaderConfig(config) }
    }

    var viewport: RectF by Delegates.observable(RectF(0f, 0f, 1f, 1f)) { _, _, value ->
        // Aow Monika: setter chạy trên UI Thread (xoay màn hình, đổi bố cục) nên chỉ xếp việc vào GLThread,
        // không chờ — chờ ở đây là nguồn ANR khi GLThread đang biên dịch shader hoặc nạp state.
        queueEvent {
            LibretroDroid.setViewport(value.left, value.top, value.width(), value.height())
        }
    }

    var viewportAlignment: ViewportAlignment by Delegates.observable(ViewportAlignment.CENTER) { _, _, value ->
        // Aow Monika: cùng lý do với `viewport` — setter chỉ đặt cấu hình, không cần chờ.
        queueEvent { LibretroDroid.setViewportAlignment(value.value) }
    }

    private val openGLESVersion: Int

    // Aow Monika: bốn biến này chỉ đụng trên luồng vẽ (xem [GLRetroViewData.startLater]).
    private var waitingForData = data.startLater
    private var coreRequested = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var isCoreCreated = false
    private var isGameLoaded = false
    private val earlyStart = EarlyStart() // Aow Monika
    @Volatile private var isEmulationReady = false // Aow Monika: UI đọc cổng chạm, GL đọc cổng vẽ.
    @Volatile private var hasRenderedFrame = false // Aow Monika: không xếp chạm trước khung đầu.
    @Volatile private var isAborted = false // Aow Monika: UI cũng bỏ chạm khi lõi đã lỗi.
    @Volatile private var isDestroyed = false // Aow Monika: không nhả vào JNI sau khi đóng lõi.

    /** Aow Monika (L1-anr): đường duy nhất chuyển việc sang GLThread; `queueEvent` của GLSurfaceView. */
    private val deliverToGlThread: (() -> Unit) -> Unit = { body -> queueEvent { body() } }

    // Aow Monika: JNI chỉ ghi vào hàng phím riêng rồi về ngay, không chờ lõi, nên gọi thẳng trên luồng giao diện.
    private val touchInput = EmulationTouchInput(
        ready = { isEmulationReady && hasRenderedFrame && !isAborted },
        enqueue = { it() },
        deliver = { x, y -> LibretroDroid.onTouchEvent(x, y) },
        canRelease = { isGameLoaded && !isAborted && !isDestroyed }, // Aow Monika
    )

    private val retroGLEventsSubject = MutableSharedFlow<GLRetroEvents>(1)
    private val retroGLIssuesErrors = MutableSharedFlow<Int>(1)

    private val rumbleEventsSubject = MutableSharedFlow<RumbleEvent>()

    @Volatile private var lifecycle: Lifecycle? = null

    init {
        openGLESVersion = getGLESVersion(context)
        preserveEGLContextOnPause = true
        setEGLContextClientVersion(openGLESVersion)
        setRenderer(Renderer())
        keepScreenOn = true
    }

    @OnLifecycleEvent(Lifecycle.Event.ON_CREATE)
    fun onCreate(lifecycleOwner: LifecycleOwner) = catchExceptions {
        lifecycle = lifecycleOwner.lifecycle
        if (!data.initializeOnGlThread) createCore()
    }

    /** Aow Monika: [data] đã đủ → nạp lõi ngay khi có chỗ vẽ. Chỉ cần gọi khi [GLRetroViewData.startLater]. */
    fun start() = queueEvent {
        waitingForData = false
        startCoreIfReady()
    }

    /** Luồng vẽ. Chưa có chỗ vẽ (màn đang ẩn) thì onSurfaceChanged lần tới gọi lại. */
    private fun startCoreIfReady() = catchExceptions {
        if (waitingForData || coreRequested || isDestroyed || surfaceWidth == 0) return@catchExceptions
        if (EGL14.eglGetCurrentContext() == EGL14.EGL_NO_CONTEXT) return@catchExceptions
        initializeCore()
        LibretroDroid.onSurfaceChanged(surfaceWidth, surfaceHeight)
    }

    private fun createCore() {
        data.startupListener?.onStage("core-init")
        LibretroDroid.create(
            openGLESVersion,
            data.coreFilePath,
            data.systemDirectory,
            data.savesDirectory,
            data.variables,
            buildShader(data.shader),
            getDefaultRefreshRate(),
            data.preferLowLatencyAudio,
            data.gameVirtualFiles.isNotEmpty(),
            data.enableMicrophone,
            data.skipDuplicateFrames,
            data.immersiveMode,
            getDeviceLanguage()
        )
        isCoreCreated = true
        LibretroDroid.setRumbleEnabled(data.rumbleEventsEnabled)
        LibretroDroid.setViewportAlignment(data.viewportAlignment.value)
        data.startupListener?.onStage("core-created")
    }

    @OnLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    fun onDestroy() {
        isDestroyed = true // Aow Monika: chặn cả release còn đợi trong queue GL.
        hasRenderedFrame = false // Aow Monika: bỏ cả chạm đang đợi khi đóng game.
        isEmulationReady = false // Aow Monika: luôn đóng cổng, kể cả catchExceptions bỏ qua lõi đã lỗi.
        catchExceptions {
        // Không destroy song song với retro_init/retro_load_game đang chạy trên GL.
        if (data.initializeOnGlThread) queueEvent { if (isCoreCreated) LibretroDroid.destroy() }
        else LibretroDroid.destroy()
        lifecycle = null
        }
    }

    /**
     * Aow Monika: màn hình đổi tần số quét lúc đang chơi (tiết kiệm pin, máy tự lên 90/120 Hz khi chạm). Nhịp game tính theo tần số này;
     * giữ số cũ thì game chạy nhanh gấp rưỡi, gấp đôi.
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            val current = display?.takeIf { it.displayId == displayId } ?: return
            val rate = current.refreshRate
            EmulationCall.post(deliverToGlThread) { LibretroDroid.setRefreshRate(rate) }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, null)
    }

    override fun onDetachedFromWindow() {
        context.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
        super.onDetachedFromWindow()
    }

    private fun getDeviceLanguage() = Locale.getDefault().language

    private fun getDefaultRefreshRate(): Float {
        return (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate
    }

    fun sendKeyEvent(action: Int, keyCode: Int, port: Int = 0) {
        // Aow Monika: đi thẳng, không xếp vào queueEvent: JNI chỉ ghi vào hàng phím riêng, lõi lấy ngay trước khung kế tiếp.
        LibretroDroid.onKeyEvent(port, action, keyCode)
    }

    /**
     * V159: cửa duy nhất cho nút bấm từ overlay, tay cầm thật và `onKeyDown`. Hoán nút mặt theo vị trí
     * ([PadKeyMap]) rồi mới gửi, nên ba đường luôn ra cùng một nút của lõi.
     */
    fun sendPadKey(action: Int, keyCode: Int, port: Int = 0) {
        sendKeyEvent(action, PadKeyMap.toNativeKey(keyCode), port)
    }

    fun sendMotionEvent(source: Int, xAxis: Float, yAxis: Float, port: Int = 0) {
        LibretroDroid.onMotionEvent(port, source, xAxis, yAxis)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event?.actionMasked == MotionEvent.ACTION_UP || event?.actionMasked == MotionEvent.ACTION_CANCEL) {
            touchInput.release(TOUCH_EVENT_OUTSIDE.x, TOUCH_EVENT_OUTSIDE.y) // Aow Monika: nhả kể cả cổng khung đã đóng.
            return true
        }
        if (!isEmulationReady || !hasRenderedFrame || isAborted || width <= 0 || height <= 0) return true // Aow Monika
        val position = when (event?.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                normalizeTouchCoordinates(event.x, event.y)
            }

            else -> null
        }

        if (position != null) {
            touchInput.send(position.x, position.y) // Aow Monika: không giữ MotionEvent sau callback UI.
        }

        return true
    }

    private fun clamp(x: Float, min: Float, max: Float) = minOf(maxOf(x, min), max)

    private fun normalizeTouchCoordinates(x: Float, y: Float): PointF {
        val x = clamp(2f * x / width - 1f, -1f, +1f)
        val y = clamp(2f * y / height - 1f, -1f, +1f)
        return PointF(x, y)
    }

    fun serializeState(useEmulationThread: Boolean = true): ByteArray {
        return runOnEmulationThread(useEmulationThread, { ByteArray(0) }) {
            LibretroDroid.serializeState()
        }
    }

    fun setCheat(index: Int, enable: Boolean, code: String, useEmulationThread: Boolean = true) {
        runOnEmulationThread(useEmulationThread) {
            LibretroDroid.setCheat(index, enable, code)
        }
    }

    fun unserializeState(data: ByteArray, useEmulationThread: Boolean = true): Boolean {
        return runOnEmulationThread(useEmulationThread, { false }) {
            LibretroDroid.unserializeState(data)
        }
    }

    fun serializeSRAM(useEmulationThread: Boolean = true): ByteArray {
        return runOnEmulationThread(useEmulationThread, { ByteArray(0) }) {
            LibretroDroid.serializeSRAM()
        }
    }

    /**
     * V202 PR3: chụp SRAM nhưng **không chặn UI vô hạn** khi GLThread đang kẹt trong lõi
     * (vd melondsds giữ coreLock). Quá hạn trả null để nơi gọi bỏ qua lượt này, không ANR.
     */
    fun serializeSRAMOrNull(timeoutMs: Long = 400L, useEmulationThread: Boolean = true): ByteArray? =
        runOnEmulationThreadOrNull(useEmulationThread, timeoutMs) {
            val start = System.nanoTime()
            LibretroDroid.serializeSRAM().also { sramCaptureNanos = System.nanoTime() - start }
        }

    /** Aow Monika: thời gian lượt [serializeSRAMOrNull] gần nhất chiếm GLThread, để nơi gọi giãn nhịp khi chụp chậm. */
    @Volatile
    var sramCaptureNanos = 0L
        private set

    fun unserializeSRAM(data: ByteArray, useEmulationThread: Boolean = true): Boolean {
        return runOnEmulationThread(useEmulationThread, { false }) {
            LibretroDroid.unserializeSRAM(data)
        }
    }

    fun reset(useEmulationThread: Boolean = true) = runOnEmulationThread(useEmulationThread) {
        LibretroDroid.reset()
    }

    fun getGLRetroEvents(): Flow<GLRetroEvents> {
        return retroGLEventsSubject
    }

    fun getGLRetroErrors(): Flow<Int> {
        return retroGLIssuesErrors
    }

    fun getRumbleEvents(): Flow<RumbleEvent> {
        return rumbleEventsSubject
    }

    fun getControllers(): Array<Array<Controller>> {
        return LibretroDroid.getControllers()
    }

    fun setControllerType(port: Int, type: Int) {
        // Aow Monika: gọi JNI trên GLThread như các lệnh lõi khác, không đụng lõi từ UI Thread.
        queueEvent { LibretroDroid.setControllerType(port, type) }
    }

    fun getVariables(): Array<Variable> {
        // Aow Monika (L1-anr): JNI giữ `coreLock` khi lõi đang chạy → đọc qua đường có hạn, hết hạn trả rỗng
        // (bảng tùy chọn lõi rỗng còn hơn treo UI Thread tới ANR).
        return runOnEmulationThread(true, { emptyArray() }) { LibretroDroid.getVariables() }
    }

    fun updateVariables(vararg variables: Variable) {
        // Aow Monika (L1-anr): áp tùy chọn lõi là việc không cần kết quả — xếp vào GLThread, không chờ.
        variables.forEach { variable ->
            EmulationCall.post(deliverToGlThread) { LibretroDroid.updateVariable(variable) }
        }
    }

    fun getAvailableDisks(useEmulationThread: Boolean = true): Int {
        return runOnEmulationThread(useEmulationThread, { 0 }) { LibretroDroid.availableDisks() }
    }

    fun getCurrentDisk(useEmulationThread: Boolean = true): Int {
        return runOnEmulationThread(useEmulationThread, { 0 }) { LibretroDroid.currentDisk() }
    }

    fun changeDisk(index: Int, useEmulationThread: Boolean = true) {
        runOnEmulationThread(useEmulationThread) { LibretroDroid.changeDisk(index) }
    }

    private fun getGLESVersion(context: Context): Int {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return if (activityManager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000) {
            3
        } else {
            2
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val port = (event?.device?.controllerNumber ?: 0) - 1

        if (event != null && port >= 0 && keyCode in GamepadsManager.GAMEPAD_KEYS) {
            sendPadKey(KeyEvent.ACTION_DOWN, keyCode, port)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val port = (event?.device?.controllerNumber ?: 0) - 1

        if (event != null && port >= 0 && keyCode in GamepadsManager.GAMEPAD_KEYS) {
            sendPadKey(KeyEvent.ACTION_UP, keyCode, port)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        val port = (event?.device?.controllerNumber ?: 0) - 1
        if (port >= 0) {
            when (event?.source) {
                InputDevice.SOURCE_JOYSTICK -> {
                    sendMotionEvent(
                        MOTION_SOURCE_DPAD,
                        event.getAxisValue(MotionEvent.AXIS_HAT_X),
                        event.getAxisValue(MotionEvent.AXIS_HAT_Y),
                        port
                    )
                    sendMotionEvent(
                        MOTION_SOURCE_ANALOG_LEFT,
                        event.getAxisValue(MotionEvent.AXIS_X),
                        event.getAxisValue(MotionEvent.AXIS_Y),
                        port
                    )
                    sendMotionEvent(
                        MOTION_SOURCE_ANALOG_RIGHT,
                        event.getAxisValue(MotionEvent.AXIS_Z),
                        event.getAxisValue(MotionEvent.AXIS_RZ),
                        port
                    )
                }
            }
        }
        return super.onGenericMotionEvent(event)
    }

    // These functions are called only after the GLSurfaceView has been created.
    private inner class RenderLifecycleObserver : LifecycleObserver {
        @OnLifecycleEvent(Lifecycle.Event.ON_RESUME)
        private fun resume() = catchExceptions {
            if (!earlyStart.consume()) LibretroDroid.resume()
            onResume()
            isEmulationReady = true
        }

        @OnLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        fun pause() = catchExceptions {
            // Aow Monika: mốc đo t0→t1→t2→t3 cho ANR khi đóng/mở game (#350/#318,
            // docs/loi/melondsds-anr-1313.md §5.2). Chỉ ghi crumb qua Diag.sink, đúng thứ tự cũ.
            val t1 = android.os.SystemClock.elapsedRealtime()
            val origin = Diag.pauseOriginAt
            Diag.pauseOriginAt = 0L // mốc t0 dùng một lần
            Diag.mark(DiagTimeline.formatFirst(origin, DiagTimeline.Mark("t1", t1)))
            isEmulationReady = false
            hasRenderedFrame = false // Aow Monika: đợi khung đầu sau khi tiếp tục.
            touchInput.pause(TOUCH_EVENT_OUTSIDE.x, TOUCH_EVENT_OUTSIDE.y) // Aow Monika: queue nhả trước khi GLSurfaceView pause.
            onPause()
            val t2 = android.os.SystemClock.elapsedRealtime()
            Diag.mark(DiagTimeline.format(DiagTimeline.Mark("t1", t1), DiagTimeline.Mark("t2", t2)))
            LibretroDroid.pause()
            Diag.mark(DiagTimeline.format(DiagTimeline.Mark("t2", t2), DiagTimeline.Mark("t3", android.os.SystemClock.elapsedRealtime())))
        }
    }

    inner class Renderer : GLSurfaceView.Renderer {
        override fun onDrawFrame(gl: GL10) = catchExceptions {
            if (isEmulationReady) {
                LibretroDroid.step(this@GLRetroView)
                // Aow Monika: chỉ báo khung đầu sau khi mở hoặc quay lại game. Báo từng khung là đánh thức luồng giao diện
                // 60 lần mỗi giây mà không ai dùng.
                if (!hasRenderedFrame) {
                    hasRenderedFrame = true // Aow Monika: chỉ nhận chạm sau khi step hoàn tất.
                    data.startupListener?.onStage("picture") // Aow Monika: mốc hình đầu ngay trên luồng vẽ.
                    lifecycle?.coroutineScope?.launch {
                        retroGLEventsSubject.emit(GLRetroEvents.FrameRendered)
                    }
                }
            } else if (!hasRenderedFrame && !isGameLoaded) {
                gl.glClear(GL10.GL_COLOR_BUFFER_BIT) // Aow Monika: chưa có game thì khung đen, không để lộ bộ nhớ hình cũ.
            }
        }

        override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) = catchExceptions {
            Thread.currentThread().priority = Thread.MAX_PRIORITY
            surfaceWidth = width
            surfaceHeight = height
            if (coreRequested) LibretroDroid.onSurfaceChanged(width, height) else startCoreIfReady()
        }


        override fun onSurfaceCreated(gl: GL10, config: EGLConfig) = catchExceptions {
            Thread.currentThread().priority = Thread.MAX_PRIORITY
            if (!waitingForData) initializeCore()
            lifecycle?.coroutineScope?.launch {
                retroGLEventsSubject.emit(GLRetroEvents.SurfaceCreated)
            }
        }
    }

    // These functions are called from the GL thread.
    private fun initializeCore() = catchExceptions {
        coreRequested = true
        if (isGameLoaded) {
            // Aow Monika: GLSurfaceView dựng lại surface/EGL context (khóa-mở máy, đổi độ phân giải, mất context).
            // Phải dựng lại Video + context HW của lõi, nếu không lõi vẽ vào FBO/texture của context đã chết
            // → SIGSEGV ở ppsspp/citra (#316, #372, #520). Không nạp lại game, không đăng ký lại observer.
            LibretroDroid.onSurfaceCreated()
            return@catchExceptions
        }
        if (data.initializeOnGlThread) createCore()
        // Aow Monika: cấu hình RetroAchievements trước khi nạp game (native bật sau retro_load_game).
        data.achievements?.let { RetroAchievements.configure(it) }
        when {
            data.gameFilePath != null -> loadGameFromPath(data.gameFilePath!!)
            data.gameFileBytes != null -> loadGameFromBytes(data.gameFileBytes!!)
            data.gameVirtualFiles.isNotEmpty() -> loadGameFromVirtualFiles(data.gameVirtualFiles)
        }
        data.saveRAMState?.let {
            // Aow Monika: lõi chạy với save trống mà không ai biết thì lượt lưu sau ghi đè mất save cũ.
            if (!LibretroDroid.unserializeSRAM(it) && it.isNotEmpty()) data.onSaveRamRejected?.invoke()
            data.saveRAMState = null
        }
        data.startupListener?.onStage("core-video")
        LibretroDroid.onSurfaceCreated()
        isGameLoaded = true
        data.startupListener?.onStage("first-frame-wait")
        if (earlyStart.begin(lifecycle?.currentState == Lifecycle.State.RESUMED)) {
            LibretroDroid.resume()
            isEmulationReady = true
        }

        KtUtils.runOnUIThread {
            val observer = RenderLifecycleObserver()
            lifecycle?.addObserver(observer)
            if (earlyStart.leftBehind(lifecycle?.currentState == Lifecycle.State.RESUMED)) observer.pause()
        }
    }

    private fun loadGameFromVirtualFiles(virtualFiles: List<VirtualFile>) {
        val detachedVirtualFiles = virtualFiles
            .map { DetachedVirtualFile(it.virtualPath, it.fileDescriptor.detachFd()) }
        LibretroDroid.loadGameFromVirtualFiles(detachedVirtualFiles)
    }

    private fun loadGameFromBytes(gameFileBytes: ByteArray) {
        LibretroDroid.loadGameFromBytes(gameFileBytes)
    }

    private fun loadGameFromPath(gameFilePath: String) {
        LibretroDroid.loadGameFromPathWithProgress(gameFilePath, data.startupListener)
    }

    private fun catchExceptions(block: () -> Unit) {
        try {
            if (isAborted) return
            block()
        } catch (e: RetroException) {
            GlobalScope.launch {
                retroGLIssuesErrors.emit(e.errorCode)
            }
            isAborted = true
        } catch (e: Exception) {
            Log.e(TAG_LOG, "Error in GLRetroView", e)
            GlobalScope.launch {
                retroGLIssuesErrors.emit(LibretroDroid.ERROR_GENERIC)
            }
        }
    }

    private fun <T> runOnEmulationThread(useEmulationThread: Boolean, fallback: () -> T, block: () -> T): T {
        if (!useEmulationThread || EmulationThread.isEmulationThread(Thread.currentThread().name)) {
            return block()
        }

        // Aow Monika: chờ có hạn. GLThread đang biên dịch shader hoặc nạp state rất lâu thì trả giá trị
        // dự phòng thay vì treo Main Thread tới mức ANR (ffdfa861, #318, #529, #533, #535).
        return EmulationCall.runBounded(deliverToGlThread, EmulationThread.CALL_TIMEOUT_MS, {
            Log.w(TAG_LOG, "GLThread không phản hồi sau ${EmulationThread.CALL_TIMEOUT_MS} ms, trả giá trị dự phòng")
            fallback()
        }) { block() }
    }

    private fun runOnEmulationThread(useEmulationThread: Boolean, block: () -> Unit) {
        runOnEmulationThread(useEmulationThread, {}, block)
    }

    /** V202 PR3: như [runOnEmulationThread] nhưng có hạn chờ; hết hạn trả null thay vì treo UI. */
    private fun <T> runOnEmulationThreadOrNull(useEmulationThread: Boolean, timeoutMs: Long, block: () -> T): T? {
        if (!useEmulationThread || EmulationThread.isEmulationThread(Thread.currentThread().name)) {
            return block()
        }
        // Dùng chung cơ chế chờ của #606; hết hạn trả null để nơi gọi biết là chưa chụp được.
        return EmulationCall.runBounded(deliverToGlThread, timeoutMs, { null }) { block() }
    }

    private fun buildShader(config: ShaderConfig): GLRetroShader {
        return when (config) {
            is ShaderConfig.Default -> GLRetroShader(LibretroDroid.SHADER_DEFAULT)
            is ShaderConfig.CRT -> GLRetroShader(LibretroDroid.SHADER_CRT)
            is ShaderConfig.LCD -> GLRetroShader(LibretroDroid.SHADER_LCD)
            is ShaderConfig.Sharp -> GLRetroShader(LibretroDroid.SHADER_SHARP)
            is ShaderConfig.CUT -> GLRetroShader(
                LibretroDroid.SHADER_UPSCALE_CUT,
                buildParams(
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_USE_DYNAMIC_BLEND to toParam(config.useDynamicBlend),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_BLEND_MIN_CONTRAST_EDGE to toParam(config.blendMinContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_BLEND_MAX_CONTRAST_EDGE to toParam(config.blendMaxContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_BLEND_MIN_SHARPNESS to toParam(config.blendMinSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_BLEND_MAX_SHARPNESS to toParam(config.blendMaxSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_STATIC_BLEND_SHARPNESS to toParam(config.staticSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_EDGE_USE_FAST_LUMA to toParam(config.edgeUseFastLuma),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_EDGE_MIN_VALUE to toParam(config.edgeMinValue),
                    LibretroDroid.SHADER_UPSCALE_CUT_PARAM_EDGE_MIN_CONTRAST to toParam(config.edgeMinContrast),
                )
            )

            is ShaderConfig.CUT2 -> GLRetroShader(
                LibretroDroid.SHADER_UPSCALE_CUT2,
                buildParams(
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_USE_DYNAMIC_BLEND to toParam(config.useDynamicBlend),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_BLEND_MIN_CONTRAST_EDGE to toParam(config.blendMinContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_BLEND_MAX_CONTRAST_EDGE to toParam(config.blendMaxContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_BLEND_MIN_SHARPNESS to toParam(config.blendMinSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_BLEND_MAX_SHARPNESS to toParam(config.blendMaxSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_STATIC_BLEND_SHARPNESS to toParam(config.staticSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_EDGE_USE_FAST_LUMA to toParam(config.edgeUseFastLuma),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_SOFT_EDGES_SHARPENING to toParam(config.softEdgesSharpening),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_SOFT_EDGES_SHARPENING_AMOUNT to toParam(config.softEdgesSharpeningAmount),
                    LibretroDroid.SHADER_UPSCALE_CUT2_PARAM_HARD_EDGES_SEARCH_MAX_ERROR to toParam(config.hardEdgesSearchMaxError),
                )
            )

            is ShaderConfig.CUT3 -> GLRetroShader(
                LibretroDroid.SHADER_UPSCALE_CUT3,
                buildParams(
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_USE_DYNAMIC_BLEND to toParam(config.useDynamicBlend),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_BLEND_MIN_CONTRAST_EDGE to toParam(config.blendMinContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_BLEND_MAX_CONTRAST_EDGE to toParam(config.blendMaxContrastEdge),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_BLEND_MIN_SHARPNESS to toParam(config.blendMinSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_BLEND_MAX_SHARPNESS to toParam(config.blendMaxSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_STATIC_BLEND_SHARPNESS to toParam(config.staticSharpness),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_EDGE_USE_FAST_LUMA to toParam(config.edgeUseFastLuma),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_SOFT_EDGES_SHARPENING to toParam(config.softEdgesSharpening),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_SOFT_EDGES_SHARPENING_AMOUNT to toParam(config.softEdgesSharpeningAmount),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_HARD_EDGES_SEARCH_MAX_ERROR to toParam(config.hardEdgesSearchMaxError),
                    LibretroDroid.SHADER_UPSCALE_CUT3_PARAM_HARD_EDGES_SEARCH_MAX_DISTANCE to toParam(config.hardEdgesSearchMaxDistance),
                )
            )
        }
    }

    private fun toParam(param: Float): String {
        return param.toString()
    }

    private fun toParam(param: Boolean): String {
        return if (param) {
            "1"
        } else {
            "0"
        }
    }

    private fun toParam(param: Int): String {
        return param.toString()
    }

    private fun buildParams(vararg pairs: Pair<String, String?>): Map<String, String> {
        return pairs
            .filter { (key, value) -> value != null }
            .associate { (key, value) -> key to value!! }
    }

    /** This function gets called from the jni side.*/
    private fun sendRumbleEvent(port: Int, strengthWeak: Float, strengthStrong: Float) {
        lifecycle?.coroutineScope?.launch {
            rumbleEventsSubject.emit(RumbleEvent(port, strengthWeak, strengthStrong))
        }
    }

    private fun refreshAspectRatio() {
        runOnEmulationThread(true) {
            LibretroDroid.refreshAspectRatio()
        }
    }

    sealed class GLRetroEvents {
        object FrameRendered : GLRetroEvents()
        object SurfaceCreated : GLRetroEvents()
    }

    companion object {
        private val TAG_LOG = GLRetroView::class.java.simpleName

        const val MOTION_SOURCE_DPAD = LibretroDroid.MOTION_SOURCE_DPAD
        const val MOTION_SOURCE_ANALOG_LEFT = LibretroDroid.MOTION_SOURCE_ANALOG_LEFT
        const val MOTION_SOURCE_ANALOG_RIGHT = LibretroDroid.MOTION_SOURCE_ANALOG_RIGHT
        const val MOTION_SOURCE_POINTER = LibretroDroid.MOTION_SOURCE_POINTER

        const val ERROR_LOAD_LIBRARY = LibretroDroid.ERROR_LOAD_LIBRARY
        const val ERROR_LOAD_GAME = LibretroDroid.ERROR_LOAD_GAME
        const val ERROR_GL_NOT_COMPATIBLE = LibretroDroid.ERROR_GL_NOT_COMPATIBLE
        const val ERROR_SERIALIZATION = LibretroDroid.ERROR_SERIALIZATION
        const val ERROR_CHEAT = LibretroDroid.ERROR_CHEAT
        const val ERROR_GENERIC = LibretroDroid.ERROR_GENERIC

        private val TOUCH_EVENT_OUTSIDE = PointF(-10f, 10f)
    }
}
