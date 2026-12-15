package com.example.novelreader

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.novelreader.Settings.Companion.THEMES

class ReaderActivity : AppCompatActivity() {
    private lateinit var db: DbHelper
    private lateinit var settings: Settings
    private lateinit var loader: TxtLoader
    private lateinit var readerView: ReaderView

    private lateinit var loadingView: View
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var autoBar: View
    private lateinit var titleText: TextView
    private lateinit var pageIndicator: TextView
    private lateinit var autoStatus: TextView
    private lateinit var barActions: List<TextView>

    private var bookId = 0L
    private var bookName = ""
    private var bookPath = ""
    private var lastPos = 0

    private var fullText = ""
    private var chapters = listOf<Chapter>()
    private var menuVisible = false

    // 自动阅读
    private val handler = Handler(Looper.getMainLooper())
    private var autoRunnable: Runnable? = null
    private var autoRunning = false
    private var autoScrollMode = false
    private var pageModeBeforeAuto = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        bookId = intent.getLongExtra("book_id", 0)
        bookName = intent.getStringExtra("book_name") ?: "未命名"
        bookPath = intent.getStringExtra("book_path") ?: ""
        lastPos = intent.getIntExtra("last_pos", 0)

        db = DbHelper(this)
        settings = Settings(this)
        loader = TxtLoader()

