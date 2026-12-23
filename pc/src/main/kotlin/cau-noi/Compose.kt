@file:Suppress("PackageDirectoryMismatch")

package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import vn.aow.monika.RNames

/** `R.drawable.x` của mã dùng chung: mã số → tên tệp trong gói (danh sách sinh lúc build). */
@Composable
fun painterResource(id: Int): Painter = painterResource("hinh/" + RNames.drawable[id])
