package vn.aow.monika.library

import java.io.File
import java.io.IOException

/**
 * Chuyển nội dung vừa giải nén từ thư mục tạm ra thư mục game.
 *
 * `renameTo` không đè được một thư mục đã có tệp bên trong. Lượt trước dừng giữa chừng (app bị tắt, một tệp không
 * chuyển được) để lại vài thư mục con ở đích, nên bấm "Giải nén" lại lần nào cũng hỏng ở đúng chỗ đó. Gặp thư mục
 * trùng tên thì trộn từng tệp bên trong thay vì báo lỗi.
 */
internal object ExtractMove {

    /**
     * Chuyển mọi thứ trong [work] ra [dir] rồi xoá [archive]. Ném [IOException] ở mục đầu tiên không chuyển được:
     * phần còn lại vẫn nằm trong [work], [archive] còn nguyên để thử lại.
     */
    fun moveAll(work: File, dir: File, archive: File) {
        // Mục trùng tên file nén (game.zip chứa game.zip) chuyển sau cùng: nó đè lên chính file nén, và lúc đó
        // không được xoá "file nén" nữa vì tên ấy đã là tệp của người chơi. Bộ nhớ máy không phân biệt hoa thường.
        val (sameName, others) = work.listFiles().orEmpty().partition { it.name.equals(archive.name, ignoreCase = true) }
        others.forEach { move(it, File(dir, it.name)) }
        archive.takeIf { sameName.isEmpty() || sameName.any(File::isDirectory) }?.delete()
        sameName.forEach { move(it, File(dir, it.name)) }
    }

    private fun move(from: File, to: File) {
        if (from.isDirectory && to.isDirectory) {
            from.listFiles().orEmpty().forEach { move(it, File(to, it.name)) }
            from.delete()
            return
        }
        if (!from.renameTo(to)) throw IOException("Không chuyển được \"${from.name}\" ra thư mục game")
    }
}
