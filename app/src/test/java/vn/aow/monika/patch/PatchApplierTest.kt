package vn.aow.monika.patch

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.Adler32

/**
 * G1b: bộ áp patch. Mọi ROM và bản vá là byte giả tạo ngay trong test. Riêng xdelta có thêm 2 bản vá do
 * xdelta3 3.0.11 thật tạo từ chính dữ liệu giả [xdSource]/[xdTarget] (lệnh ghi cạnh hằng số).
 */
class PatchApplierTest {
    @get:Rule val tmp = TemporaryFolder()

    private val realMemory = PatchApplier.availableMemory
    private val realCollect = PatchApplier.collectGarbage

    /** Không để kết quả phụ thuộc RAM thật của máy chạy test; test nào cần máy ít RAM thì tự đặt lại. */
    @Before fun roomyMachine() {
        PatchApplier.availableMemory = { 1L shl 30 }
    }

    @After fun restoreMemory() {
        PatchApplier.availableMemory = realMemory
        PatchApplier.collectGarbage = realCollect
    }

    private fun rom(n: Int, seed: Int = 7) = ByteArray(n) { ((it * 31 + seed) xor (it shr 8)).toByte() }

    private fun run(source: ByteArray, patch: ByteArray, expected: PatchFormat? = null): ByteArray {
        val p = tmp.newFile().apply { writeBytes(patch) }
        val out = File(tmp.newFolder(), "out.bin")
        SeekableSource.of(source).use { PatchApplier.apply(it, p, out, expected) }
        assertFalse(File(out.parentFile, "out.bin.part").exists())
        return out.readBytes()
    }

    private fun assertFails(contains: String, block: () -> Unit) {
        try { block(); fail("phải báo lỗi") } catch (e: PatchException) {
            assertTrue("\"${e.message}\" phải chứa \"$contains\"", e.message!!.contains(contains))
        }
    }

