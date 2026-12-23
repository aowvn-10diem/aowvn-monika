package vn.aow.monika.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import vn.aow.monika.config.ConfigSignature

class PackSignatureKeyTest {
    @Test fun `khoa goi dung dang va tach khoi khoa config`() {
        assertNotNull(ConfigSignature.loadPublicKey(PackSignature.PACK_ED25519_PUBKEY_HEX))
        assertNotEquals(ConfigSignature.OFFICIAL_CONFIG_ED25519_PUBKEY_HEX, PackSignature.PACK_ED25519_PUBKEY_HEX)
    }

    @Test fun `goi chua ky bi ghi la khong ro nguon khi app da co khoa`() {
        assertEquals(PackSignature.Trust.UNSIGNED, PackSignature.check(ByteArray(0), null))
    }
}
