package vn.aow.monika.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.ui.theme.Illustration
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaColors
import vn.aow.monika.ui.theme.Radius

/**
 * Nền ô game chưa có ảnh bìa: mỗi hệ máy một màu cố định để liếc là nhận ra, không đổi theo tên game.
 * Không dùng cam và hồng cam: trùng màu nút "Chơi" nên nút chìm vào nền.
 */
internal fun systemGradient(system: SystemDef?, c: MonikaColors): Brush {
    val palettes = listOf(
        c.accentPurple to c.accentBlue,
        c.accentGreen to c.accentCyan,
        c.accentBlue to c.accentCyan,
        c.accentPurple to c.accentPink,
    )
    val (from, to) = palettes[(system?.id.orEmpty().hashCode() and 0x7fffffff) % palettes.size]
    return Brush.linearGradient(listOf(from, to))
}

/** "gba" → "GBA"; mã dài (vd. "genesis", "onscripter") thì dùng tên hệ máy trong cấu hình. */
internal fun systemBadge(system: SystemDef): String = if (system.id.length <= 5) system.id.uppercase() else system.name

/** Hình thay ảnh bìa: cần điều khiển và tên tắt của hệ máy. Khung nhỏ ([compact]) chỉ đủ chỗ cho hình. */
@Composable
internal fun CoverPlaceholder(g: Game, waiting: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Illustration(if (waiting) R.drawable.fluent3d_package else R.drawable.fluent3d_joystick, Modifier.size(if (compact) 48.dp else 64.dp))
        if (!compact) g.system?.let {
            Text(
                systemBadge(it), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight), color = Color.White,
                modifier = Modifier.clip(Radius.pill).background(Monika.colors.glass).padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}
