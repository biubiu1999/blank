package com.example.novelreader

import android.os.Handler
import android.os.Looper
import java.io.File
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
        onDone: (Result) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        executor.execute {
            try {
                val raw = File(path).readBytes()
                val text = decode(raw)
                    .replace("\r\n", "\n")
                    .replace("\r", "\n")
                    .removePrefix("\uFEFF")
                val chapters = parseChapters(text)
                val paginated = paginate(text, charsPerLine, linesPerPage)
                val result = Result(text, chapters, paginated)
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
        onDone: (Paginated) -> Unit,
    ) {
        executor.execute {
            val result = paginate(text, charsPerLine, linesPerPage)
            mainHandler.post { onDone(result) }
        }
    }

    /** UTF-8 优先，失败按 GBK（国内下载的 txt 多数是 GBK） */
    private fun decode(bytes: ByteArray): String {
        return try {
            String(bytes, Charset.forName("UTF-8"))
        } catch (_: Exception) {
            try {
                String(bytes, Charset.forName("GBK"))
            } catch (_: Exception) {
                String(bytes, Charset.forName("UTF-8"))
            }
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

    data class Result(val text: String, val chapters: List<Chapter>, val paginated: Paginated)
}
