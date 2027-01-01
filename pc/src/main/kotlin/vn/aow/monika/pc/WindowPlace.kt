package vn.aow.monika.pc

import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit

/** Chỗ và cỡ cửa sổ lần trước, tính bằng đơn vị đã trừ tỉ lệ màn hình (dp). Khi phóng to thì vẫn giữ cỡ lúc thu lại. */
data class WindowPlace(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean) {
    /** Cửa sổ tự vẽ to hơn phần nhìn thấy một lề bóng ở mỗi phía; chỗ đã nhớ luôn là phần nhìn thấy. */
    fun grow(margin: Int) = copy(x = x - margin, y = y - margin, width = width + 2 * margin, height = height + 2 * margin)

    override fun toString() = "$x,$y,$width,$height,$maximized"

    companion object {
        const val DEFAULT_WIDTH = 1120
        const val DEFAULT_HEIGHT = 760
        const val MIN_WIDTH = 560
        const val MIN_HEIGHT = 420

        /** Phần thanh tiêu đề phải còn nằm trong màn hình để người dùng kéo cửa sổ được. */
        private const val GRAB_WIDTH = 120
        private const val GRAB_HEIGHT = 32

        fun parse(text: String): WindowPlace? {
            val parts = text.split(',')
            if (parts.size != 5) return null
            val n = parts.take(4).map { it.toIntOrNull() ?: return null }
            return WindowPlace(n[0], n[1], n[2], n[3], parts[4] == "true")
        }

        /**
         * Đặt cửa sổ sao cho luôn thấy và kéo được: màn hình phụ đã rút, đổi tỉ lệ màn hình hay màn nhỏ 1024x768
         * đều không làm cửa sổ tràn ra ngoài. [screens] là vùng dùng được (trừ thanh taskbar), màn chính đứng đầu.
         */
        fun fit(saved: WindowPlace?, screens: List<Rectangle>): WindowPlace {
            val home = saved?.let { s ->
                val title = Rectangle(s.x, s.y, s.width, GRAB_HEIGHT)
                screens.firstOrNull { val cut = it.intersection(title); cut.width >= GRAB_WIDTH && cut.height >= GRAB_HEIGHT }
            }
            val screen = home ?: screens.first()
            val w = (saved?.width ?: DEFAULT_WIDTH).coerceAtLeast(MIN_WIDTH).coerceAtMost(screen.width)
            val h = (saved?.height ?: DEFAULT_HEIGHT).coerceAtLeast(MIN_HEIGHT).coerceAtMost(screen.height)
            val maximized = saved?.maximized == true
            if (saved == null || home == null) return WindowPlace(screen.x + (screen.width - w) / 2, screen.y + (screen.height - h) / 2, w, h, maximized)
            // Còn thấy thanh tiêu đề thì giữ nguyên chỗ người dùng đặt; chỉ kéo vào khi cửa sổ to hơn chỗ còn lại vì màn đã nhỏ đi.
            val shrunk = w < saved.width || h < saved.height
            return WindowPlace(if (shrunk) screen.x else saved.x, if (shrunk) screen.y else saved.y, w, h, maximized)
        }

        fun screens(): List<Rectangle> {
            val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
            return (listOf(env.defaultScreenDevice) + env.screenDevices).distinct().map { device ->
                val config = device.defaultConfiguration
                val inset = Toolkit.getDefaultToolkit().getScreenInsets(config)
                config.bounds.run { Rectangle(x + inset.left, y + inset.top, width - inset.left - inset.right, height - inset.top - inset.bottom) }
            }
        }
    }
}