    private fun bytes(block: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(block).toByteArray()
    private fun ByteArrayOutputStream.s(t: String) = write(t.toByteArray(Charsets.ISO_8859_1))
    private fun ByteArrayOutputStream.u8(v: Int) = write(v)
    private fun ByteArrayOutputStream.le(v: Long, n: Int) { for (i in 0 until n) write(((v shr (8 * i)) and 0xFF).toInt()) }
    private fun ByteArrayOutputStream.be32(v: Long) { for (i in 3 downTo 0) write(((v shr (8 * i)) and 0xFF).toInt()) }
    private fun ByteArrayOutputStream.pad(n: Int) = write(ByteArray(n))
    private fun ByteArrayOutputStream.vint(v0: Long) { // VCDIFF: byte cao trước
        val groups = ArrayList<Int>(); var v = v0
        do { groups += (v and 0x7F).toInt(); v = v shr 7 } while (v > 0)
        for (i in groups.indices.reversed()) write(groups[i] or if (i > 0) 0x80 else 0)
    }

    // ---------- nhận diện ----------

    @Test fun detectsBySignature() {
        fun d(s: String) = PatchFormats.detect(s.toByteArray(Charsets.ISO_8859_1))
        assertEquals(PatchFormat.IPS, d("PATCH"))
        assertEquals(PatchFormat.BPS, d("BPS1"))
        assertEquals(PatchFormat.UPS, d("UPS1"))
        assertEquals(PatchFormat.PPF, d("PPF30"))
        assertEquals(PatchFormat.APS, d("APS10\u0001"))
        assertEquals(PatchFormat.APS, d("APS1\u0010\u0000\u0000"))
        assertEquals(PatchFormat.RUP, d("NINJA2"))
        assertEquals(PatchFormat.XDELTA, PatchFormats.detect(byteArrayOf(0xD6.toByte(), 0xC3.toByte(), 0xC4.toByte(), 0, 0)))
        assertNull(d("PPF40"))
        assertNull(d("BSDIFF40"))
        assertTrue(PatchFormats.unsupportedMessage("BSDIFF40".toByteArray()).contains("chưa hỗ trợ"))
        assertFails("chưa hỗ trợ") { run(rom(10), "BSDIFF40xxxxxxxx".toByteArray()) }
    }

    @Test fun declaredFormatMustMatchSignature() {
        val ips = bytes { s("PATCH"); s("EOF") }
        assertFails("khai báo") { run(rom(10), ips, PatchFormat.BPS) }
        assertArrayEquals(rom(10), run(rom(10), ips, PatchFormat.IPS))
    }

    @Test fun ipsThroughApplierAndHeaderlessSlice() {
        val headered = ByteArray(512) + rom(1024)
        val ips = bytes { s("PATCH"); u8(0); u8(0); u8(0); u8(0); u8(1); u8(0x42); s("EOF") } // ghi 0x42 vào byte 0
        val p = tmp.newFile().apply { writeBytes(ips) }
        val out = File(tmp.root, "x.sfc")
        SeekableSource.of(headered).use { s -> s.slice(512).use { PatchApplier.apply(it, p, out) } }
        val want = rom(1024).also { it[0] = 0x42 }
        assertArrayEquals(want, out.readBytes())
        // Không ghi đè tệp đã có.
        try { SeekableSource.of(headered).use { PatchApplier.apply(it, p, out) }; fail() } catch (e: java.io.IOException) { assertFalse(e is PatchException) }
    }

    @Test fun fileSourceReadsByPosition() {
        val f = tmp.newFile().apply { writeBytes(rom(3000)) }
        SeekableSource.of(f).use { s ->
            assertEquals(3000L, s.size)
            val b = ByteArray(10)
            s.readPadded(2995, b, 0, 10)
            assertArrayEquals(rom(3000).copyOfRange(2995, 3000) + ByteArray(5), b)
        }
    }

    // ---------- xdelta / VCDIFF ----------

    private fun xdSource() = ByteArray(40000) { (((it * 31 + 7) xor (it shr 8)) and 0xFF).toByte() }
    private fun xdTarget(): ByteArray {
        val t = xdSource()
        val viet = "Viet hoa ".repeat(12).toByteArray().copyOf(100)
        System.arraycopy(viet, 0, t, 1000, 100)
        return t.copyOfRange(0, 5000) + ByteArray(500) { (it * 3).toByte() } + t.copyOfRange(5000, t.size) +
            ByteArray(3000) { ((it * it) shr 3).toByte() }
    }

    /** `xdelta3 -e -S none -W 16384 -s src tgt` (xdelta3 3.0.11): có phần đầu ứng dụng, Adler-32, nhiều cửa sổ. */
    private val XDELTA3_NONE =
            "1sPEAAQRdGd0LmJpbi8vc3JjLmJpbi8F/AwAgi+BgAAAggkSCCUcy+5WaWV0IGhvYSAAAwYJDA8SFRgbHiEkJyotMDM2OTw/QkVI" +
            "S05RVFdaXWBjZmlsb3J1eHt+gYSHio2Qk5aZnJ+ipairrrG0t7q9wMPGyczP0tXY297h5Ofq7fDz9vn8/wIFCAsOERQXGh0gIyYp" +
            "LC8yNTg7PkFER0pNUFNWWVxfYmVoa25xdHd6fYCDhomMj5KVmJueoaSnqq2ws7a5vL/CxcjLztHU19rd4OPm6ezv8vX4+/4BBAcK" +
            "DRATFhkcHyIlKCsuMTQ3Oj1AQ0ZJTE9SVVhbXmFkZ2ptcHN2eXx/goWIi46RlJeanaCjpqmsr7K1uLu+wcTHys3Q09bZ3N/i5ejr" +
            "7vH09/r9E4doCiNbE548AYIAI4F0U9UEAAmITIIAnjwFgYAA/AwQgYAAAAAEAfuv4dITgYAAAAW8NIH8DIgX02wAiAAJA6blknMA" +
            "AAABAgMEBggKDA8SFRgcICQoLTI3PEJITlRbYmlweICIkJmiq7S+yNLc5/L9CBQgLDhFUl9seoiWpLPC0eDwABAgMUJTZHaImqy/" +
            "0uX4DCA0SF1yh5yyyN70CyI5UGiAmLDJ4vsULkhifJeyzegEIDxYdZKvzOoIJkRjgqHA4AAgQGGCo8TmCCpMb5K12PwgRGiNstf8" +
            "IkhulLviCTBYgKjQ+SJLdJ7I8hxHcp3I9CBMeKXS/yxaiLbkE0JxoNAAMGCRwvMkVoi67B9ShbjsIFSIvfInXJLI/jRrotkQSIC4" +
            "8Clim9QOSIK89zJtqOQgXJjVEk+MyghGhMMCQYDAAECAwQJDhMYISozPElWY3CBkqO0yd7wCSI7UG2Kp8DiAyBBZous0fsgSXKfy" +
            "PYjUIGy4BVKf7DqI1iRzwhFgsABQoPFCk+Q2iNosf9IleMwgdMgdcscccsgedMsiedAogNgwieI7lO5IovxXsg1oxCB82DWS70yq" +
            "CGbEI4LhQKAAYMAhguNEpghqzC+S9Vi8IIToTbIXfOJIrhR74kmwGIDoULkii/ReyDKcB3LdSLQgjPhl0j+sGoj2ZNNCsSCQAHDg" +
            "UcIzpBaI+mzfUsU4rCCUCH3yZ9xSyD60K6IZkAiA+HDpYttUzkjCPLcyrSikIJwYlRKPDIoIhgSDAoEAgACAAIECgwSGCIoMjxKV" +
            "GJwgpCitMrc8wkjOVNti6XD4gAiQGaIrtD7IUtxn8n0IlCCsOMVS32z6iBakM8JR4HAAkCCxQtNk9ogarD/SZfiMILRI3XIHnDLI" +
            "XvSLIrlQ6IAYsEniexSuSOJ8F7JN6IQgvFj1ki/MagimROOCIcBgAKBA4YIjxGYIqkzvkjXYfCDEaA2yV/yiSO6UO+KJMNiAKNB5" +
            "Ist0HshyHMdyHch0IMx4JdJ/LNqINuSTQvGgUACwYBHCcyTWiDrsn1IFuGwg1Ig98qdcEsh+NOuiWRDIgDjwqWIb1I5IArx3Mu2o" +
            "ZCDcmFUSz4xKCMaEQwLBgEAAwIBBAsOERgjKjE8S1ZhcIOSobTL3vIJIDtSbYinwuIBIENmiazT+yJJcJ/K9iFQg7LiFUh/suohW" +
            "JPPCkWAwANCgcUIT5LaIWiz/0qV4TCD0yJ1yRxzyyJ50SyL50KiAWDAJ4ruUbkgi/NeyjWhEIPzYtZJvTCoI5sSjgmFAIADgwKGC" +
            "Y0QmCOrMr5J1WDwgBOjNspd8YkguFPviybCYgGhQOSIL9N7IspyHcl1INCAM+OXSv6yaiHZkU0IxIBAA8ODRwrOkloh6bF9SRTgs" +
            "IBQI/fLn3NLIvrSropmQiIB4cGliW1ROSEI8NzItKCQgHBgVEg8MCggGBAMCAQAAE7w0AYgAI484AIgA"

    /** `xdelta3 -e -s src tgt` mặc định của bản Debian: khai nén thứ cấp LZMA. */
    private val XDELTA3_DEFAULT =
            "1sPEAAUCEXRndC5iaW4vL3NyYy5iaW4vBYK4QACKYILTbAeJdjcnvaVAT4oE/Td6WFoAAAD/EtlBAgAhAQwAAACPmEGc4AUDBNVd" +
            "ACsaSKd1GTlKtMVWlYGfvt7XE+KlZKiw7pjSX8IWSG86+j09KCWRWUKMC7zFsQqB22apC4nzn1EKdkoEOisfgK2Hs/5pmfniAFDC" +
            "7vXV4Q3Zoa9qnx4I6ytjF0fbnsMWjTAfja5Aq7goJq2X27eVr4TF858TRMVPbFm91vGu13ecIkpfFXJbWP7pJZ9XwC4kgYjiyntw" +
            "BQQTK3rCLWZiuS/k7jaojDdtyT7fH1C/S1LpLTUjnIvMgmCKVBVNI2fdTMS10iiQwW+cKgq26CD5XiJetDH5ptuEqHMpzUEWcrfv" +
            "Ye3vdO+RhsgdvmPH/zH9NsCbOw+kTy7H/MyRnRuwxgaPVD0DbTcGDw8TzN9DX04hs8aD88c+Jb5xY2pQi/KoPM55PA6slYouqFg9" +
            "yxxPjwV/5yxNV5bFcDebts6BoM46udu6OQ7NVghRBGN38L4rrlAD7/Lt173H96KI/JYR5Dt53fysrM1HTT5OPN0sIJtH10Y2P7rv" +
            "Flb1oG33ma4XRVWnfPg0bLvKbII4LWChDsUGsFfNrkVGP2CjT48CAgn7tc4i+7wtIlkWa3AGDTgcY4GA4I0i0xbo8hyI9y3t73V9" +
            "iJLhTmEhtIGmjnEqu8LZ70TyvYu/DLnNk6SF1on45mmMBijmGlAKrapIy/vGVUtsHNugRwfhNVcei6dYyxA+1HyHUJ76PdJ5GgDu" +
            "JSfm/NyT5yXrn2wU0/0+k9E9S0vg00zqIGmO6N1LfHiUyJPZsM+KTDArQPef/I3GChJuuKoJ/H+mSpDAGmtN+1NfwpbIb00L3SkX" +
            "jYZKGdYsU+eOdRpZ01X1brOGJD9tlzy0DJqZY16RwLombPIHgeZCURN7GUFa7GA2uZDDmChSlephH0rryiF76qDDJhxacCrP5ktL" +
            "f0C7wrSA4pJ24rhwYjOmsPubaY03MAZ+3m6Y2fHdJOzYshSRfTm2YB3xsiX7Ei4/qIl8VwUHDJx35YG0Xj7aETbyi0zGs9vwYyz4" +
            "UBzu3SgrYxk7aHIjB+7PB8biMoZ/saI/Q1UKCisRuNtRiZWfYWE8dsRsSS5tjQbaptJKbqg7rnOncKwp2ZkDitH3bJ07CjGfC3yI" +
            "Kd8QV7tfP5VZzw2OgCS2fdaNHTHnA08pVMvRA/zPP3jCYJnd5aGhTxCfzCVCkwK2qgQaixCPzeCBB14s89y4RDV3vUMyD1oq0uT0" +
            "28at2thjm0x2aJmgrbTO2D79DtPL98FxhhIias6OrzJrZ1AZ1S3t16J90L8bq+h92snsWajqhb5Hs0UiooC5Zm+mVeodRJU7qumL" +
            "I2va2NbFrPLPTjYBjzHA6Ep8ttiDbW9ZDJa3pVk0IBmLv44AuGdIoCBqIvrrPa0T1j8jBZXo4hOP1/qj3rKKnGOZ2nI8bPB36mlF" +
            "5b4wqRP9tlCzOz8v6KYd+6Mz1AqdRb6D+M/bcrgXWkYm890zeFVI/sbTXZ1J/DahhBuh5Fq6HEDVTv6zIwBtEkhh0Vws+cY89JZe" +
            "cOA+Pqgr4Aq3fC48GRtw/vGOTFHqJr6BmRCW2BLtlBeZzwyNa9KrXR9lGtrGRPqzTkU2eIWCynab9i6Vi2wQd4E453Rsn/TOs4nv" +
            "VT/Vv08ONpXh6DjIQKuy+2JqJj85wVNJDY1DpJo31QejfdVgAAAb/Td6WFoAAAD/EtlBAgAhAQwAAACPmEGcAQAaE4doCiNbE548" +
            "AYIAI4F0U4KROAtlAYdxI484C/03elhaAAAA/xLZQQIAIQEMAAAAj5hBnAEACgAJiEyCAJ48BIgA"

    @Test fun realXdelta3PatchWithoutSecondaryCompression() {
        assertArrayEquals(xdTarget(), run(xdSource(), Base64.getDecoder().decode(XDELTA3_NONE), PatchFormat.XDELTA))
    }

    @Test fun realXdelta3DefaultPatchWithLzmaSecondary() {
        val patch = Base64.getDecoder().decode(XDELTA3_DEFAULT)
        assertEquals(0x05, patch[4].toInt()) // có VCD_DECOMPRESS
        assertEquals(2, patch[5].toInt())    // bộ nén thứ cấp LZMA
        assertArrayEquals(xdTarget(), run(xdSource(), patch))
    }

    @Test fun djwSecondaryIsUnsupported() {
        val src = rom(100)
        val p = bytes {
            u8(0xD6); u8(0xC3); u8(0xC4); u8(0); u8(0x01); u8(1) // khai DJW
            window(this, 0x01, 100, 0, src.copyOf(4), ByteArray(0), bytes { u8(19 + 1) }, bytes { vint(0) })
        }
        assertArrayEquals(src.copyOf(4), run(src, p)) // cửa sổ không nén vẫn giải được
        p[5 + 1 + 1 + 1 + 1 + 1 + 1] = 1 // Delta_Indicator của cửa sổ
        assertFails("DJW") { run(src, p) }
    }

    @Test fun realXdelta3PatchOnWrongRomFails() {
        val wrong = xdSource().also { it[100] = (it[100] + 1).toByte() }
        assertFails("tổng kiểm") { run(wrong, Base64.getDecoder().decode(XDELTA3_NONE)) }
    }

    /** Một cửa sổ VCDIFF tự dựng với mã lệnh chỉ định. */
    private fun window(
        out: ByteArrayOutputStream, winInd: Int, segLen: Long, segPos: Long, target: ByteArray,
        data: ByteArray, inst: ByteArray, addr: ByteArray, adler: Long? = Adler32().also { it.update(target) }.value,
        deltaInd: Int = 0,
    ) = with(out) {
        u8(winInd or if (adler != null) 0x04 else 0)
        if (winInd and 3 != 0) { vint(segLen); vint(segPos) }
        val body = bytes {
            vint(target.size.toLong()); u8(deltaInd); vint(data.size.toLong()); vint(inst.size.toLong()); vint(addr.size.toLong())
            if (adler != null) be32(adler)
            write(data); write(inst); write(addr)
        }
        vint(body.size.toLong()); write(body)
    }

    private fun vcdHeader(out: ByteArrayOutputStream) = with(out) { u8(0xD6); u8(0xC3); u8(0xC4); u8(0); u8(0) }

    @Test fun vcdiffAddressCacheModesAndTargetWindow() {
        val src = rom(1000)
        // Cửa sổ 1 (nguồn = cả ROM, dài 1000):
        //  COPY mode 0 (19+0*16) size 10 tại 100 → near[0]=100, same[100]=100
        //  COPY mode 2 near[0]+50 = 150, size 4 (mã 19+2*16+1 = size 4)
        //  COPY mode 6 same[byte 100] = 100, size 4 (mã 19+6*16+1)
        //  ADD size 3 (mã 4) "abc"; RUN size 5 (mã 0, varint 5) 'z'
        //  COPY mode 1 HERE: here = 1000 + 26, lùi 8 → 1018 = "abc" vừa ghi, size 6 (mã 19+16, varint 6)
        val inst = bytes {
            u8(19); vint(10); u8(19 + 2 * 16 + 1); u8(19 + 6 * 16 + 1); u8(4); u8(0); vint(5); u8(19 + 16); vint(6)
        }
        val addr = bytes { vint(100); vint(50); u8(100); vint(8) }
        val data = bytes { s("abc"); s("z") }
        val w1 = src.copyOfRange(100, 110) + src.copyOfRange(150, 154) + src.copyOfRange(100, 104) +
            "abczzzzzabczzz".toByteArray()
        // Cửa sổ 2: VCD_TARGET, đoạn = 8 byte đầu của đầu ra, chép lại đoạn đó (mode 0 địa chỉ 0, size 8 → mã 19+5).
        val w2 = w1.copyOfRange(0, 8)
        val patch = bytes {
            vcdHeader(this)
            window(this, 0x01, 1000, 0, w1, data, inst, addr)
            window(this, 0x02, 8, 0, w2, ByteArray(0), bytes { u8(19 + 5) }, bytes { vint(0) })
        }
        assertArrayEquals(w1 + w2, run(src, patch))
    }

    @Test fun vcdiffRejectsCorruptionAndUnsupported() {
        val src = rom(100)
        fun one(adler: Long? = null, inst: ByteArray = bytes { u8(19 + 1) }, addr: ByteArray = bytes { vint(0) }) = bytes {
            vcdHeader(this); window(this, 0x01, 100, 0, src.copyOf(4), ByteArray(0), inst, addr, adler ?: Adler32().also { it.update(src, 0, 4) }.value)
        }
        assertArrayEquals(src.copyOf(4), run(src, one()))
        assertFails("tổng kiểm") { run(src, one(adler = 1)) }
        assertFails("hỏng") { run(src, one(addr = bytes { vint(500) })) } // địa chỉ vượt
        assertFails("cắt cụt") { run(src, one().copyOf(one().size - 2)) }
        // Bảng mã riêng.
        assertFails("chưa hỗ trợ") { run(src, bytes { u8(0xD6); u8(0xC3); u8(0xC4); u8(0); u8(0x02) }) }
        // Cửa sổ có cờ nén thứ cấp.
        val compressed = one()
        val i = 5 + 1 + 1 + 1 + 1 + 1 // header 5, winInd, segLen, segPos, deltaLen, targetLen → Delta_Indicator
        compressed[i] = 1
        assertFails("nén thứ cấp") { run(src, compressed) }
    }

    /** Bản vá lạ tự khai khối lớn: báo hỏng trước khi cấp mảng, không để OutOfMemoryError làm sập app. */
    @Test fun vcdiffSelfDeclaredHugeSectionsAreRejectedBeforeAllocating() {
        val src = rom(100)
        // Khối dữ liệu nén LZMA khai 100 MB sau giải nén cho cửa sổ đích 4 byte.
        val hugeLzma = bytes {
            u8(0xD6); u8(0xC3); u8(0xC4); u8(0); u8(0x01); u8(2)
            window(this, 0x01, 100, 0, src.copyOf(4), bytes { vint(100L * 1024 * 1024); u8(0xFD); u8(0x37) },
                bytes { u8(19 + 1) }, bytes { vint(0) }, deltaInd = 0x01)
        }
        assertFails("khối quá lớn") { run(src, hugeLzma) }
        // Khối khai 50 MB nhưng cả tệp vá chỉ vài chục byte.
        val longerThanFile = bytes {
            vcdHeader(this)
            u8(0x01); vint(100); vint(0); vint(20); vint(4); u8(0); vint(50L * 1024 * 1024); vint(1); vint(1)
            u8(19 + 1); vint(0)
        }
        assertFails("cắt cụt") { run(src, longerThanFile) }
        // Cửa sổ đích quá lớn.
        val hugeWindow = bytes {
            vcdHeader(this)
            u8(0x01); vint(100); vint(0); vint(20); vint(XdeltaPatcher.MAX_TARGET_WINDOW + 1); u8(0); vint(0); vint(0); vint(0)
        }
        assertFails("quá lớn") { run(src, hugeWindow) }
    }

    /** Máy ít RAM: báo lỗi tiếng Việt thay vì OutOfMemoryError, không để lại tệp dở. */
    @Test fun lowMemoryReportsReadableErrorInsteadOfCrashing() {
        val saved = PatchApplier.availableMemory
        PatchApplier.availableMemory = { 1L * 1024 * 1024 }
        try {
            val ips = bytes { s("PATCH"); u8(0); u8(0); u8(0); u8(0); u8(1); u8(0x42); s("EOF") }
            assertFails("không đủ bộ nhớ") { run(rom(1024), ips) }
            assertFails("không đủ bộ nhớ") { run(xdSource(), Base64.getDecoder().decode(XDELTA3_DEFAULT)) }
        } finally {
            PatchApplier.availableMemory = saved
        }
        assertArrayEquals(xdTarget(), run(xdSource(), Base64.getDecoder().decode(XDELTA3_DEFAULT)))
    }

    /** Lần đo đầu thiếu vì rác chưa thu gom: thu gom rồi đo lại, đủ thì vá tiếp. */
    @Test fun garbageIsCollectedBeforeReportingLowMemory() {
        var collected = 0
        PatchApplier.availableMemory = { if (collected == 0) 1L shl 20 else 1L shl 30 }
        PatchApplier.collectGarbage = { collected++ }
        assertArrayEquals(xdTarget(), run(xdSource(), Base64.getDecoder().decode(XDELTA3_DEFAULT)))
        assertTrue(collected > 0)
    }

    /** Kích thước đầu ra do bản vá khai: chặn số vô lý và kiểm dung lượng trống theo số đó. */
    @Test fun declaredOutputSizeIsCheckedBeforeWriting() {
        val f = tmp.newFile()
        java.io.RandomAccessFile(f, "rw").use { raf ->
            SeekableSource.of(rom(100)).use { src ->
                assertFails("vô lý") { PatchIo.copyInto(src, raf, PatchIo.MAX_OUTPUT + 1) }
                var asked = -1L
                PatchIo.copyInto(src, raf, 5000, reserve = { asked = it })
                assertEquals(5000L, asked)
                assertEquals(5000L, raf.length())
                assertFails("dung lượng") { PatchIo.copyInto(src, raf, 200, reserve = { throw PatchException("Không đủ dung lượng trống") }) }
            }
        }
    }

    // ---------- PPF ----------

    private fun ppfHeader(out: ByteArrayOutputStream, version: Int) = with(out) {
        s("PPF${version}0"); u8(version - 1); s("Monika test".padEnd(50))
    }

    private fun diz(out: ByteArrayOutputStream, lenBytes: Int) = with(out) {
        val text = "Ban Viet hoa thu"
        s("@BEGIN_FILE_ID.DIZ"); s(text); s("@END_FILE_ID.DIZ"); le(text.length.toLong(), lenBytes)
    }

    @Test fun ppf1() {
        val src = rom(5000)
        val patch = bytes { ppfHeader(this, 1); le(10, 4); u8(3); s("VNM"); le(4000, 4); u8(1); u8(0) }
        val want = src.copyOf().also { "VNM".toByteArray().copyInto(it, 10); it[4000] = 0 }
        assertArrayEquals(want, run(src, patch, PatchFormat.PPF))
    }

    @Test fun ppf2WithSizeBlockCheckAndDiz() {
        val src = rom(0x9320 + 4096)
        val patch = bytes {
            ppfHeader(this, 2); le(src.size.toLong(), 4); write(src, 0x9320, 1024)
            le(0x20, 4); u8(2); s("OK"); diz(this, 4)
        }
        assertArrayEquals(src.copyOf().also { "OK".toByteArray().copyInto(it, 0x20) }, run(src, patch))
        assertFails("kích thước") { run(src + byteArrayOf(1), patch) }
        val other = src.copyOf().also { it[0x9320 + 5] = (it[0x9320 + 5] + 1).toByte() }
        assertFails("khối kiểm tra") { run(other, patch) }
    }

    @Test fun ppf3WithUndoBlockCheckAndDiz() {
        val src = rom(0x80A0 + 2048)
        val patch = bytes {
            ppfHeader(this, 3); u8(1); u8(1); u8(1); u8(0); write(src, 0x80A0, 1024) // ảnh GI, có block check, có undo
            le(0x1_0000L - 0x10000 + 7, 8); u8(2); s("HI"); write(src, 7, 2)
            diz(this, 2)
        }
        assertArrayEquals(src.copyOf().also { "HI".toByteArray().copyInto(it, 7) }, run(src, patch))
    }

    /**
     * Dạng Rom Patcher JS xuất khi ROM đích dài hơn: PPF3 không block check, khối ghi quá cuối ảnh, FILE_ID.DIZ có
     * độ dài 2 byte + 2 byte 0. Tệp dài ra (khoảng trống là 0); ghi quá trần thì báo lỗi.
     */
    @Test fun ppf3GrowsImageLikeRomPatcherJs() {
        val src = rom(10000)
        val grow = bytes {
            ppfHeader(this, 3); u8(0); u8(0); u8(0); u8(0)
            le(50, 8); u8(3); s("VNM")
            le(src.size + 3L, 8); u8(2); s("AB")
            diz(this, 4)
        }
        val want = src.copyOf(src.size + 5).also { "VNM".toByteArray().copyInto(it, 50); "AB".toByteArray().copyInto(it, src.size + 3) }
        assertArrayEquals(want, run(src, grow, PatchFormat.PPF))
        val tooFar = bytes { ppfHeader(this, 3); u8(0); u8(0); u8(0); u8(0); le(src.size + 65L * 1024 * 1024, 8); u8(1); u8(1) }
        assertFails("quá xa") { run(src, tooFar) }
    }

    // ---------- APS ----------

    @Test fun apsN64WithCartCheckAndRle() {
        val src = rom(0x2000)
        val patch = bytes {
            s("APS10"); u8(1); u8(0); s("".padEnd(50))
            u8(1); write(src, 0x3C, 3); write(src, 0x10, 8); pad(5)
            le(0x2100, 4) // đầu ra dài hơn
            le(0x100, 4); u8(2); s("AB")
            le(0x2050, 4); u8(0); u8(0x55); u8(16) // RLE
        }
        val want = src.copyOf(0x2100).also { "AB".toByteArray().copyInto(it, 0x100); java.util.Arrays.fill(it, 0x2050, 0x2060, 0x55) }
        assertArrayEquals(want, run(src, patch, PatchFormat.APS))
        assertFails("mã cart") { run(src.copyOf().also { it[0x3C] = 0 }, patch) }
    }

    @Test fun apsGbaXorBlocksWithCrc16() {
        val src = rom(0x18000)
        val dst = src.copyOf(0x20000).also { "Viet".toByteArray().copyInto(it, 0x10) ; it[0x1FFFF] = 9 }
        val patch = bytes {
            s("APS1"); le(src.size.toLong(), 4); le(dst.size.toLong(), 4)
            for (off in intArrayOf(0, 0x10000)) {
                val a = src.copyOfRange(off, minOf(off + 0x10000, src.size)).copyOf(0x10000)
                val b = dst.copyOfRange(off, off + 0x10000)
                le(off.toLong(), 4); le(ApsPatcher.crc16(a).toLong(), 2); le(ApsPatcher.crc16(b).toLong(), 2)
                write(ByteArray(0x10000) { (a[it].toInt() xor b[it].toInt()).toByte() })
            }
        }
        assertArrayEquals(dst, run(src, patch))
        assertFails("CRC16") { run(src.copyOf().also { it[3] = (it[3] + 1).toByte() }, patch) }
    }

    @Test fun crc16CcittFalseCheckValue() {
        assertEquals(0x29B1, ApsPatcher.crc16("123456789".toByteArray())) // giá trị kiểm chuẩn của CRC-16/CCITT-FALSE
    }

    // ---------- RUP ----------

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b)
    private fun ByteArrayOutputStream.vlv(v: Long) {
        var n = 0; var x = v; while (x > 0) { n++; x = x shr 8 }
        u8(n); le(v, n)
    }

