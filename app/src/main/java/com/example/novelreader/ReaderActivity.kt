package com.example.novelreader

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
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

    // 底部状态栏（随菜单显示，阅读时隐藏）
    private lateinit var statusBar: View
    private lateinit var statusChapter: TextView
    private lateinit var statusPage: TextView
    private lateinit var statusProgress: ProgressBar

    // 章节导航游标：跳章后记目标章，用户手动翻动即清空回落到按位置判定
    private var chapterCursor = -1
    private var chapterJumping = false

    // 底部章节导航（上一章 / 下一章，随菜单显示）
    private lateinit var pageNavBar: View
    private lateinit var btnPrev: TextView
    private lateinit var btnNext: TextView
    private lateinit var navPageText: TextView
    private lateinit var loadingText: TextView
    private lateinit var drawerDivider: View

    // 左侧抽屉（目录 / 书签）
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var drawerPane: View
    private lateinit var drawerList: RecyclerView
    private lateinit var tabCatalog: TextView
    private lateinit var tabBookmark: TextView
    private lateinit var drawerAdapter: DrawerAdapter
    private var drawerTab = 0 // 0 目录 1 书签
    private var currentTheme: Settings.Theme = THEMES[0]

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
    private var autoTick = 0 // 自动滚动落盘降频计数

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        // 边到边绘制 + 手动吃状态栏/挖孔/导航栏 inset：Android 15 起系统强制边到边，
        // 不处理 inset 的话顶部栏会和时间、电量图标叠在一起
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 阅读期间不自动息屏
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        bookId = intent.getLongExtra("book_id", 0)
        bookName = intent.getStringExtra("book_name") ?: "未命名"
        bookPath = intent.getStringExtra("book_path") ?: ""
        lastPos = intent.getIntExtra("last_pos", 0)

        db = DbHelper(this)
        BookCache.init(cacheDir)
        settings = Settings(this)
        loader = TxtLoader()

        bindViews()
        setupInsets()
        setupReader()
        enterImmersive()
        loadBook()
    }

    /** 沉浸式：隐藏顶部状态栏与底部导航栏，阅读区占满整屏；边缘滑动可临时呼出 */
    private fun enterImmersive() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** 呼出系统栏（配合顶部/底部菜单一起显示） */
    private fun exitImmersive() {
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    /** 顶部让出状态栏/挖孔，底部让出导航栏：正文和菜单都不会再和系统信息交叉 */
    private fun setupInsets() {
        val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(type)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(drawerPane) { v, insets ->
            val b = insets.getInsets(type)
            v.setPadding(v.paddingLeft, b.top, v.paddingRight, b.bottom)
            insets
        }
    }

    private fun bindViews() {
        readerView = findViewById(R.id.readerView)
        loadingView = findViewById(R.id.loadingView)
        loadingText = findViewById(R.id.loadingText)
        topBar = findViewById(R.id.topBar)
        bottomBar = findViewById(R.id.bottomBar)
        autoBar = findViewById(R.id.autoBar)
        titleText = findViewById(R.id.titleText)
        pageIndicator = findViewById(R.id.pageIndicator)
        autoStatus = findViewById(R.id.autoStatus)
        drawerLayout = findViewById(R.id.drawerLayout)
        drawerPane = findViewById(R.id.drawerPane)
        drawerDivider = findViewById(R.id.drawerDivider)
        drawerList = findViewById(R.id.drawerList)
        statusBar = findViewById(R.id.statusBar)
        statusChapter = findViewById(R.id.statusChapter)
        statusPage = findViewById(R.id.statusPage)
        statusProgress = findViewById(R.id.statusProgress)
        pageNavBar = findViewById(R.id.pageNavBar)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        navPageText = findViewById(R.id.navPageText)
        tabCatalog = findViewById(R.id.tabCatalog)
        tabBookmark = findViewById(R.id.tabBookmark)
        titleText.text = bookName

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        barActions = listOf(
            findViewById(R.id.btnCatalog),
            findViewById(R.id.btnBookmark),
            findViewById(R.id.btnNight),
            findViewById(R.id.btnAuto),
            findViewById(R.id.btnSettings),
        )
        barActions[0].setOnClickListener { openCatalogDrawer() }
        barActions[1].setOnClickListener { addBookmark() }
        barActions[2].setOnClickListener { toggleNight() }
        barActions[3].setOnClickListener { openAutoSheet() }
        barActions[4].setOnClickListener { openSettingsSheet() }
        tabCatalog.setOnClickListener { switchDrawerTab(0) }
        tabBookmark.setOnClickListener { switchDrawerTab(1) }
        findViewById<TextView>(R.id.btnStopAuto).setOnClickListener { stopAuto() }
        btnPrev.setOnClickListener { jumpChapterBy(-1) }
        btnNext.setOnClickListener { jumpChapterBy(1) }
    }

    private fun setupReader() {
        // 底部状态栏占 30dp，分页预算与绘制避开
        readerView.bottomInset = resources.displayMetrics.density * 30f

        // 抽屉列表
        drawerList.layoutManager = LinearLayoutManager(this)
        drawerAdapter = DrawerAdapter(
            0, emptyList(), emptyList(), currentTheme, 0, 1,
            onClick = { idx ->
                if (drawerTab == 0) jumpToChapter(idx) else jumpToBookmark(idx)
                drawerLayout.closeDrawer(GravityCompat.START)
            },
            onLongClick = { idx ->
                val bm = db.bookmarks(bookId).getOrNull(idx)
                if (bm != null) {
                    db.deleteBookmark(bm.id)
                    Toast.makeText(this, "已删除书签", Toast.LENGTH_SHORT).show()
                    refreshDrawer()
                }
            },
        )
        drawerList.adapter = drawerAdapter

        // 抽屉关闭后，菜单没打开就重新回到沉浸式（隐藏系统栏）
        drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerClosed(drawerView: View) {
                if (!menuVisible) enterImmersive()
            }
        })

        applyStyle()
        readerView.onPageChanged = { if (!chapterJumping) chapterCursor = -1; updateIndicator() }
        readerView.onScrollProgress = { if (!chapterJumping) chapterCursor = -1; updateIndicator() } // 手动拖动/惯性/自动滚动统一驱动状态栏
        readerView.onDragEnd = { saveProgress() }           // 滚动拖动松手即落盘，防杀进程丢进度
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
        currentTheme = theme
        readerView.setStyle(
            theme.bg, theme.text,
            settings.fontSize, settings.lineHeight, settings.pageMode,
        )
        findViewById<View>(R.id.root).setBackgroundColor(theme.bg)
        topBar.setBackgroundColor(theme.bg)
        bottomBar.setBackgroundColor(theme.bg)
        // 翻页导航栏背景与正文/菜单同主题，夜间不再残留浅色底
        pageNavBar.setBackgroundColor(theme.bg)
        val barText = theme.text
        titleText.setTextColor(barText)
        pageIndicator.setTextColor(barText)
        barActions.forEach { it.setTextColor(barText) }
        // 翻页导航按钮与页码共用同一套文字亮度
        btnPrev.setTextColor(barText)
        btnNext.setTextColor(barText)
        navPageText.setTextColor(barText)

        // 状态栏：背景同主题，文字与标题/菜单共用同一套亮度，进度条随主题
        findViewById<View>(R.id.statusBar).setBackgroundColor(theme.bg)
        statusChapter.setTextColor(barText)
        statusPage.setTextColor(barText)
        statusProgress.progressTintList = ColorStateList.valueOf(theme.text)
        statusProgress.progressBackgroundTintList =
            ColorStateList.valueOf((0x22 shl 24) or (theme.text and 0x00FFFFFF))

        // 抽屉与底部导航栏沉浸
        drawerPane.setBackgroundColor(theme.bg)
        drawerDivider.setBackgroundColor((0x22 shl 24) or (theme.text and 0x00FFFFFF))
        loadingText.setTextColor(barText)
        window.navigationBarColor = theme.bg
        syncTabs()
        refreshDrawer()

        // 夜间按钮文字随状态切换
        val night = settings.isNight
        findViewById<TextView>(R.id.btnNight).text = if (night) "日间模式" else "夜间模式"
        // 状态栏 / 导航栏：背景随主题，图标明暗跟着主题走（暗色用浅色图标）
        window.statusBarColor = theme.bg
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
        // 日间/夜间各用各的亮度（夜间默认 25 档，可再往下调）
        applyBrightness()
        // 模式切换时 ReaderView 内部已换算位置，这里同步落盘（fullText 未加载时 saveProgress 会自行早退）
        saveProgress()
    }

    /** 应用当前主题对应的亮度：相对系统变暗系数 + 夜间极暗遮罩 */
    private fun applyBrightness() {
        val pct = settings.brightnessPct()
        val lp = window.attributes
        lp.screenBrightness = settings.windowBrightness(pct)
        window.attributes = lp
        // 压黑遮罩由阅读视图自绘，避免再叠一层带 alpha 的独立合成层（滚动时易出重影/闪烁）
        readerView.setDimAlpha(settings.dimAlpha())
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
            val dens = resources.displayMetrics.density
            val fontSizePx = settings.fontSize * dens
            val availW = readerView.width - readerView.contentHPadding() * 2
            val availH = readerView.height - readerView.contentVPadding() - readerView.bottomInset
            val charsPerLine = (availW / fontSizePx).toInt().coerceIn(8, 60)
            val linesPerPage = (availH / (fontSizePx * settings.lineHeight)).toInt().coerceIn(5, 80)
            loader.load(bookPath, charsPerLine, linesPerPage, availW, fontSizePx,
                onDone = { result ->
                    fullText = result.text
                    chapters = result.chapters
                    readerView.setContent(result.paginated, result.text.length)
                    readerView.setLines(result.lines, result.lineStarts)
                    loadingView.visibility = View.GONE

                    // 续读定位：翻页模式按页，滚动模式按字符位置滚动
                    if (lastPos > 0 && result.paginated.starts.isNotEmpty()) {
                        if (readerView.isScrollMode()) {
                            readerView.scrollToChar(lastPos)
                        } else {
                            var idx = 0
                            for (i in result.paginated.starts.indices) {
                                if (result.paginated.starts[i] <= lastPos) idx = i else break
                            }
                            readerView.setCurrentIndex(idx)
                        }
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
        val dens = resources.displayMetrics.density
        val fontSizePx = settings.fontSize * dens
        val availW = readerView.width - readerView.contentHPadding() * 2
        val availH = readerView.height - readerView.contentVPadding() - readerView.bottomInset
        val charsPerLine = (availW / fontSizePx).toInt().coerceIn(8, 60)
        val linesPerPage = (availH / (fontSizePx * settings.lineHeight)).toInt().coerceIn(5, 80)
        val oldPos = readerView.currentPosition()
        chapterCursor = -1 // 版式变了，章节游标作废，回落按位置判定
        loader.repaginate(fullText, charsPerLine, linesPerPage, availW, fontSizePx) { pg, lines, lineStarts ->
            readerView.setContent(pg, fullText.length)
            readerView.setLines(lines, lineStarts)
            // 按字符位置恢复：滚动模式滚到对应行，翻页模式切到对应页
            if (readerView.isScrollMode()) {
                readerView.scrollToChar(oldPos)
            } else {
                var idx = 0
                for (i in pg.starts.indices) {
                    if (pg.starts[i] <= oldPos) idx = i else break
                }
                readerView.setCurrentIndex(idx)
            }
            updateIndicator()
        }
    }

    private fun updateIndicator() {
        val cur = readerView.getCurrentIndex() + 1
        val total = maxOf(1, readerView.getPageCount())
        pageIndicator.text = "$cur/$total"
        // 章节导航按钮边界：无目录或只有一章时不可跳章；禁用态只压暗，不改主题色
        val curCh = currentChapterIndex()
        val chCount = chapters.size
        navPageText.text = if (curCh >= 0) "第 ${curCh + 1}/$chCount 章" else "$cur/$total"
        val canPrevCh = curCh > 0
        val canNextCh = curCh in 0 until chCount - 1
        btnPrev.isEnabled = canPrevCh
        btnNext.isEnabled = canNextCh
        val disabled = (0x66 shl 24) or (currentTheme.text and 0x00FFFFFF)
        btnPrev.setTextColor(if (canPrevCh) currentTheme.text else disabled)
        btnNext.setTextColor(if (canNextCh) currentTheme.text else disabled)
        // 底部状态栏：章节名 + 百分比 + 页码 + 进度条
        if (fullText.isEmpty()) {
            statusPage.text = ""
            statusChapter.text = ""
            statusProgress.progress = 0
            return
        }
        val pos = readerView.currentPosition()
        val pct = (pos.toFloat() / fullText.length).coerceIn(0f, 1f)
        statusPage.text = "%.1f%%  %d/%d".format(pct * 100, cur, total)
        statusProgress.progress = (pct * 1000).toInt()
        statusChapter.text = chapters.getOrNull(currentChapterIndex())?.title ?: ""
    }

    private fun toggleMenu() {
        menuVisible = !menuVisible
        topBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
        bottomBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
        // 章节/进度栏与翻页导航随菜单一起显示，阅读时隐藏
        statusBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
        pageNavBar.visibility = if (menuVisible) View.VISIBLE else View.GONE
        // 菜单打开时呼出系统栏，关闭时回到沉浸式隐藏
        if (menuVisible) exitImmersive() else enterImmersive()
    }

    private fun toggleNight() {
        val isNight = settings.isNight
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

    /** 打开左侧抽屉（默认目录 tab） */
    private fun openCatalogDrawer() {
        drawerTab = 0
        syncTabs()
        refreshDrawer()
        drawerLayout.openDrawer(GravityCompat.START)
        exitImmersive()
    }

    private fun switchDrawerTab(tab: Int) {
        drawerTab = tab
        syncTabs()
        refreshDrawer()
    }

    private fun syncTabs() {
        // 两个 tab 共用同一套文字亮度，选中态只靠加粗区分
        val t = currentTheme.text
        tabCatalog.setTextColor(t)
        tabBookmark.setTextColor(t)
        tabCatalog.setTypeface(null, if (drawerTab == 0) Typeface.BOLD else Typeface.NORMAL)
        tabBookmark.setTypeface(null, if (drawerTab == 1) Typeface.BOLD else Typeface.NORMAL)
    }

    /** 按当前 tab 刷新抽屉列表；目录模式定位并高亮当前章节 */
    private fun refreshDrawer() {
        val pos = readerView.currentPosition()
        val curCh = chapters.indexOfLast { it.start <= pos }.coerceAtLeast(0)
        drawerAdapter.update(drawerTab, chapters, db.bookmarks(bookId), currentTheme, curCh, fullText.length)
        if (drawerTab == 0) {
            (drawerList.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(curCh, 240)
        }
    }

    private fun jumpToChapter(idx: Int) {
        if (idx !in chapters.indices) return
        // 跳章期间用户并未主动翻动：抑制游标清空，落位后再记下目标章，
        // 保证连续点击上一章/下一章能逐章走，而不是停在原页反复算同一目标
        chapterJumping = true
        try {
            jumpToChar(chapters[idx].start)
        } finally {
            chapterJumping = false
        }
        chapterCursor = idx
        updateIndicator()
    }

    /**
     * 当前所在章节序号（0 起，无目录返回 -1）。
     * 翻页模式下 currentPosition() 取的是"本页起始字符"，章节起点若落在本页内
     * （上一章末尾的余行和本章标题同页），必须算作本章，否则跳章后会判定成上一章，
     * 导致"下一章"再点无效。
     */
    private fun currentChapterIndex(): Int {
        if (chapters.isEmpty()) return -1
        // 刚跳章时以游标为准：跳过去的页可能以上一章余行为页首，纯按位置会判回上一章
        if (chapterCursor in chapters.indices) return chapterCursor
        val pos = readerView.currentPosition()
        var idx = maxOf(0, chapters.indexOfLast { it.start <= pos })
        if (!readerView.isScrollMode()) {
            val starts = readerView.getStarts()
            val pageStart = starts.getOrNull(readerView.getCurrentIndex()) ?: pos
            val pageEnd = starts.getOrNull(readerView.getCurrentIndex() + 1) ?: fullText.length
            val next = idx + 1
            if (next in chapters.indices && chapters[next].start in pageStart until pageEnd) idx = next
        }
        return idx
    }

    /** 按当前所在章节前后跳一章（delta = -1 上一章 / +1 下一章） */
    private fun jumpChapterBy(delta: Int) {
        if (chapters.size < 2) return
        val curCh = currentChapterIndex()
        if (curCh < 0) return
        val target = curCh + delta
        if (target !in chapters.indices) return
        jumpToChapter(target)
    }

    private fun jumpToBookmark(idx: Int) {
        val bm = db.bookmarks(bookId).getOrNull(idx) ?: return
        jumpToChar(bm.pos)
    }

    /** 统一按字符位置跳转：滚动模式滚到目标行，翻页模式切到目标页 */
    private fun jumpToChar(target: Int) {
        if (readerView.isScrollMode()) {
            readerView.scrollToChar(target)
        } else {
            val pg = readerView.getStarts()
            var page = 0
            for (i in pg.indices) {
                if (pg[i] <= target) page = i else break
            }
            readerView.setCurrentIndex(page)
        }
        saveProgress()
        updateIndicator()
    }

    private fun openSettingsSheet() {
        SettingsSheet.show(this, settings,
            onStyleChanged = { applyStyle() },
            onLayoutChanged = { applyStyle(); repaginate() },
            onBrightnessChanged = { applyBrightness() },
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
                        autoTick++
                        // 进度 UI 由 onScrollProgress 每帧驱动；SQLite 落盘降到 ~0.5s 一次
                        if (autoTick % 30 == 0) saveProgress()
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

    override fun onResume() {
        super.onResume()
        // 回到前台重新套用亮度（期间可能被系统亮度调节改过）
        applyBrightness()
        if (!menuVisible) enterImmersive()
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
