package vn.aow.monika.pc

import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    NativeApp.describe() // trước mọi thứ khác
    if (args.firstOrNull() == "--tu-kiem") exitProcess(selfCheck(File(args[1]), File(args[2]), File(args[3]), inFrame = "retroarch" !in args))
    if (args.firstOrNull() == "--tu-kiem-java") exitProcess(selfCheckJava(File(args[1]), File(args[2]), "tay-cam" in args, "khung" in args, if ("may-java" in args) JavaEngine.MACHINE else if ("nano" in args) JavaEngine.NANO else null))
    if (args.firstOrNull() == "--ve-chao") return drawSplashImage(File(args[1])) // Gradle gọi lúc đóng gói
    if (args.firstOrNull() == "--tu-kiem-hop") exitProcess(selfCheckDialogs(File(args[1]), File(args[2])))
    // JavaPlayer gọi, ở tiến trình riêng: <trình chạy.jar> <game.jar> <thư mục dữ liệu> <rộng> <cao> [khung]
    if (args.firstOrNull() == "--choi-java") return runJavaGame(File(args[1]), File(args[2]), File(args[3]), args[4].toInt(), args[5].toInt(), inFrame = args.getOrNull(6) == "khung")
    if (args.firstOrNull() == "--kiem-kho") return // dong-goi/tao-lop.py xem kho lớp có dùng được không
    if (args.firstOrNull() == "--ghi-kho") exitProcess(if (ClassArchive.ofThisApp()?.write() == true) 0 else 1) // bộ cài gọi
    runApp()
}