    private fun rupFile(out: ByteArrayOutputStream, src: ByteArray, dst: ByteArray, records: List<Pair<Int, Int>>) = with(out) {
        u8(1); vlv(8); s("game.iso"); u8(0); vlv(src.size.toLong()); vlv(dst.size.toLong()); write(md5(src)); write(md5(dst))
        if (src.size != dst.size) {
            s(if (dst.size > src.size) "A" else "M")
            val extra = if (dst.size > src.size) dst.copyOfRange(src.size, dst.size).map { (it.toInt() xor 0xFF).toByte() }.toByteArray()
            else src.copyOfRange(dst.size, src.size)
            vlv(extra.size.toLong()); write(extra)
        }
        for ((off, len) in records) {
            u8(2); vlv(off.toLong()); vlv(len.toLong())
            write(ByteArray(len) { (src.getOrElse(off + it) { 0 }.toInt() xor dst[off + it].toInt()).toByte() })
        }
    }

    @Test fun rupMultiFilePicksMatchingSourceAndChecksMd5() {
        val src = rom(4000); val dst = src.copyOf(4500).also { "Viet hoa".toByteArray().copyInto(it, 300); for (i in 4000 until 4500) it[i] = i.toByte() }
        val other = rom(4000, seed = 99)
        val patch = bytes {
            s("NINJA2"); pad(0x800 - 6)
            rupFile(this, other, other.copyOf().also { it[0] = 1 }, listOf(0 to 1))
            rupFile(this, src, dst, listOf(300 to 8))
            u8(0)
        }
        assertArrayEquals(dst, run(src, patch, PatchFormat.RUP))
        assertFails("MD5") { run(rom(4000, seed = 5), patch) }
        // Đích ngắn hơn nguồn (overflow M).
        val shorter = src.copyOf(3000).also { it[1] = 7 }
        val p2 = bytes { s("NINJA2"); pad(0x800 - 6); rupFile(this, src, shorter, listOf(1 to 1)); u8(0) }
        assertArrayEquals(shorter, run(src, p2))
    }

