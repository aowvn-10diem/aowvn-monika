@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)

package vn.aow.monika.pc

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import kotlin.concurrent.thread

class PlayTest {
    @get:Rule val tmp = TemporaryFolder()

    /* ---- Save nhanh ---- */

    @Test fun saveStatesStayReadableByRetroArch() {
        for (size in listOf(0, 1, 7, 8, 51_510)) {
            val state = ByteArray(size) { (it * 7).toByte() }
            val file = StateFile.wrap(state)
            assertEquals("RetroArch đòi khối chẵn 8 byte", 0, file.size % 8)
            assertEquals("RASTATE", file.copyOf(7).decodeToString())
            assertArrayEquals(state, StateFile.unwrap(file))
        }
    }

    @Test fun readsOldSavesOfEveryKind() {
        val state = ByteArray(300_000) { (it / 100).toByte() }
        assertArrayEquals("tệp trần đời cũ", state, StateFile.unwrap(state))
        // RetroArch ghi thêm khối thành tựu trước khối bộ nhớ.
        val other = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).put("ACHV".toByteArray()).putInt(5).put(ByteArray(8)).array()
        val plain = StateFile.wrap(state)
        val mixed = plain.copyOf(8) + other + plain.copyOfRange(8, plain.size)
        assertArrayEquals(state, StateFile.unwrap(mixed))
        assertArrayEquals("bản nén", state, StateFile.unwrap(rzip(mixed, 131_072)))
    }

    @Test fun brokenSaveIsRefusedInsteadOfLoaded() {
        val good = StateFile.wrap(ByteArray(1000) { 1 })
        for (bad in listOf(good.copyOf(500), rzip(good, 400).copyOf(60), "#RZIPv1#".toByteArray() + ByteArray(12) { -1 }))
            assertTrue(runCatching { StateFile.unwrap(bad) }.exceptionOrNull() is IOException)
    }

    private fun rzip(data: ByteArray, chunk: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun number(size: Int, write: ByteBuffer.() -> Unit) = out.write(ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(write).array())
        out.write("#RZIPv".toByteArray() + byteArrayOf(1) + "#".toByteArray())
        number(4) { putInt(chunk) }; number(8) { putLong(data.size.toLong()) }
        for (from in data.indices step chunk) {
            val packed = ByteArray(chunk + 1000)
            val deflater = Deflater().apply { setInput(data, from, minOf(chunk, data.size - from)); finish() }
            val n = deflater.deflate(packed); deflater.end()
            number(4) { putInt(n) }; out.write(packed, 0, n)
        }
        return out.toByteArray()
    }

    /* ---- Phím, chỗ đặt hình, tùy chọn ---- */

    @Test fun keysFollowRetroArchIncludingThePlayersChanges() {
        val usual = GameKeys.parse("")
        for ((key, button) in listOf(Key.X to GameButton.A, Key.Z to GameButton.B, Key.S to GameButton.X, Key.A to GameButton.Y, Key.Q to GameButton.L, Key.W to GameButton.R,
            Key.Enter to GameButton.START, Key.ShiftRight to GameButton.SELECT, Key.DirectionUp to GameButton.UP)) assertEquals(button.name, button.mask, usual.maskOf(key))
        val mine = GameKeys.parse("video_driver = \"d3d11\"\ninput_player1_a = \"space\"\r\ninput_player1_b = \"kp_enter\"\ninput_player2_a = \"m\"\ninput_player1_a_btn = \"5\"\ninput_player1_x = \"nul\"\n")
        assertEquals(GameButton.A.mask, mine.maskOf(Key.Spacebar))
        assertEquals(GameButton.B.mask, mine.maskOf(Key.NumPadEnter))
        assertEquals("phím cũ nhả ra", 0, mine.maskOf(Key.X))
        assertEquals("nút bị gỡ", 0, mine.maskOf(Key.S))
        assertEquals("phím của người chơi 2", 0, mine.maskOf(Key.M))
    }

    @Test fun pictureKeepsItsShapeAtAnyWindowSize() {
        fun at(w: Int, h: Int, rows: Int, shape: Float, fit: ScreenFit) = fitPicture(Size(w.toFloat(), h.toFloat()), rows, shape, fit)
        for ((w, h) in listOf(1120 to 720, 560 to 420, 1920 to 1080, 400 to 900)) for ((rows, shape) in listOf(160 to 1.5f, 384 to 2 / 3f, 224 to 4 / 3f)) {
            val r = at(w, h, rows, shape, ScreenFit.ORIGINAL)
            assertEquals(shape, r.width / r.height, 0.01f)
            assertTrue("$r tràn $w x $h", r.left >= 0 && r.top >= 0 && r.right <= w + 1 && r.bottom <= h + 1)
            assertTrue("phải chạm hai mép", r.width > w - 2 || r.height > h - 2)
        }
        assertEquals("gấp 4 lần đúng", 640f, at(1120, 720, 160, 1.5f, ScreenFit.WHOLE).height)
        assertEquals("cửa sổ nhỏ hơn hình gốc", 300f, at(900, 300, 384, 2 / 3f, ScreenFit.WHOLE).height)
        assertEquals(Size(1120f, 720f), at(1120, 720, 160, 1.5f, ScreenFit.STRETCH).size)
    }

    private fun picture(turns: Int = 0, alpha: Byte = 0): Picture {
        // 2 x 1: trái đỏ, phải xanh dương. BGRA.
        val image = Image.makeRaster(ImageInfo(2, 1, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), byteArrayOf(0, 0, -1, alpha, -1, 0, 0, alpha), 8)
        return Picture(image, turns, 2f)
    }

    @Test fun pixelsAreSharpAndRotationMatchesLibretro() {
        fun draw(turns: Int, w: Int, h: Int, sharp: Boolean, soft: Enlarger? = null): Bitmap {
            val surface = Surface.makeRasterN32Premul(w, h)
            val p = picture(turns, if (soft == null) 0 else -1)
            drawPicture(surface.canvas, p, fitPicture(Size(w.toFloat(), h.toFloat()), if (turns % 2 == 1) 2 else 1, p.shape, ScreenFit.ORIGINAL), sharp, soft)
            return Bitmap.makeFromImage(surface.makeImageSnapshot())
        }
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val sharp = draw(0, 200, 100, sharp = true)
        for (x in listOf(0, 40, 98)) assertEquals("x=$x", red, sharp.getColor(x, 50))
        for (x in listOf(101, 160, 199)) assertEquals("x=$x", blue, sharp.getColor(x, 50))
        // Máy vẽ bằng CPU đi đường khác nhưng phải ra hình nét như vậy, kể cả khi phóng chưa tới 3 lần.
        Enlarger().use { soft ->
            for (w in listOf(200, 5)) draw(0, w, w / 2, sharp = true, soft).let { assertEquals("rộng $w", red to blue, it.getColor(1, w / 4) to it.getColor(w - 2, w / 4)) }
            assertEquals(blue, draw(1, 100, 200, sharp = true, soft).getColor(50, 20))
        }
        assertEquals(listOf(true, true, false), listOf("GraphicsApi: SOFTWARE_FAST", "Video card: Microsoft Basic Render Driver", "Video card: Intel(R) UHD Graphics 620").map(::isSlow))
        val smooth = draw(0, 200, 100, sharp = false).getColor(90, 50)
        assertTrue("làm mịn thì hai màu hòa vào nhau", smooth != red && smooth != blue)
        // Xoay 90° ngược chiều kim đồng hồ: bên phải của hình lên trên.
        val turned = draw(1, 100, 200, sharp = true)
        assertEquals(blue, turned.getColor(50, 20)); assertEquals(red, turned.getColor(50, 180))
        val twice = draw(2, 200, 100, sharp = true)
        assertEquals(blue, twice.getColor(20, 50)); assertEquals(red, twice.getColor(180, 50))
    }

    @Test fun optionsShareTheFileWithRetroArch() {
        val file = File(tmp.root, "tuy-chon-loi/mGBA/mGBA.opt")
        CoreSession.writeOption(file, "mgba_gb_model", "Game Boy Color")
        CoreSession.writeOption(file, "mgba_frameskip", "1")
        CoreSession.writeOption(file, "mgba_gb_model", "Autodetect")
        assertEquals(mapOf("mgba_gb_model" to "Autodetect", "mgba_frameskip" to "1"), CoreSession.readOptions(file))
        assertEquals("mgba_gb_model = \"Autodetect\"", file.readLines().first())
    }

    /* ---- Một ván chơi với tiến trình đóng giả ([FakeCore]) ---- */

    private val data by lazy { PcData(tmp.newFolder("dữ liệu")) }
    private var session: CoreSession? = null
    private val log by lazy { File(tmp.root, "lenh.txt") }

    private class Window : ShellActions {
        var fullscreen = false
        override fun pickFolder() = Unit
        override fun rescan() = Unit
        override fun toggleFullscreen() { fullscreen = !fullscreen }
        override fun leaveFullscreen() = false
    }

    private fun start(system: String = "nds"): CoreSession {
        val game = PcGame("Trò chơi thử", (PcCatalog.systems(java = true)).first { it.id == system }, File(tmp.root, "Trò chơi.$system"))
        val files = RetroArch(tmp.newFolder(), data).sessionFiles(game, game.file, "")
        val process = ProcessBuilder(ProcessHandle.current().info().command().get(), "-cp", System.getProperty("java.class.path"), "vn.aow.monika.pc.FakeCoreKt").redirectError(log).start()
        return CoreSession(game, files, process, mapOf("rom" to game.file.path)).also { s ->
            session = s
            thread(isDaemon = true) { s.run() }
            await("game mở") { s.started && s.frame > 0 }
        }
    }

    @After fun stop() { session?.quitAndWait(5_000) }

    private fun await(what: String, done: () -> Boolean) {
        repeat(600) { if (done()) return; Thread.sleep(25) }
        throw AssertionError("chờ quá lâu: $what. Lệnh đã nhận: ${log.readText()}")
    }

    private fun sent(line: String) = await(line) { line in log.readLines() }

    private fun PlayControl.press(key: Key, type: KeyEventType = KeyEventType.KeyDown) = KeyEvent(key, type).let { onPreviewKey(it) || onKey(it) }
    private fun PlayControl.tapKey(key: Key) { press(key); press(key, KeyEventType.KeyUp) }

    @Test fun savesAndLoadsInTheSamePlaceAsRetroArch() {
        val s = start()
        assertEquals(1 to 2, s.discs to s.options.size)
        assertEquals(CoreOption("man", "Màn hình", "doc", listOf("doc" to "Dọc", "ngang" to "Ngang")), s.options[0])
        s.save(0); s.save(2)
        await("lưu xong") { s.saved == 2 }
        val dir = File(data.states, s.game.system.coreFolder)
        assertEquals(setOf("Trò chơi.state", "Trò chơi.state.png", "Trò chơi.state2", "Trò chơi.state2.png"), dir.list()!!.toSet())
        assertEquals("save nhanh của FakeCore", StateFile.unwrap(File(dir, "Trò chơi.state2").readBytes()).decodeToString())
        s.load(2); sent("l save nhanh của FakeCore")
        s.load(3); await("báo ô trống") { s.notice?.second == "Ô này chưa có gì" }
        s.setOption("man", "ngang"); sent("n man=ngang")
        assertEquals("Ngang", s.options[0].shown)
        assertEquals(mapOf("man" to "ngang"), CoreSession.readOptions(s.files.options))
    }

    @Test fun saveThatCannotBeWrittenIsReported() {
        val s = start()
        assertNull(s.saveTrouble)
        s.cheats("ĐĨA ĐẦY")
        await("báo lúc đang chơi") { s.notice?.second.orEmpty().startsWith("Chưa ghi được save") }
        await("nhớ để báo sau khi thoát") { s.saveTrouble == CoreSession.SAVE_LOST }
    }

    @Test fun keyboardMenuAndPauseWork() {
        val window = Window()
        val control = PlayControl(start(), data, window)
        control.press(Key.X); sent("I ${GameButton.A.mask} 1")
        control.press(Key.DirectionUp); sent("I ${GameButton.A.mask or GameButton.UP.mask} 1")
        control.press(Key.X, KeyEventType.KeyUp); sent("I ${GameButton.UP.mask} 1")
        control.tapKey(Key.Escape)
        assertEquals(PlayControl.Sheet.MAIN, control.sheet)
        sent("P 1")
        assertEquals("mở menu thì nhả hết phím", "I 0 1 0 0", log.readLines().last { it.startsWith("I") })
        assertFalse("phím trong menu không vào game", control.press(Key.X))
        control.tapKey(Key.Escape); assertNull(control.sheet); sent("P 0")
        control.onFocus(false); await("dừng khi rời cửa sổ") { log.readLines().count { it == "P 1" } == 2 }
        control.onFocus(true)
        control.tapKey(Key.Spacebar); sent("S 2"); control.tapKey(Key.Spacebar); sent("S 1")
        control.tapKey(Key.F2); sent("s ")
        control.tapKey(Key.F11); assertTrue(window.fullscreen)
        control.setCheats("# tắt\n\n 82025838 0001 \n"); sent("c 82025838 0001")
        assertTrue("mã nhớ riêng cho game", "tắt" in control.session.files.cheats.readText())
        control.leave(); sent("q ")
    }

    @Test fun startSelectOpensTheMenuAndThePadWalksInIt() {
        val s = start()
        val control = PlayControl(s, data, Window())
        scene(control) {
            s.cheats("TAY CẦM: menu") // FakeCore đóng giả tay cầm theo lệnh này
            await("menu mở") { control.sheet != null }
            await("đứng sẵn ở Chơi tiếp") { settle(); control.shell.focused != null }
            fun pad(button: GameButton) { control.onPad(0, 0); control.onPad(button.mask, 0); control.onPad(0, 0); settle() }
            pad(GameButton.RIGHT); assertTrue(control.shell.showFocus)
            pad(GameButton.B); assertEquals("nút dưới là chọn: ô Tốc độ", 2, control.speed)
            pad(GameButton.A); assertNull("nút phải là quay lại", control.sheet)
        }
    }

    @Test fun mouseIsTheStylusOnlyOnNintendoDs() {
        val control = PlayControl(start(), data, Window())
        scene(control, 800, 636) {
            // Hình 4 x 2 trên vùng 800 x 600 (trừ thanh 36): chiếm 800 x 400, từ y = 136 tới 536.
            sendPointerEvent(PointerEventType.Press, Offset(600f, 236f), buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)); settle()
            sent("I 0 3 16383 -16383")
            sendPointerEvent(PointerEventType.Release, Offset(600f, 236f)); settle()
            sent("I 0 1 0 0")
        }
        stop()
        val gba = PlayControl(start("gba"), data, Window())
        gba.shown = androidx.compose.ui.geometry.Rect(0f, 0f, 10f, 10f)
        gba.onPointer(Offset(5f, 5f), true); gba.press(Key.X); sent("I ${GameButton.A.mask} 1")
        assertFalse(log.readLines().any { it.startsWith("I 0 3") })
    }

    @Test fun gameShowsInsideTheWindowWithMenuOnTop() {
        val s = start()
        val control = PlayControl(s, data, Window())
        s.save(0); await("lưu") { s.saved == 1 }
        for ((w, h) in listOf(1120 to 760, 620 to 560)) scene(control, w, h) {
            val play = shot("choi-$w")
            assertEquals("giữa màn là hình game", 0xFFFF0000.toInt(), play.getColor(w / 4, h / 2))
            control.open(PlayControl.Sheet.MAIN); repeat(6) { settle() }
            val menu = shot("menu-$w")
            assertTrue("hình game tối đi dưới menu", menu.getColor(4, h / 2) != play.getColor(4, h / 2) || w > 1000)
            control.open(PlayControl.Sheet.OPTIONS); repeat(6) { settle() }; shot("tuy-chon-$w")
            control.open(PlayControl.Sheet.CHEATS); repeat(6) { settle() }; shot("cheat-$w")
            control.resume(); repeat(6) { settle() }
        }
    }

    @Test fun javaGamesGetPhoneKeysFromKeyboardAndPad() {
        val control = PlayControl(start("java"), data, Window())
        fun key(k: PhoneKey, down: Boolean) = sent("K ${k.ordinal} ${if (down) 1 else 0}")
        control.press(Key.Five); key(PhoneKey.NUM5, true)
        control.press(Key.Five, KeyEventType.KeyUp); key(PhoneKey.NUM5, false)
        control.press(Key.NumPad7); key(PhoneKey.NUM1, true) // góc trên trái của cụm phím số là phím 1 của điện thoại
        control.onPhonePad(setOf(Pad.A, Pad.LEFT), 0); key(PhoneKey.FIRE, true); key(PhoneKey.LEFT, true)
        control.onPhonePad(setOf(Pad.BACK, Pad.START), 20)
        assertEquals(PlayControl.Sheet.MAIN, control.sheet)
        key(PhoneKey.FIRE, false); key(PhoneKey.NUM1, false)
        assertFalse("hai nút mở menu không lọt vào game", log.readLines().any { it == "K ${PhoneKey.SOFT_LEFT.ordinal} 1" })
        control.onPhonePad(setOf(Pad.BACK, Pad.START), 40); control.onPhonePad(emptySet(), 60)
        control.resume()
        control.tapKey(Key.F2); control.press(Key.Enter); key(PhoneKey.FIRE, true)
        assertFalse("game Java không có ô lưu", log.readLines().any { it == "s " })
        scene(control) { shot("choi-java"); control.open(PlayControl.Sheet.MAIN); repeat(6) { settle() }; shot("menu-java") }
    }

    /** Bên ghi đóng giả khung.c; vùng nhớ chung ngoài Windows là một tệp, trên Windows thì kiem-khung-choi.py thử bằng game thật. */
    /** Lõi Java khai là lưu nhanh được, nhưng game Java tự ghi save và ô lưu của nó không có chỗ cất. */
    @Test fun javaGamesHaveNoSaveSlots() {
        assertTrue(start("nds").canSave)
        stop()
        assertFalse(start(PcCatalog.systems(java = true).first { it.isJava }.id).canSave)
    }

    @Test fun newestPictureComesThroughSharedMemory() {
        org.junit.Assume.assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        val slot = 4096
        val file = tmp.newFile().apply { writeBytes(ByteArray(64 + 3 * slot)) }
        java.io.RandomAccessFile(file, "rw").use { raw ->
            val b = raw.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, file.length()).order(ByteOrder.LITTLE_ENDIAN)
            var back = 0
            b.putInt(0, 1)
            fun write(color: Int) {
                val at = 64 + back * slot
                b.putShort(at, 4).putShort(at + 2, 2).put(at + 4, 1).putFloat(at + 8, 2f)
                repeat(8) { b.putInt(at + 64 + 4 * it, color) }
                b.getInt(0).let { old -> b.putInt(0, back or 4); back = old and 3 }
            }
            SharedFrames("${file.path}\n${file.length()}\n$slot").use { shared ->
                fun color() = shared.take()?.let { Bitmap.makeFromImage(it.image).getColor(1, 1) }
                assertNull("chưa ghi gì", color())
                write(0xFF112233.toInt()); assertEquals(0xFF112233.toInt(), color())
                assertNull("đọc rồi", color())
                for (c in 1..5) write(0xFF000000.toInt() + c)
                assertEquals("bỏ hình cũ", 0xFF000005.toInt(), color())
                for (c in 6..9) { write(0xFF000000.toInt() + c); assertEquals(0xFF000000.toInt() + c, color()) }
                // Hình đã lấy ra phải là bản riêng: màn hình còn vẽ nó sau khi ô bị ghi đè hoặc vùng nhớ đã đóng (Windows thì Monika treo luôn).
                write(0xFF445566.toInt())
                val kept = shared.take()!!.image
                for (i in 64 until b.capacity()) b.put(i, 0)
                assertEquals("hình trỏ thẳng vào vùng nhớ chung", 0xFF445566.toInt(), Bitmap.makeFromImage(kept).getColor(1, 1))
            }
            assertTrue("vùng nhỏ hơn đã hẹn", runCatching { SharedFrames("${file.path}\n${file.length()}\n${2 * slot}") }.isFailure)
        }
    }

    @Test fun fallsBackToThePipeWhenSharedMemoryIsRefused() {
        val s = start()
        s.cheats("VÙNG NHỚ HỎNG"); sent("h ")
        s.cheats("còn sống"); sent("c còn sống")
    }

    @Test fun windowShadowFadesOutBeforeTheEdge() {
        for (active in listOf(true, false)) for (density in listOf(1f, 1.5f, 2f)) {
            val margin = (14 * density).toInt()
            val patch = Bitmap.makeFromImage(shadowPatch(14 * density, margin, density, active))
            fun alpha(x: Int, y: Int) = patch.getColor(x, y) ushr 24
            val middle = patch.width / 2
            val down = (0..margin).map { alpha(middle, patch.height - 1 - it) }
            assertEquals("càng xa cửa sổ càng nhạt", down.sorted(), down)
            assertTrue("hết bóng ở mép: $down", down.first() <= 3 && down.last() > 20)
            assertTrue("bóng đổ xuống dưới", alpha(middle, margin / 2) < alpha(middle, patch.height - 1 - margin / 2))
        }
    }

    /** waitForScreen sửa thẳng hai ô này; nâng bản Compose mà chúng đổi tên thì phải biết ngay. */
    @Test fun skikoStillHasTheVsyncSwitch() {
        val settings = org.jetbrains.skiko.SkiaLayer::class.java.getDeclaredField("properties").type
        assertEquals(Boolean::class.javaPrimitiveType, settings.getDeclaredField("isVsyncEnabled").type)
        assertFalse("không có cửa sổ thì thôi, không hỏng", waitForScreen(java.awt.Panel(), true))
        if (!System.getProperty("os.name").startsWith("Windows")) assertTrue("không hỏi được thì coi như có card", Windows.hasGraphicsCard())
    }

    @Test fun crashOfTheCoreOnlyEndsTheGame() {
        val s = start()
        s.cheats("HỎNG")
        await("tiến trình thoát") { s.notice?.second == "sắp hỏng" }
        s.quitAndWait(5_000) // không treo dù tiến trình đã mất
        val retro = RetroArch(tmp.newFolder(), data)
        assertTrue("mã 7" in retro.failure(s.game, 7, log))
    }

    private var time = 0L
    private fun ImageComposeScene.settle() { Thread.sleep(30); repeat(3) { time += 120_000_000; render(time) } }
    private fun ImageComposeScene.shot(name: String): Bitmap {
        settle()
        val image = render(time)
        File(System.getProperty("anhChup")).apply { mkdirs() }.resolve("$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        return Bitmap.makeFromImage(image)
    }

    private fun scene(control: PlayControl, width: Int = 1120, height: Int = 760, block: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width, height, Density(1f)) { PlayScreen(control, null, fullscreen = false) }
        try { repeat(3) { scene.settle() }; scene.block() } finally { scene.close() }
    }
}
