@file:Suppress("PackageDirectoryMismatch")

package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import vn.aow.monika.AppGraph

val LocalContext = staticCompositionLocalOf<Context> { AppGraph.app }