    // ---------- Bản vá thật do Rom Patcher JS 3.1.0 tạo ----------
    // Tạo bằng `node gen.js` (Rom Patcher JS 3.1.0, gói npm rom-patcher) từ chính dữ liệu giả dưới đây: PPF3, APS N64 và
    // RUP dùng hàm buildFromRoms của công cụ; APS GBA dùng lớp APSGBA và CRC16 của công cụ vì công cụ không có hàm dựng.
    // Công cụ tự áp lại từng bản vá ra đúng ảnh đích trước khi in. Lưu dạng gzip rồi base64 cho gọn.

    private val RP_PPF3 =
            "H4sIAAAAAAACAwsIcDM2YApILEnOUEhJLU4uyiwoyczPYyAGpEBp/rDM1BKFjPxEBd/8vMzsxB3cEPH/cvZ3/s7aHVEpZn7l66TN" +
            "AYV5/DpnX3Wv8ExjVzn6qHmBY528zd1fs3dElombXP00eUOgXz6P7qnXHSvd0llUDz1uWBhXL2N76/eMnYEFwkZXv0zfttIjm0v3" +
            "zPu+hQ7JTKpHnrftjKiWsr3zf97GgGIh0yvfp3Wu8M7i1Tn/rnGBcxKryvFnM3dEV8na3P83cUNwkajJ9W8vO1Z75fLon3vYsNgp" +
            "lUX92M8Zu6NqZezvfZywOahUxPzayRfdq3xz+PUOPmhe5JrCrnbzx+xdsTXydhc/TN4UWiJupnnidddan3w+xQOPm5a6pLNZ3vg9" +
            "a29MvZzhhc+TtoaUi3FqnH7Vu8Y/j1Hh8KPWJe7beSDhoJsmaXH719w98XWCBpc/Td0SXpbJoX3qbc96v0QG5UNPW5a7VUpY3/o7" +
            "Z39coYDxpYX80NBj5xOVUdYytLB38w2JTsosKK9r7Zk8a+GK9dv2Hjl96eaD5+++/mHmEpSQV9M1sXbyDAiPS80prmrs6J82d8nq" +
            "TTsPHD939c7jVx9//GfjFZFW0jQwt3P1CY5KzMgvq23pnjRzwfJ1W/ccPnXxxv1nb7/8ZuIUEJdT1TG2cvTwD4tNyS6qbGjvmzpn" +
            "8aqNO/YfO3vl9qOXH77/Y+URllLU0DezdfEOikxIzyutae6aOGP+srVbdh86eeH6vadvPv9i5OAXk1XRNrJ0cPcLjUnOKqyob+ud" +
            "MnvRyg3b9x09c/nWwxfvv/1l4RaSVFDXM7Vx9gqMiE/LLalu6pwwfd7SNZt3HTxx/trdJ68//VwoAAkHbRLCAQCApX/xzgIAAA=="