        bindViews()
        setupReader()
        loadBook()
    }

    private fun bindViews() {
        readerView = findViewById(R.id.readerView)
        loadingView = findViewById(R.id.loadingView)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
        autoBar = findViewById(R.id.autoBar)
        titleText = findViewById(R.id.titleText)
        pageIndicator = findViewById(R.id.pageIndicator)
        autoStatus = findViewById(R.id.autoStatus)
        titleText.text = bookName

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        barActions = listOf(
            findViewById(R.id.btnCatalog),
            findViewById(R.id.btnBookmark),
            findViewById(R.id.btnNight),
            findViewById(R.id.btnAuto),
            findViewById(R.id.btnSettings),
        )
        barActions[0].setOnClickListener { openCatalog() }
        barActions[1].setOnClickListener { addBookmark() }
        barActions[2].setOnClickListener { toggleNight() }
        barActions[3].setOnClickListener { openAutoSheet() }
        barActions[4].setOnClickListener { openSettingsSheet() }
        findViewById<TextView>(R.id.btnStopAuto).setOnClickListener { stopAuto() }
    }

    private fun setupReader() {
        applyStyle()
        readerView.onPageChanged = { updateIndicator() }
        readerView.onTapCenter = { toggleMenu() }
        readerView.onTapEdge = { dir ->
            if (autoRunning) {
                stopAuto()
            } else {
                if (dir == 0) readerView.goPrev() else readerView.goNext()
                saveProgress()
            }
        }
        readerView.onAutoReachedEnd = { if (autoRunning) stopAuto() }
    }

    private fun applyStyle() {
        val theme = resolveTheme()
        readerView.setStyle(
            theme.bg, theme.text,
            settings.fontSize, settings.lineHeight, settings.pageMode,
        )
        findViewById<View>(R.id.root).setBackgroundColor(theme.bg)
        topBar.setBackgroundColor(theme.bg)
        bottomBar.setBackgroundColor(theme.bg)
        val barText = theme.text
        titleText.setTextColor(barText)
        pageIndicator.setTextColor(barText)
        barActions.forEach { it.setTextColor(barText) }
        // 夜间按钮文字随状态切换
        val isNight = settings.bgColor == 0xFF1C1C1E.toInt()
        findViewById<TextView>(R.id.btnNight).text = if (isNight) "日间模式" else "夜间模式"
        // 夜间主题下沉状态栏颜色
        window.statusBarColor = theme.bg
    }

    /** 找到与当前设置最接近的主题（自定义色以夜间开关判定） */
    private fun resolveTheme(): Settings.Theme {
        return THEMES.firstOrNull { it.bg == settings.bgColor }
            ?: if (settings.bgColor == 0xFF1C1C1E.toInt()) THEMES[6] else THEMES[0]
    }

    /** 根据内容区尺寸估算每行字数/每页行数，交给后台分页 */
    private fun loadBook() {
        loadingView.visibility = View.VISIBLE
        readerView.post {
            val availW = readerView.width - 96f
            val availH = readerView.height - 80f
            val charsPerLine = (availW / settings.fontSize).toInt().coerceIn(8, 60)
            val linesPerPage = (availH / (settings.fontSize * settings.lineHeight)).toInt().coerceIn(5, 80)
            loader.load(bookPath, charsPerLine, linesPerPage,
                onDone = { result ->
                    fullText = result.text
                    chapters = result.chapters
                    readerView.setContent(result.paginated, result.text.length)
                    loadingView.visibility = View.GONE

                    // 续读定位
                    if (lastPos > 0 && result.paginated.starts.isNotEmpty()) {
                        var idx = 0
                        for (i in result.paginated.starts.indices) {
                            if (result.paginated.starts[i] <= lastPos) idx = i else break
                        }
                        readerView.setCurrentIndex(idx)
                    }
                    updateIndicator()
                },
                onError = { t ->
                    loadingView.visibility = View.GONE
                    Toast.makeText(this, "加载失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    /** 改字号/行距后，用已读入的文本后台重排版，不重读文件 */
    private fun repaginate() {
        val availW = readerView.width - 96f
        val availH = readerView.height - 80f
        val charsPerLine = (availW / settings.fontSize).toInt().coerceIn(8, 60)
        val linesPerPage = (availH / (settings.fontSize * settings.lineHeight)).toInt().coerceIn(5, 80)
        val oldPos = readerView.currentPosition()
        loader.repaginate(fullText, charsPerLine, linesPerPage) { pg ->
            readerView.setContent(pg, fullText.length)
            // 按字符位置恢复
            var idx = 0
            for (i in pg.starts.indices) {
                if (pg.starts[i] <= oldPos) idx = i else break
            }
            readerView.setCurrentIndex(idx)
            updateIndicator()
        }
    }

    private fun updateIndicator() {
        val cur = readerView.getCurrentIndex() + 1
        val total = maxOf(1, readerView.getPageCount())
        pageIndicator.text = "$cur/$total"
    }

    private fun toggleMenu() {
        menuVisible = !menuVisible
        topBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
        bottomBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
    }

    private fun toggleNight() {
        val isNight = settings.bgColor == 0xFF1C1C1E.toInt()
        if (isNight) {
            settings.bgColor = THEMES[0].bg
            settings.textColor = THEMES[0].text
        } else {
            settings.bgColor = THEMES[6].bg
            settings.textColor = THEMES[6].text
        }
        applyStyle()
    }

    private fun addBookmark() {
        val pos = readerView.currentPosition()
        var title = "书签"
        for (ch in chapters) {
            if (ch.start <= pos) title = ch.title else break
        }
        db.addBookmark(bookId, pos, title)
        Toast.makeText(this, "已添加书签：$title", Toast.LENGTH_SHORT).show()
    }

    private fun openCatalog() {
        CatalogSheet.show(this, chapters) { idx ->
            // 按字符位置跳到章节
            val target = chapters[idx].start
            val pg = readerView.getStarts()
            var page = 0
            for (i in pg.indices) {
                if (pg[i] <= target) page = i else break
            }
            readerView.setCurrentIndex(page)
            saveProgress()
            updateIndicator()
        }
    }

    private fun openSettingsSheet() {
        SettingsSheet.show(this, settings,
            onStyleChanged = { applyStyle() },
            onLayoutChanged = { applyStyle(); repaginate() },
            onAutoOpen = { openAutoSheet() },
        )
    }

    private fun openAutoSheet() {
        AutoSheet.show(this, settings,
            onStart = { scrollMode, speed, interval -> startAuto(scrollMode, speed, interval) }
        )
    }

    private fun startAuto(scrollMode: Boolean, speed: Float, interval: Long) {
        saveProgress()
        pageModeBeforeAuto = settings.pageMode
        autoRunning = true
        autoScrollMode = scrollMode
        if (menuVisible) toggleMenu()

        if (scrollMode) {
            settings.pageMode = 3
            applyStyle()
            autoBar.visibility = View.VISIBLE
            autoStatus.text = getString(R.string.auto_scroll)
            autoRunnable = object : Runnable {
                override fun run() {
                    val reachedEnd = readerView.autoScrollStep(speed)
                    if (reachedEnd) {
                        stopAuto()
                    } else {
                        saveProgress()
                        handler.postDelayed(this, 16)
                    }
                }
            }
            handler.post(autoRunnable!!)
        } else {
            if (settings.pageMode == 3) settings.pageMode = 0
            applyStyle()
            autoBar.visibility = View.VISIBLE
            autoStatus.text = getString(R.string.auto_page)
            autoRunnable = object : Runnable {
                override fun run() {
                    readerView.goNext()
                    saveProgress()
                    updateIndicator()
                    handler.postDelayed(this, interval)
                }
            }
            handler.postDelayed(autoRunnable!!, interval)
        }
    }

    private fun stopAuto() {
        autoRunnable?.let { handler.removeCallbacks(it) }
        autoRunnable = null
        autoRunning = false
        autoBar.visibility = View.GONE
        settings.pageMode = pageModeBeforeAuto
        applyStyle()
        saveProgress()
    }

    private fun saveProgress() {
        if (fullText.isEmpty()) return
        val pos = readerView.currentPosition()
        val progress = (pos.toFloat() / fullText.length).coerceIn(0f, 1f)
        db.updateProgress(bookId, progress, pos)
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
    }

    override fun onDestroy() {
        super.onDestroy()
        autoRunnable?.let { handler.removeCallbacks(it) }
        saveProgress()
        loader.shutdown()
    }
}
