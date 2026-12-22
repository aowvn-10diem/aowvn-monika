package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * Rule cho màn có đọc dữ liệu trên luồng IO. Mặc định test Compose chạy effect bằng dispatcher
 * "unconfined": đoạn mã sau `withContext(Dispatchers.IO)` chạy luôn trên luồng IO, ghi state chen vào
 * lúc luồng chính đang dựng màn nên có lúc không vẽ lại ("Đang đọc save…" đứng mãi).
 * App thật tiếp tục trên luồng chính; `StandardTestDispatcher` cho test làm đúng như vậy.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
internal fun mainThreadComposeRule() = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())