    private val RP_APSN64 =
            "H4sIAAAAAAACA3MMCDY0YGTIy1dISS1OLsosKMnMz2MgAjD6hXl8FzMNKZ608QJYwESRgYGBiYGBYZUGgwADA3NYZiqLAAMDt0JG" +
            "fqKCb35eZnYiowIDw39WLn4RSTllDV0jcxtHN++A0Kj4lMy84orapvaeidNmL1i6av2WnfsOnzh76fqdh89ef/j66z8LJ5+whKyS" +
            "uo6hmbWDq5d/SGRcckZuUXlNY1v3hKmz5i9ZuW7zjr2Hjp+5eO32g6ev3n/5+Y+Zg1dIXEZRTdvA1MrexdMvOCI2KT2nsKy6obWr" +
            "f8rMeYtXrN20fc/BY6cvXL11/8nLd59//GVi5xEUk1ZQ1dI3sbRz9vANCo9JTMsuKK2qb+nsmzxj7qLlazZu233g6KnzV27ee/zi" +
            "7afvfxjZuAVEpeRVNPWMLWyd3H0Cw6ITUrPySyrrmjt6J02fs3DZ6g1bd+0/cvLc5Rt3Hz1/8/Hbb0ZFBgZjMsIAAI+gjEepAQAA"

