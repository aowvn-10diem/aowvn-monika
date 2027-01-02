package vn.aow.monika.pc

import java.awt.Component
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter

/** Hộp chọn tệp và thư mục của Windows. Null là người dùng bấm Hủy. */
object Dialogs {
    /** Dáng của Windows chỉ nạp khi mở hộp đầu tiên: nạp lúc mở app thì mỗi lần mở đều chậm đi vì thứ hiếm khi dùng. */
    private val look by lazy { runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } }

    private fun chooser(title: String, start: File?): JFileChooser {
        look
        return JFileChooser(start).apply { dialogTitle = title }
    }

    private fun JFileChooser.picked(answer: Int): File? = selectedFile.takeIf { answer == JFileChooser.APPROVE_OPTION }

    fun folder(title: String, start: File?, owner: Component? = null): File? =
        chooser(title, start).apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }.run { picked(showOpenDialog(owner)) }

    fun file(title: String, kind: String, extensions: Collection<String>, start: File? = null, owner: Component? = null): File? =
        chooser(title, start).apply { fileFilter = FileNameExtensionFilter(kind, *extensions.toTypedArray()) }.run { picked(showOpenDialog(owner)) }

    fun saveAs(title: String, name: String, owner: Component? = null): File? =
        chooser(title, null).apply { selectedFile = File(currentDirectory, name) }.run { picked(showSaveDialog(owner)) }

    fun confirm(title: String, question: String, owner: Component? = null): Boolean {
        look
        return JOptionPane.showConfirmDialog(owner, question, title, JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION
    }
}
