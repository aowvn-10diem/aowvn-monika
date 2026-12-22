package vn.aow.monika.patch

import vn.aow.monika.config.ConfigSignature

/**
 * Chữ ký của gói `.monikapatch` (docs/dac-ta/GHEP-PATCH.md mục 12): Ed25519 trên `manifest.json`, mà manifest đã ghim
 * `patchSha256` và hash ROM, nên sửa bản vá hay manifest đều lộ. Chữ ký nằm ở chú thích (comment) của tệp zip để
 * bản app cũ vẫn mở được gói.
 *
 * Đây là nhãn "ai phát hành", không phải mã hóa: bỏ chữ ký đi thì gói thành "không do AowVN ký".
 */
object PackSignature {
    /** Tiền tố tách miền: cùng khóa với config.signed.json nhưng chữ ký hai bên không dùng lẫn được. */
    const val DOMAIN = "monika-pack-sig-v1\n"
    private const val PREFIX = "monika-sig:"
    private const val V1 = "monika-sig:v1:"

    enum class Trust { OFFICIAL, UNSIGNED, TAMPERED }

    fun check(
        manifest: ByteArray,
        comment: String?,
        publicKeyHex: String = ConfigSignature.OFFICIAL_CONFIG_ED25519_PUBKEY_HEX,
    ): Trust {
        if (comment == null || !comment.startsWith(PREFIX)) return Trust.UNSIGNED
        val key = ConfigSignature.loadPublicKey(publicKeyHex) ?: return Trust.UNSIGNED
        if (!comment.startsWith(V1)) return Trust.TAMPERED
        val signature = ConfigSignature.decodeHex(comment.substring(V1.length))
            ?.takeIf { it.size == 64 } ?: return Trust.TAMPERED
        return if (ConfigSignature.verify(DOMAIN.toByteArray(Charsets.UTF_8) + manifest, signature, key)) Trust.OFFICIAL else Trust.TAMPERED
    }
}