    private val RP_APSSIMPLE =
            "H4sIAAAAAAACA3MMCDY0YGDIy1dISS1OLsosKMnMz2MgAuzgZmDgYmBg4AjLTC1RyMhPvMAOEuYCAA/cI6dRAAAA"

    private val RP_RUPGROW =
            "H4sIAAAAAAACA/Pz9PNyNGIYBUMaGBkYmRkkG6SNhsQoGAWjYBSMAuIAIwMDU4cwk4vYMUaOXjat1Ewvt3tmE33P73xuz/oh1sGw" +
            "SPCebRrfAbbDjkx7mP5/e/vk9qWTB7avWzpncldjRX5abIi3k6WBupwoD/Ovjy/uXzt7ZPemlQum97XWFGclRvi72ZpoK0kKsP/7" +
            "+ubxrYsn9m9bu2T2pM6G8rzUmGAvRwt9NVkRbqafH57fu3rm8K6NK+ZP622pLspMCPdztTHWUpTgZ/v75fWjmxeO79u6ZvGsiR31" +
            "Zbkp0UGeDuZ6qjLCXIw/3j+7e+X0oZ0bls+b2tNcVZgRH+brYm2kqSDOx/rn86uHN84f27tl9aKZE9rrSnOSowI97M10VaSFOBm+" +
            "v3t65/KpgzvWL5s7pbupsiA9LtTH2cpQQ16Ml+X3p5cPrp87umfzqoUz+ttqS7KTIgPc7Ux1lKUEOUb9P3T9z8RoxMjvHqkltfbI" +
            "km7NVA2ON+cXMTG9YGaawHjhzY4pGXsOXFHgkVB5cWdDyoSeH1c8ahRE2LXjnf1vf2+enr3/8ntrdmH10/cX58/e/vi6d70w/2/1" +
            "YPfV85v7Z5c7X39tL5xvffzy8u75i9/fNk8W5/5/2b96+eT21WD9zOLZ9pff726fvPz0feV8aXOQ/sn9v5cHu2vLM/NLg/Tvn5y/" +
            "+/hldW555fe3tydP7wbpVxceaPvZtOKc/G59a5qWte/SOys2IbVT9xblzdr26JpXnRDfL7Ugt1XzmvpmlTlde2UnlGd17NKyrnmL" +
            "3t0ySxLj+nfJr2rZpLZVYP1MYll2l97tapu07NQ9pTwpM5D+SX2/lgW5ackx8UmB9O+blLfr2CU1Ljmld7e2JTEAAKIklQWVDAAA"

