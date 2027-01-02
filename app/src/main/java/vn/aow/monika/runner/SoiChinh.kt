package vn.aow.monika.runner

/** TẠM, chỉ để đo: lấy mẫu luồng giao diện lúc dựng phím ảo. */
internal object SoiChinh {
    @Volatile private var on = false
    private val dem = HashMap<String, Int>()
    private var mau = 0

    fun start() {
        on = true
        val main = android.os.Looper.getMainLooper().thread
        Thread {
            while (on && mau < 1500) {
                val st = main.stackTrace
                mau++
                st.map { it.className + "." + it.methodName }.toSet().forEach { dem[it] = (dem[it] ?: 0) + 1 }
                st.firstOrNull()?.let { val k = "ĐỈNH " + it.className + "." + it.methodName; dem[k] = (dem[k] ?: 0) + 1 }
                Thread.sleep(2)
            }
        }.start()
    }

    fun stop(text: String) {
        on = false
        Thread {
            Thread.sleep(50)
            android.util.Log.i("SoiChinh", "$text mau=$mau")
            dem.entries.sortedByDescending { it.value }.take(170).forEach { android.util.Log.i("SoiChinh", "${it.value} ${it.key}") }
        }.start()
    }
}
