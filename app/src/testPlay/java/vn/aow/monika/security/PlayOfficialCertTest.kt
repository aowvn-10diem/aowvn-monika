package vn.aow.monika.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.BuildConfig
import vn.aow.monika.config.SecurityConfig
import vn.aow.monika.security.OfficialCert.BuildTrust
import vn.aow.monika.ui.showsOfficialWarning
import java.io.File

/**
 * Tự kiểm chữ ký bản Play (PM 23/12): chứng thư chính thức là một dòng riêng trong scripts/play-config.py,
 * không dùng chung với bản GitHub. Ba trường hợp: chưa điền, khớp, lệch.
 */
class PlayOfficialCertTest {
    private val official = "1f".repeat(32)
    private val other = "2e".repeat(32)

    private fun configLine(): String {
        val script = listOf(File("scripts/play-config.py"), File("../scripts/play-config.py")).first { it.isFile }
        val match = Regex("^PLAY_OFFICIAL_CERT_SHA256 = '([0-9a-f]{64})?'", RegexOption.MULTILINE).find(script.readText())
            ?: throw AssertionError("thiếu dòng PLAY_OFFICIAL_CERT_SHA256")
        return match.groupValues[1]
    }

    @Test fun pinComesFromPlayConfigAndIsNotTheGithubCertificate() {
        assertEquals(configLine(), BuildConfig.PLAY_OFFICIAL_CERT_SHA256)
        assertEquals(BuildConfig.PLAY_OFFICIAL_CERT_SHA256, OfficialCertPin.OFFICIAL_APK_CERT_SHA256)
        assertNotEquals(SecurityConfig.OFFICIAL_CERT_SHA256, OfficialCertPin.OFFICIAL_APK_CERT_SHA256)
    }

    @Test fun notFilledYetShowsNoWarningAndIsNotOfficial() {
        val trust = OfficialCert.trustOf(other, other, "", debugBuild = false)
        assertEquals(BuildTrust.UNKNOWN, trust)
        assertFalse(showsOfficialWarning("library", trust))
    }

    @Test fun matchingCertificateIsOfficial() {
        val trust = OfficialCert.trustOf(official, official, official, debugBuild = false)
        assertEquals(BuildTrust.OFFICIAL, trust)
        assertFalse(showsOfficialWarning("library", trust))
    }

    @Test fun differentCertificateWarnsOnLibraryOnly() {
        val trust = OfficialCert.trustOf(other, other, official, debugBuild = false)
        assertEquals(BuildTrust.FOREIGN, trust)
        assertTrue(showsOfficialWarning("library", trust))
        assertFalse(showsOfficialWarning("settings", trust))
    }
}
