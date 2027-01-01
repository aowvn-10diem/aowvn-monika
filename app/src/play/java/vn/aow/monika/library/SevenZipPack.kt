package vn.aow.monika.library

import java.io.IOException

/**
 * V212 bản Google Play: không tải thư viện 7-Zip từ mạng. Báo không có gói để [SevenZipNative] đổi thành
 * `PackUnavailableError` và [ArchiveExtractor] dùng bộ giải nén thuần Java có sẵn.
 */
internal object SevenZipPack {
    fun load(): Unit = throw IOException("Bản Google Play giải nén bằng bộ giải có sẵn trong app")
}
