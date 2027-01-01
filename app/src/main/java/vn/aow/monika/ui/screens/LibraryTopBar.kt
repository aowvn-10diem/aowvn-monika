package vn.aow.monika.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.ui.theme.CircleButton
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaHeader
import vn.aow.monika.ui.theme.SectionTabs
import vn.aow.monika.ui.theme.WindowKind

/**
 * Đầu trang Thư viện. Dọc: tiêu đề rồi tới ba mục + "+ Thêm".
 * Ngang: gộp một hàng để dành chiều cao cho game.
 */
@Composable
internal fun LibraryTopBar(
    subtitle: String,
    section: LibrarySection,
    onSection: (LibrarySection) -> Unit,
    onMenu: () -> Unit,
    onAdd: () -> Unit,
    left: (@Composable () -> Unit)? = null,
) {
    val tabs: @Composable (Modifier) -> Unit = { modifier ->
        SectionTabs(LibrarySection.entries.map { it.label }, section.ordinal, { onSection(LibrarySection.entries[it]) }, modifier)
    }
    val menu: @Composable () -> Unit = { CircleButton(R.drawable.ic_fluent_grid_24_regular, "Menu thư viện", onMenu) }
    if (LocalWindowKind.current == WindowKind.PORTRAIT) {
        MonikaHeader("Thư viện", subtitle = subtitle, left = left, right = { menu() })
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs(Modifier.weight(1f))
            GradientButton("+ Thêm", onAdd, height = 46.dp)
        }
    } else Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Thư viện", style = Monika.type.sectionTitle, color = Monika.colors.text, maxLines = 1)
        Box(Modifier.weight(1f)) { tabs(Modifier.widthIn(max = 360.dp).fillMaxWidth()) }
        left?.invoke()
        menu()
        GradientButton("+ Thêm", onAdd, height = 46.dp)
    }
}
