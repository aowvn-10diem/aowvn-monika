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

import android.content.Context

class GLRetroViewData(context: Context) {
    /** Callback trên luồng native/GL; bên gọi tự chuyển về UI. */
    var startupListener: LibretroDroid.StartupListener? = null
    /** Giữ luồng UI đáp ứng trong retro_init; mặc định cũ cho các client khác. */
    var initializeOnGlThread: Boolean = false
    /**
     * Aow Monika: gắn khung game vào màn trước, điền nốt dữ liệu sau rồi gọi [GLRetroView.start]. Chỗ vẽ (cửa sổ, surface, EGL)
     * được dựng song song với việc chuẩn bị lõi và save, thay vì nối đuôi.
     */
    var startLater: Boolean = false
    var coreFilePath: String? = null
    var gameFilePath: String? = null
    var gameFileBytes: ByteArray? = null
    var gameVirtualFiles: List<VirtualFile> = listOf()
    var systemDirectory: String = context.filesDir.absolutePath
    var savesDirectory: String = context.filesDir.absolutePath
    var variables: Array<Variable> = arrayOf()
    var saveRAMState: ByteArray? = null
    /** Aow Monika: lõi không nhận [saveRAMState] (vd tệp dài hơn SRAM của lõi). Gọi trên GLThread, trước khung đầu. */
    var onSaveRamRejected: (() -> Unit)? = null
    var shader: ShaderConfig = ShaderConfig.Default
    var viewportAlignment = ViewportAlignment.CENTER
    var rumbleEventsEnabled: Boolean = true
    var preferLowLatencyAudio: Boolean = true
    var skipDuplicateFrames: Boolean = false
    var enableMicrophone: Boolean = false
    var immersiveMode: ImmersiveMode? = null
    /** Aow Monika: RetroAchievements trong game; null = tắt. */
    var achievements: RetroAchievements.Config? = null
}

enum class ViewportAlignment(val value: Int) {
    CENTER(0),
    TOP(1),
    BOTTOM(2)
}