    private val RP_RUPSHRINK =
            "H4sIAAAAAAACA/Pz9PNyNGIYBUMaGBkYmRkkG6SNhsQoGAWjYBSMAuIAIwMDU4cwU4bAMUaOXjat1Ewvt3tmE33P7/y2UbSnP1cp" +
            "l0vP4ton1k1cvkwKzCWhZuI/bu6aXRNrJ//g4KLmFFc19hcnV3Xn+OrxC3y8tHlKaZi5xM9bu+fUxtkzPDy0uCXVTZ3j5anVPbl+" +
            "+gaCny5vmVoWbiH56/aeuXXxCoyPDi9pTXPX4Hx1ek1vnn+AodDnK1unlUdYSv2+s3devYMi0+MjS9vSPTS5Xp9Z25dfEGgk/OXq" +
            "tukVkVbSf+7um5/gqMT85Oiy9gxPLe63Z9b3TSwINhL9cn3bzIpoK9k/9/c1JjgrsT45vqwzw1uL9835dRsnFAeZiny/tnNGdZSt" +
            "zP97CxuSnVRZnh9b2ZHtpcvz/tzFDZOLQk3Ev93cMbsq1kb+38EFzUmuKuzPTq7ozvLV4X/38cLmSaUh5mI/b+yeVRtjL/fwwOKm" +
            "VBd1tpcnVnfl+ujzCX64vGlqSbiZ5I/bu+bWxNsxPji8qDXFXY3zxelVvTn+eoYCny9tnVIeZinx+9beOfVxigyPDy1tSXfT5Hh9" +
            "am1Pvl+ggfCnq1uml0VaSP+6u2d+naMC86OjS9rTPDW4X51d059XGGAs9PXK9mmVEdZSf+/sn5fooMz09MjytkwPba5359f0TioO" +
            "MBT7fmXrrOoIS7n/d/Y2JTsosj0/srQr20OT7/2ZtZsmFwSaiX+5umt2RaSd/J+7i5oTHNXYnxxd1Z3hqcf/5uylzRMKw8xFvt7a" +
            "PaMyzl7m76HFDYlu6ixPT63uyPTT53n76fKGiWXhJqK/bu+YWRdvI/vo8ILGNHcV1lenV3Tm+evwCn2+sHFaeYip1O8bO+fVx9gy" +
            "PT6wsC3dRZXr9YmVffk+ukbCHy5um14SaiX94+a++TWxSswPDi5rT3HV4n5xcl1/jm+QscDHa9unlEZZS/y8t39OrZMyw8Njy1tS" +
            "vbQ5Xp5b35NbFGwg+O36lqlV0RaS/+7vmZvkrMD47PiS1ixvDc7359b2TC4KNBD/dnXL7KpIC/l/d/c0JzkqsD87uqQ7y1OD/93Z" +
            "NZsnFQaYi329sntWZYS93N87i5sSHdTZnh5Z3ZXpoc/39szlTRMLws1Ev9zeNbMi3k72z+FFjQnuaqxPTq/qzPDX433z+dLGCeVh" +
            "piK/b+2cUR9nK/P40MKGdDdVltenVnbk++nyCH+6uIGJ0YiR3z1SS2rtkSXdmqkaHG/OL2JiesHMNIHxwpsdUzL2HLiiwCOh8uLO" +
            "hpQJPT+ueNQoiLBrxzv73/7ePD17/+X31uzC6qfvL86fvf3xde96Yf7f6sHuq+c3988ud77+2l443/r45eXd8xe/v22eLM79/7J/" +
            "9fLJ7avB+pnFs+0vv9/dPnn56fvK+dLmIP2T+38vD3bXlmfmlwbp3z85f/fxy+rc8srvb29Pnt4N0q8uPND2s2nFOfnd+tY0LWvf" +
            "pXdWbEJqp+4typu17dE1rzohvl9qQW6r5jX1zSpzuvbKTijP6tilZV3zFr27ZZYkxvXvkl/Vskltq8D6mcSy7C6929U2admpe0p5" +
            "UmYg/ZP6fi0LctOSY+KTAunfNylv17FLalxySu9ubUtiAAACBNgj+QwAAA=="

