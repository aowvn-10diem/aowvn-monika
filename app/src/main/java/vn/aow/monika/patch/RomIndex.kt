package vn.aow.monika.patch

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/**
 * Quét ROM trong các thư mục người chơi đã chọn (SAF `content://` dạng tree) hoặc thư mục của app (`file://`, vd. Thư viện).
 * Chỉ đọc, không đi theo symlink ra ngoài gốc, không gửi hash ra ngoài. Băm theo luồng qua [RomHash], có cache.
 */
object RomIndex {
    const val MAX_FILES = 20_000
    const val MAX_DEPTH = 8
    private const val CACHE_FILE = "rom-hash-cache.tsv"

    internal data class Candidate(val uri: Uri, val name: String, val size: Long, val mtime: Long, val file: File?)

    /**
     * Liệt kê (không băm) các tệp [accept] nhận trong [roots]; dùng để tìm tệp nén cần mở và tệp cần băm.
     * [skip]: thư mục bỏ qua. [check] chạy ở mỗi thư mục để hủy được khi đang đi cả bộ nhớ máy.
     */
    internal fun list(
        context: Context,
        roots: List<Uri>,
        skip: (File) -> Boolean = { false },
        check: () -> Unit = {},
        accept: (name: String, size: Long) -> Boolean,
    ): List<Candidate> {
        val out = LinkedHashMap<String, Candidate>()
        for (root in roots.distinct()) {
            check()
            when (root.scheme) {
                "file" -> root.path?.let { walkFiles(File(it), out, accept, skip, check) }
                "content" -> walkDocuments(context, root, out, accept, check)
            }
        }
        return out.values.toList()
    }

    /**
     * Quét [roots], băm các tệp được [accept] nhận (mặc định: mọi tệp khác rỗng; bộ nối nên truyền
     * [PatchMatcher.accepts] để chỉ băm tệp đúng kích thước). [onProgress]: 0..100 theo số byte đã băm.
     * Tệp nào lỗi đọc/quyền thì bỏ qua, không làm hỏng cả lượt quét.
     */
    suspend fun scan(
        context: Context,
        roots: List<Uri>,
        onProgress: (Int) -> Unit = {},
        accept: (name: String, size: Long) -> Boolean = { _, size -> size > 0 },
    ): List<RomInfo> = withContext(Dispatchers.IO) {
        val ctx = currentCoroutineContext()
        hash(context, list(context, roots, check = { ctx.ensureActive() }, accept = accept), onProgress)
    }

    /** Băm các tệp đã liệt kê bằng [list]. */
    internal suspend fun hash(context: Context, candidates: List<Candidate>, onProgress: (Int) -> Unit = {}): List<RomInfo> =
        withContext(Dispatchers.IO) {
            val ctx = currentCoroutineContext()
            val cache = RomHashCache(File(context.cacheDir, CACHE_FILE))
            val total = candidates.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
            var done = 0L
            var lastPercent = -1
            fun report(bytes: Long) {
                done += bytes
                val p = (done * 100 / total).toInt().coerceIn(0, 100)
                if (p != lastPercent) { lastPercent = p; onProgress(p) }
            }
            report(0)
            val out = ArrayList<RomInfo>()
            try {
                for (c in candidates) {
                    ctx.ensureActive()
                    val key = c.uri.toString()
                    // Không có mtime thì không dùng cache: sửa tệp mà giữ nguyên kích thước vẫn phải băm lại.
                    val cached = if (c.mtime >= 0) cache.get(key, c.size, c.mtime) else null
                    if (cached != null) { out += cached; report(c.size.coerceAtLeast(0)); continue }
                    val info: RomInfo? = try {
                        open(context, c)?.use { input ->
                            RomHash.hash(input, c.size, c.name, key) { n -> ctx.ensureActive(); report(n.toLong()) }
                        }
                    } catch (e: java.io.IOException) {
                        null
                    } catch (e: SecurityException) {
                        null
                    }
                    if (info == null) continue
                    if (c.mtime >= 0) cache.put(info, c.mtime)
                    out += info
                }
            } finally {
                cache.save()
            }
            onProgress(100)
            out
        }

    /** Băm một luồng (dùng trong test và bộ nối). [name] để nhận header SNES theo đuôi tệp. */
    fun hash(input: InputStream, size: Long, name: String = "", uri: String = ""): RomInfo = RomHash.hash(input, size, name, uri)

    private fun open(context: Context, c: Candidate): InputStream? =
        c.file?.inputStream() ?: context.contentResolver.openInputStream(c.uri)

    private fun walkFiles(
        root: File,
        out: MutableMap<String, Candidate>,
        accept: (String, Long) -> Boolean,
        skip: (File) -> Boolean,
        check: () -> Unit,
    ) {
        val base = runCatching { root.canonicalFile }.getOrNull() ?: return
        fun visit(dir: File, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_FILES) return
            check()
            for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
                if (out.size >= MAX_FILES) return
                if (f.name.startsWith(".")) continue
                val canon = runCatching { f.canonicalFile }.getOrNull() ?: continue
                // Symlink trỏ ra ngoài gốc: bỏ qua (đặc tả mục 7, "đọc tệp ngoài quyền").
                if (!canon.path.startsWith(base.path + File.separator)) continue
                when {
                    canon.isDirectory -> if (!skip(canon)) visit(canon, depth + 1)
                    canon.isFile && accept(f.name, canon.length()) -> {
                        val uri = Uri.fromFile(canon)
                        out.putIfAbsent(uri.toString(), Candidate(uri, f.name, canon.length(), canon.lastModified(), canon))
                    }
                }
            }
        }
        when {
            base.isDirectory -> visit(base, 0)
            base.isFile && accept(base.name, base.length()) ->
                Uri.fromFile(base).let { out.putIfAbsent(it.toString(), Candidate(it, base.name, base.length(), base.lastModified(), base)) }
        }
    }

    private val COLUMNS = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )

    private fun walkDocuments(context: Context, root: Uri, out: MutableMap<String, Candidate>, accept: (String, Long) -> Boolean, check: () -> Unit) {
        val resolver = context.contentResolver
        val isTree = runCatching { DocumentsContract.isTreeUri(root) }.getOrDefault(false)
        if (!isTree) {
            // Một tệp đơn (người chơi chọn thẳng ROM).
            runCatching {
                resolver.query(root, COLUMNS, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.str(1); val size = c.long(3)
                        if (c.str(2) != DocumentsContract.Document.MIME_TYPE_DIR && accept(name, size)) {
                            out.putIfAbsent(root.toString(), Candidate(root, name, size, c.long(4), null))
                        }
                    }
                }
            }
            return
        }
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull() ?: return
        val seen = HashSet<String>()
        fun visit(docId: String, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_FILES || !seen.add(docId)) return
            check()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, docId)
            val dirs = ArrayList<String>()
            runCatching {
                resolver.query(children, COLUMNS, null, null, null)?.use { c ->
                    while (c.moveToNext() && out.size < MAX_FILES) {
                        val id = c.str(0); val name = c.str(1)
                        if (id.isEmpty() || name.startsWith(".")) continue
                        if (c.str(2) == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += id; continue }
                        val size = c.long(3)
                        if (!accept(name, size)) continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(root, id)
                        out.putIfAbsent(uri.toString(), Candidate(uri, name, size, c.long(4), null))
                    }
                }
            }
            for (d in dirs) visit(d, depth + 1)
        }
        visit(rootId, 0)
    }

    private fun Cursor.str(i: Int): String = if (isNull(i)) "" else getString(i) ?: ""
    private fun Cursor.long(i: Int): Long = if (isNull(i)) -1L else getLong(i)
}
