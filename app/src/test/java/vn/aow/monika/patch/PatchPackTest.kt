package vn.aow.monika.patch

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** G1: đọc gói `.monikapatch`. Mọi dữ liệu là byte giả tạo ngay trong test (không có ROM/patch thật). */
class PatchPackTest {
    @get:Rule val tmp = TemporaryFolder()

    private val patch = ByteArray(3000) { (it * 7).toByte() }
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun manifest(
        sha: String = sha256(patch),
        extra: String = "",
        sources: String = """[{"crc32":"A1B2C3D4","size":1048576,"nameHint":"Game (USA).sfc"}]""",
        formatVersion: Int = 1,
        patchUrl: String? = null,
    ) = """
        {
          "formatVersion": $formatVersion,
          "id": "aow-game-vi",
          "game": "Game gốc",
          "system": "snes",
          "patchFormat": "BPS",
          "patchFile": "patch.bps",
          "patchSha256": "$sha",
          "version": "1.0.0",
          "outputName": "Game (Việt hóa).sfc",
          ${patchUrl?.let { "\"patchUrl\": \"$it\"," } ?: ""}
          $extra
          "sources": $sources
        }
    """.trimIndent()

    private fun zip(vararg entries: Pair<String, ByteArray>): File {
        val f = tmp.newFile()
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, data) in entries) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
        }
        return f
    }

    private fun pack(m: String = manifest(), patchBytes: ByteArray = patch) =
        zip("manifest.json" to m.toByteArray(), "patch.bps" to patchBytes)

    private fun assertRejected(block: () -> Unit) {
        try { block(); fail("phải từ chối") } catch (e: PatchPackException) { assertTrue(e.message!!.isNotBlank()) }
    }

    @Test fun readsValidManifestAndNormalizesHash() {
        val m = PatchPack.readManifest(pack(), knownSystems = setOf("snes", "nes"))
        assertEquals("aow-game-vi", m.id)
        assertEquals(PatchFormat.BPS, m.patchFormat)
        assertEquals("a1b2c3d4", m.sources.single().crc32)
        assertEquals(1048576L, m.sources.single().size)
        assertFalse(m.sources.single().headerless)
        assertEquals(1, m.sources.single().disc)
        assertNull(m.patchUrl)
    }

    // ---------- chữ ký ----------

    /** Khóa dùng một lần cho test, sinh ngẫu nhiên mỗi lượt chạy. */
    private val signer = Ed25519PrivateKeyParameters(SecureRandom())
    private val publicHex = signer.generatePublicKey().encoded.joinToString("") { "%02x".format(it) }

    private fun comment(m: String, domain: String = PackSignature.DOMAIN): String {
        val s = Ed25519Signer().apply { init(true, signer) }
        val data = (domain + m).toByteArray()
        s.update(data, 0, data.size)
        return "monika-sig:v1:" + s.generateSignature().joinToString("") { "%02x".format(it) }
    }

    private fun signedPack(m: String, comment: String): File {
        val f = tmp.newFile()
        ZipOutputStream(f.outputStream()).use { z ->
            z.setComment(comment)
            for ((name, data) in listOf("manifest.json" to m.toByteArray(), "patch.bps" to patch)) {
                z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
            }
        }
        return f
    }

    private fun read(zip: File) = PatchPack.readManifest(zip, publicKeyHex = publicHex)

    @Test fun signedPackIsOfficialAndUnsignedIsNot() {
        assertEquals(true, read(signedPack(manifest(), comment(manifest()))).signed)
        assertEquals(false, read(pack()).signed)
        assertEquals(false, read(signedPack(manifest(), "ghi chú của người làm gói")).signed)
    }

    @Test fun withoutPackKeyNothingIsLabelled() {
        assertNull(PatchPack.readManifest(signedPack(manifest(), comment(manifest())), publicKeyHex = "").signed)
        assertNull(PatchPack.readManifest(pack(), publicKeyHex = "").signed)
    }

    @Test fun undecodableCommentMeansUnsigned() {
        val zip = pack()
        val bytes = zip.readBytes()
        // Bản ghi cuối zip (EOCD) kết thúc bằng 2 byte độ dài chú thích: đổi thành 2 rồi nối 2 byte không phải UTF-8.
        bytes[bytes.size - 2] = 2
        zip.writeBytes(bytes + byteArrayOf(0xC3.toByte(), 0x28))
        assertEquals(false, read(zip).signed)
    }

    @Test fun tamperedOrForeignSignatureIsRejected() {
        val good = comment(manifest())
        assertRejected { read(signedPack(manifest(sources = """[{"crc32":"00000000"}]"""), good)) }
        assertRejected { read(signedPack(manifest(), comment(manifest(), domain = ""))) }
        assertRejected { read(signedPack(manifest(), "monika-sig:v1:abcd")) }
        assertRejected { read(signedPack(manifest(), "monika-sig:v9:" + good.substringAfterLast(':'))) }
    }

    @Test fun extractsPatchAndChecksSha256() {
        val zip = pack()
        val m = PatchPack.readManifest(zip)
        val out = PatchPack.extractPatch(zip, m, tmp.newFolder("dest"))
        assertEquals("patch.bps", out.name)
        assertArrayEquals(patch, out.readBytes())
    }

    @Test fun wrongSha256IsRejectedAndLeavesNoFile() {
        val zip = pack(manifest(sha = "0".repeat(64)))
        val m = PatchPack.readManifest(zip)
        val dest = tmp.newFolder("dest")
        assertRejected { PatchPack.extractPatch(zip, m, dest) }
        assertEquals(0, dest.listFiles()!!.size)
    }

    @Test fun zipBombIsStoppedByRealByteCount() {
        val big = ByteArray(200_000) // nén rất nhỏ, giải ra lớn hơn giới hạn thử
        val zip = pack(manifest(sha = sha256(big)), big)
        val m = PatchPack.readManifest(zip)
        val dest = tmp.newFolder("dest")
        assertRejected { PatchPack.extractPatch(zip, m, dest, maxBytes = 100_000) }
        assertEquals(0, dest.listFiles()!!.size)
    }

    @Test fun zipSlipAndExtraEntriesAreRejected() {
        val m = manifest().toByteArray()
        assertRejected { PatchPack.readManifest(zip("manifest.json" to m, "../patch.bps" to patch)) }
        assertRejected { PatchPack.readManifest(zip("manifest.json" to m, "patch.bps" to patch, "x.txt" to byteArrayOf(1))) }
        assertRejected { PatchPack.readManifest(zip("manifest.json" to m, "dir/" to ByteArray(0))) }
        assertRejected { PatchPack.readManifest(zip("patch.bps" to patch)) }
        // patchFile trỏ ra ngoài thư mục đích.
        assertRejected { PatchPack.readManifest(zip("manifest.json" to manifest().replace("\"patch.bps\"", "\"../patch.bps\"").toByteArray(), "../patch.bps" to patch)) }
    }

    @Test fun notAZipIsRejected() {
        val f = tmp.newFile().apply { writeBytes("không phải zip".toByteArray()) }
        assertRejected { PatchPack.readManifest(f) }
    }

    @Test fun maliciousManifestIsRejected() {
        val ok = setOf("snes")
        fun parse(s: String) = PatchPack.parseManifest(s.toByteArray(), ok, emptyList())
        assertRejected { parse(manifest(extra = "\"lạ\": 1,")) }
        assertRejected { parse(manifest(sources = "[]")) }
        assertRejected { parse(manifest(sources = "[" + List(17) { """{"crc32":"a1b2c3d4"}""" }.joinToString(",") + "]")) }
        assertRejected { parse(manifest(sources = """[{"size":1}]""")) }
        assertRejected { parse(manifest(sources = """[{"crc32":"a1b2c3"}]""")) }
        assertRejected { parse(manifest(sources = """[{"crc32":"a1b2c3d4","disc":2}]""")) }
        assertRejected { parse(manifest(sources = """[{"crc32":"a1b2c3d4","size":-1}]""")) }
        assertRejected { parse(manifest(sources = """[{"crc32":"a1b2c3d4","x":[[[1]]]}]""")) }
        assertRejected { parse(manifest(sha = "xyz")) }
        assertRejected { parse(manifest().replace("\"snes\"", "\"gameboy-la\"")) }
        assertRejected { parse(manifest().replace("\"BPS\"", "\"BSDIFF\"")) }
        assertRejected { parse(manifest().replace("Game (Việt hóa).sfc", "../x.sfc")) }
        assertRejected { parse(manifest().replace("Game gốc", "a".repeat(257))) }
        assertRejected { parse(manifest().replace("\"aow-game-vi\"", "123")) }
        assertRejected { parse("[]") }
        assertRejected { parse("{") }
        assertRejected { PatchPack.parseManifest(ByteArray(64 * 1024 + 1) { ' '.code.toByte() }, ok, emptyList()) }
        assertRejected { PatchPack.parseManifest(byteArrayOf(0xC3.toByte(), 0x28), ok, emptyList()) }
    }

    @Test fun newerFormatAsksForUpdate() {
        try {
            PatchPack.parseManifest(manifest(formatVersion = 3, extra = "\"truongMoi\": 1,").toByteArray(), null, emptyList())
            fail()
        } catch (e: PatchPackException) {
            assertTrue(e.message!!.contains("cập nhật Monika"))
        }
    }

    @Test fun multiDiscAndHeaderless() {
        val m = PatchPack.parseManifest(
            manifest(sources = """[{"sha1":"${"AB".repeat(20)}","disc":1,"headerless":true},{"crc32":"00000001","disc":2}]""").toByteArray(),
            null, emptyList(),
        )
        assertEquals(listOf(1, 2), m.sources.map { it.disc })
        assertEquals("ab".repeat(20), m.sources[0].sha1)
        assertTrue(m.sources[0].headerless)
    }

    @Test fun patchUrlOnlyHttpsAndAllowedHost() {
        fun url(u: String, hosts: List<String>) =
            PatchPack.parseManifest(manifest(patchUrl = u).toByteArray(), null, hosts).patchUrl
        val hosts = listOf("github.com", "monika.aow.vn", "pixeldrain.com", "objects.githubusercontent.com")
        val ok = "https://github.com/aowvn-10diem/packs/releases/download/v1/x.bps"
        assertEquals(ok, url(ok, hosts))
        assertEquals("https://monika.aow.vn/patch/x.bps", url("https://monika.aow.vn/patch/x.bps", hosts))
        assertNull(url(ok, emptyList())) // bản Play / mặc định
        assertNull(url(ok, listOf("monika.aow.vn"))) // config chỉ thu hẹp
        assertNull(url("http://monika.aow.vn/a", hosts))
        assertNull(url("https://evil.example/a", listOf("evil.example"))) // config không mở rộng được danh sách APK
        assertNull(url("https://pixeldrain.com/api/file/abc", hosts)) // host tệp người dùng, không phải host gói
        assertNull(url("https://monika.aow.vn.evil.example/a", hosts))
        assertNull(url("https://user@monika.aow.vn/a", hosts))
        assertNull(url("https://monika.aow.vn:443/a", hosts))
        assertNull(url("https://github.com/nguoi-khac/repo/x.bps", hosts)) // sai chủ sở hữu
        assertNull(url("https://github.com/aowvn-10diem/../nguoi-khac/x.bps", hosts))
        assertNull(url("https://objects.githubusercontent.com/x.bps", hosts)) // chỉ dùng làm đích redirect
    }

    @Test fun jsonDepthIgnoresBracketsInStrings() {
        assertEquals(1, PatchPack.jsonDepth("""{"a":"[[[{{{"}"""))
        assertEquals(3, PatchPack.jsonDepth("""{"a":[{"b":"\"]"}]}"""))
    }
}