    private val RP_APSGBA =
            "H4sIAAAAAAACA+3QsQ1AABRAwU9lCrGCSq3UCRpjaGwiRjCBzggqkxhBYQWN5C55C7y67cuINN6SyIZxDgAAAAA+dZ3bWjRlftz7" +
            "MnWVIQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADAbzxt/l1rFAABAA=="

    private fun gz(b64: String) = GZIPInputStream(Base64.getDecoder().decode(b64).inputStream()).use { it.readBytes() }
    private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    private fun ByteArray.put(off: Int, t: String) = t.toByteArray(Charsets.ISO_8859_1).copyInto(this, off)
    private fun tail(n: Int, k: Int) = ByteArray(n) { (it * k).toByte() }

    /** Áp bản vá thật, so cả SHA-1 công cụ in ra để chắc dữ liệu giả hai bên giống nhau. */
    private fun real(b64: String, src: ByteArray, srcSha1: String, tgt: ByteArray, tgtSha1: String, format: PatchFormat) {
        assertEquals(srcSha1, sha1(src))
        assertEquals(tgtSha1, sha1(tgt))
        assertArrayEquals(tgt, run(src, gz(b64), format))
    }

    @Test fun realRomPatcherJsPpf3GrowsImage() {
        val src = rom(4000)
        val t = src.copyOf().also { it.put(100, "Viet hoa Monika"); for (i in 3000 until 3300) it[i] = (it[i].toInt() xor 0x5A).toByte() }
        real(RP_PPF3, src, "e913b67faf825dfbaa356a666fac0f4971e866bd", t + tail(300, 7), "e85657cb70b68d48b3a58258c5783b44048789d0", PatchFormat.PPF)
    }

    @Test fun realRomPatcherJsApsN64() {
        val src = rom(8192).also { byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(it, 0); it.put(0x3C, "NVH") }
        val t = src.copyOf().also { java.util.Arrays.fill(it, 0x200, 0x228, 0xAA.toByte()); it.put(0x1000, "Viet hoa Monika") }
        real(RP_APSN64, src, "611227ea4928b68cf1616a9b1ccd8ab781ac6cd9", t + tail(308, 5), "ed23abcf1ab19a1f9d9a52361edf4b60f28d0a69", PatchFormat.APS)
        assertFails("mã cart") { run(src.copyOf().also { it[0x3C] = 0 }, gz(RP_APSN64)) }

        val simple = rom(3000, 11)
        val st = simple.copyOf().also { it.put(10, "Viet hoa"); java.util.Arrays.fill(it, 2000, 2010, 0) }
        real(RP_APSSIMPLE, simple, "bd5c2ea8672d172c34d3f6cd84c07803116a7702", st, "1f249a458548a407c85b6ba648d3382d0d574365", PatchFormat.APS)
    }

    @Test fun realRomPatcherJsApsGba() {
        val src = rom(131072, 5)
        val t = src.copyOf().also { it.put(70000, "Viet hoa Monika") }
        real(RP_APSGBA, src, "03b60d28e085768d826aca1e51e35aa4c19ba35c", t, "1e2c338c55e6c4d383136e09ed79bf38c7ef1063", PatchFormat.APS)
    }

    @Test fun realRomPatcherJsRupGrowAndShrink() {
        val src = rom(5000, 3)
        val t = src.copyOf().also { it.put(50, "Viet hoa Monika"); for (i in 1000 until 1400) it[i] = (i * 13).toByte() }
        real(RP_RUPGROW, src, "b2e0cbd933fabd970fc846a912481c7ca06fc70d", t + tail(700, 9), "15d78951c0846c705d014cefbd1baddcdbce0b98", PatchFormat.RUP)
        real(RP_RUPSHRINK, src, "b2e0cbd933fabd970fc846a912481c7ca06fc70d", t.copyOf(4200), "cff5f8fa93ba500360a7607ddb14591de70e44fe", PatchFormat.RUP)
        assertFails("MD5") { run(src.copyOf().also { it[0] = (it[0] + 1).toByte() }, gz(RP_RUPGROW)) }
    }
}
