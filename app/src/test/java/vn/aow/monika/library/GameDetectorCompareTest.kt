package vn.aow.monika.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.MonikaConfig
import java.io.File
import kotlin.random.Random

/** Bản nhận diện nhanh phải cho đúng kết quả của cách làm từng bước cũ (giữ lại dưới đây làm mẫu đối chiếu). */
class GameDetectorCompareTest {
    @get:Rule val tmp = TemporaryFolder()
    private val cfg = ConfigRepository.parse(File("../config/monika-config.json").readText())

    /** Cách cũ: đi qua mọi quy tắc và mọi hệ máy với toàn bộ danh sách tệp. */
    private fun reference(dir: File, cfg: MonikaConfig): Game {
        val files = dir.walkTopDown().maxDepth(4).filter { it.isFile }.toList()
        val paths = files.map { it to it.path.replace('\\', '/') }
        for (rule in cfg.engines) {
            val system = cfg.system(rule.system) ?: continue
            for (marker in rule.markers) {
                val hit = paths.firstOrNull { (_, p) -> p.endsWith("/$marker", ignoreCase = true) } ?: continue
                val base = File(hit.second.dropLast(marker.length))
                return Game(dir, dir.name, system, rule.entry.map { File(base, it) }.firstOrNull { it.exists() } ?: base)
            }
        }
        for (system in cfg.systems) {
            val exts = system.extensions + system.extensionsSniffed
            if (exts.isEmpty()) continue
            val cands = files.filter { f -> exts.any { it.equals(f.extension, true) } && EntryPick.acceptable(f, system) }
            val ordered = if (system.entryPick.equals("first", true)) {
                system.extensions.flatMap { e -> cands.filter { it.extension.equals(e, true) } } + cands.filter { c -> system.extensions.none { it.equals(c.extension, true) } }
            } else cands
            EntryPick.pick(ordered, system)?.let { return Game(dir, dir.name, system, it) }
        }
        return Game(dir, dir.name, null, null, files.any { ArchiveExtractor.isArchive(it) })
    }

    private fun randomGame(r: Random, index: Int): File {
        val dir = tmp.newFolder("Game $index")
        val extensions = cfg.systems.flatMap { it.extensions + it.extensionsSniffed }.distinct() + listOf("txt", "zip", "png", "rar", "")
        val markers = cfg.engines.flatMap { it.markers }
        repeat(r.nextInt(0, 12)) { k ->
            val depth = (0 until r.nextInt(0, 6)).joinToString("") { "thu muc $it/" } // sâu hơn 4 thì bị bỏ qua
            val name = when {
                r.nextInt(8) == 0 -> markers.random(r).let { if (r.nextBoolean()) it else it.uppercase() }
                else -> "Tệp $k." + extensions.random(r).let { if (r.nextBoolean()) it else it.uppercase() }
            }
            File(dir, depth + name).apply { parentFile!!.mkdirs(); if (!exists()) writeText("x".repeat(r.nextInt(0, 600))) }
        }
        return dir
    }

    @Test fun `giong het cach nhan dien tung buoc`() {
        val r = Random(20270102)
        val seen = HashSet<String?>()
        repeat(400) { i ->
            val dir = randomGame(r, i)
            val expected = reference(dir, cfg)
            val actual = GameDetector.detect(dir, cfg)
            seen += actual.system?.id
            assertEquals(dir.walkTopDown().joinToString("\n"), expected, actual.copy(locked = false))
        }
        assertTrue("dữ liệu thử phải chạm nhiều hệ máy, mới có ${seen.size}", seen.size > 15)
    }
}
