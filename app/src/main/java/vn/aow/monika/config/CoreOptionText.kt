package vn.aow.monika.config

import kotlinx.serialization.Serializable

/** Bản dịch tên và giá trị tùy chọn của lõi, xem `_coreOptionText_ghi_chu` trong config. Bản PC dùng thẳng tệp này. */
@Serializable
data class CoreOptionText(
    val labels: Map<String, String> = emptyMap(),
    val values: Map<String, String> = emptyMap(),
)
