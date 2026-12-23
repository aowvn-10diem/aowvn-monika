@file:Suppress("PackageDirectoryMismatch")

package android.net

import java.net.URLDecoder
import java.net.URLEncoder

/** Chỉ hai hàm mà mã dùng chung gọi, kết quả giống Android: khoảng trắng thành %20, giữ `_-!.~'()*`. */
object Uri {
    fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8)
        .replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")

    fun decode(text: String): String = URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8)
}
