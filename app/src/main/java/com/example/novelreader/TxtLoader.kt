package com.example.novelreader

import android.os.Handler
import android.os.Looper
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.util.concurrent.Executors

/**
 * TXT 加载与分页。核心性能设计：
 * 1. 文件读取 + 解码 + 分页全在后台单线程完成，主线程零阻塞；
 * 2. 分页用「字符宽度预算」线性扫描，O(n)，10MB 小说瞬间完成；
 *    绝不用逐段 TextPaint 测量那种 O(n·页) 的做法（Flutter 版就是栽在这，卡死）。
 */
class TxtLoader {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "txt-loader").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步读取并分页。
     * @param charsPerLine 每行可容纳的字符数（按内容宽度/字号估算）
     * @param linesPerPage 每页行数（按内容高度/行高估算）
     */
    fun load(
        path: String,
        charsPerLine: Int,
        linesPerPage: Int,
        availW: Float,
        fontSizePx: Float,
        onDone: (Result) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        executor.execute {
            try {
                val f = File(path)
                val size = f.length()
                val mtime = f.lastModified()

                // 两级缓存：内存 LRU → 磁盘 → 全量解码。分页始终现算（字号/行距可变，O(n) 本身很快）
                var entry = BookCache.getMem(path, size, mtime)
                if (entry == null) {
                    entry = BookCache.loadDisk(path, size, mtime)
                    if (entry != null) BookCache.putMem(path, size, mtime, entry)
                }
                if (entry == null) {
                    val raw = f.readBytes()
                    val text = decode(raw)
                        .replace("\r\n", "\n")
                        .replace("\r", "\n")
                        .removePrefix("\uFEFF")
                    val chapters = parseChapters(text)
                    entry = BookCache.Entry(text, chapters)
                    BookCache.putMem(path, size, mtime, entry)
                    BookCache.saveDisk(path, size, mtime, text, chapters)
                }

                val paginated = paginate(entry.text, charsPerLine, linesPerPage)
                val (lines, lineStarts) = buildLines(entry.text, availW, fontSizePx)
                val result = Result(entry.text, entry.chapters, paginated, lines, lineStarts)
                mainHandler.post { onDone(result) }
            } catch (t: Throwable) {
                mainHandler.post { onError(t) }
            }
        }
    }

    /** 后台重排版（改字号/行距时调用），复用已读入的文本，不重读文件 */
    fun repaginate(
        text: String,
        charsPerLine: Int,
        linesPerPage: Int,
        availW: Float,
        fontSizePx: Float,
        onDone: (Paginated, List<String>, List<Int>) -> Unit,
    ) {
        executor.execute {
            val result = paginate(text, charsPerLine, linesPerPage)
            val (lines, lineStarts) = buildLines(text, availW, fontSizePx)
            mainHandler.post { onDone(result, lines, lineStarts) }
        }
    }

    /**
     * 滚动模式预断行：按字符宽预算把全文切成行数组。
     * 中文/全角算 1 个字宽，ASCII 算 0.55；一次 O(n) 构建，绘制端按行窗口取用。
     * 同时记录每行的起始字符偏移 lineStarts，供"按字符位置跳转"换算滚动坐标。
     */
    private fun buildLines(text: String, availW: Float, fontSizePx: Float): Pair<List<String>, List<Int>> {
        val lines = ArrayList<String>(text.length / 28 + 16)
        val starts = ArrayList<Int>(text.length / 28 + 16)
        val buf = StringBuilder(64)
        var w = 0f
        var lineStart = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\n') {
                lines.add(buf.toString())
                starts.add(lineStart)
                buf.setLength(0)
                w = 0f
                lineStart = i + 1
                i++
                continue
            }
            val cw = if (ch.code < 128) fontSizePx * 0.55f else fontSizePx
            if (w + cw > availW && buf.isNotEmpty()) {
                lines.add(buf.toString())
                starts.add(lineStart)
                buf.setLength(0)
                w = 0f
                lineStart = i
            }
            buf.append(ch)
            w += cw
            i++
        }
        if (buf.isNotEmpty()) {
            lines.add(buf.toString())
            starts.add(lineStart)
        }
        if (lines.isEmpty()) {
            lines.add("")
            starts.add(0)
        }
        return Pair(lines, starts)
    }

    /**
     * 编码探测：BOM → UTF-8 严格校验 → GB18030 严格校验 → 兜底。
     * 关键点：String(bytes, UTF_8) 遇到非法字节是「静默替换成 U+FFFD」而不是抛异常，
     * 旧实现靠 try/catch 判编码永远走 UTF-8 分支，GBK 文件必然乱码。
     * 必须用 CharsetDecoder 的 REPORT 模式让非法字节真的抛异常，才能正确回退到 GBK。
     */
    private fun decode(bytes: ByteArray): String {
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // UTF-16LE BOM
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        // 严格校验 UTF-8：合法即确认（非法 GBK 字节序列几乎不可能恰好构成合法 UTF-8）
        strictDecode(bytes, Charsets.UTF_8)?.let { return it }
        // 回退 GB18030（GBK 超集，覆盖简繁中文 txt）
        strictDecode(bytes, Charset.forName("GB18030"))?.let { return it }
        // 极端兜底：替换解码，保证不崩溃
        return String(bytes, Charsets.UTF_8)
    }

    /** 严格解码：任何非法/不可映射字节序列都抛 CharacterCodingException → 返回 null */
    private fun strictDecode(bytes: ByteArray, cs: Charset): String? {
        return try {
            cs.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /**
     * O(n) 分页：按「每行字数 × 每页行数」给预算，逐字符累加宽度。
     * 遇到换行把当前行剩余额度补齐；中文/全角算 1，ASCII 算 0.5。
     * 留 10% 余量防止中英混排溢出屏幕。
     */
    private fun paginate(text: String, charsPerLine: Int, linesPerPage: Int): Paginated {
        val cpl = charsPerLine.coerceIn(8, 60)
        val lpp = linesPerPage.coerceIn(5, 80)
        val budget = cpl * lpp * 0.9

        val pages = ArrayList<String>()
        val starts = ArrayList<Int>()
        val n = text.length
        var cursor = 0
        var used = 0.0

        while (cursor < n) {
            val pageStart = cursor
            while (cursor < n && used < budget) {
                val code = text[cursor].code
                if (code == 10) {
                    // 换行：补齐到下一行行首
                    val lines = (used / cpl).toInt().let { if (it == 0 && used > 0) 1 else it + 1 }
                    used = lines * cpl.toDouble()
                } else if (code < 128) {
                    used += 0.5
                } else {
                    used += 1.0
                }
                cursor++
            }
            pages.add(text.substring(pageStart, cursor))
            starts.add(pageStart)
            used = 0.0
        }
        if (pages.isEmpty()) {
            pages.add("")
            starts.add(0)
        }
        return Paginated(pages, starts)
    }

    /** 章节目录识别 */
    private fun parseChapters(content: String): List<Chapter> {
        val re = Regex(
            "(?m)^[ \\t]{0,6}(" +
                "第[^\\n]{1,40}?[章节回卷集部篇][^\\n]{0,40}" +
                "|序章[^\\n]{0,30}" +
                "|楔子[^\\n]{0,30}" +
                "|番外[^\\n]{0,30}" +
                "|尾声[^\\n]{0,30}" +
                "|终章[^\\n]{0,30}" +
                "|Chapter[ \\t][0-9]{1,4}[^\\n]{0,30}" +
                ")\\s*$"
        )
        val list = ArrayList<Chapter>()
        for (m in re.findAll(content)) {
            val title = m.groupValues[1].trim()
            if (title.isNotEmpty()) list.add(Chapter(title, m.range.first))
        }
        if (list.isEmpty()) list.add(Chapter("全文", 0))
        return list
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    data class Result(
        val text: String,
        val chapters: List<Chapter>,
        val paginated: Paginated,
        val lines: List<String>,
        val lineStarts: List<Int>,
    )
}
