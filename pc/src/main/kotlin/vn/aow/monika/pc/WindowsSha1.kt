package vn.aow.monika.pc

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.security.MessageDigestSpi
import java.security.Provider
import java.security.Security

/**
 * SHA-1 của Windows cho máy Java. Lúc ghép bản Việt hóa phải tính SHA-1 cả tệp game; máy Java của Monika chỉ dịch mã một bước cho nhẹ RAM,
 * ở chế độ đó SHA-1 viết bằng Java chậm đi khoảng năm lần, còn hàm của Windows dùng thẳng lệnh có sẵn trong CPU.
 */
internal object WindowsSha1 {
    private const val SHA1_HANDLE = 0x31L // BCRYPT_SHA1_ALG_HANDLE, có từ Windows 10
    private val library by lazy { NativeLibrary.getInstance("bcrypt") }
    private fun call(name: String, vararg args: Any?) {
        val code = library.getFunction(name, Function.ALT_CONVENTION).invokeInt(args)
        check(code == 0) { "$name trả về ${code.toUInt().toString(16)}" }
    }

    /** Thử một chuỗi đã biết trước rồi mới dùng; máy khác Windows hoặc hàm không chạy thì để máy Java tự tính. */
    fun install(): Boolean = runCatching {
        if (!System.getProperty("os.name").startsWith("Windows")) return false
        val known = Digest().run { engineUpdate("abc".toByteArray(), 0, 3); engineDigest() }.joinToString("") { "%02x".format(it) }
        check(known == "a9993e364706816aba3e25717850c26c9cd0d89d")
        Security.insertProviderAt(Cng(), 1) == 1
    }.getOrDefault(false)

    private class Cng : Provider("MonikaCng", "1", "SHA-1 của Windows") {
        init { putService(object : Service(this@Cng, "MessageDigest", "SHA-1", Digest::class.java.name, listOf("SHA1", "SHA"), null) {
            override fun newInstance(parameter: Any?) = Digest()
        }) }
    }

    internal class Digest : MessageDigestSpi() {
        private var hash: Pointer? = null
        private val block by lazy { Memory(BLOCK) }

        public override fun engineGetDigestLength() = LENGTH

        public override fun engineUpdate(input: Byte) = engineUpdate(byteArrayOf(input), 0, 1)

        public override fun engineUpdate(input: ByteArray, offset: Int, len: Int) {
            val to = open()
            var at = offset
            while (at < offset + len) {
                val n = minOf(offset + len - at, BLOCK.toInt())
                block.write(0, input, at, n)
                call("BCryptHashData", to, block, n, 0)
                at += n
            }
        }

        public override fun engineDigest(): ByteArray {
            val out = Memory(LENGTH.toLong())
            call("BCryptFinishHash", open(), out, LENGTH, 0)
            engineReset()
            return out.getByteArray(0, LENGTH)
        }

        public override fun engineReset() { hash?.let { call("BCryptDestroyHash", it) }; hash = null }

        private fun open(): Pointer = hash ?: PointerByReference().let { made ->
            call("BCryptCreateHash", Pointer(SHA1_HANDLE), made, null, 0, null, 0, 0)
            made.value.also { hash = it }
        }
    }

    private const val LENGTH = 20
    private const val BLOCK = 1L shl 16
}
