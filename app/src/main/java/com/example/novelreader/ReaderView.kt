package com.example.novelreader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 自绘阅读视图。用 StaticLayout 逐页排版文字（原生、无 WebView、无重型引擎）。
 * 支持：仿真/覆盖/无动画/滚动四种模式、点击翻页、左右滑动翻页、自动滚动。
 */
class ReaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    // 数据
    private var pages: List<String> = emptyList()
    private var starts: List<Int> = emptyList()
    private var currentIndex = 0
    private var fullTextLength = 1

    // 滚动模式预断行（后台构建一次，反复绘制）
    private var lines: List<String> = emptyList()
    private var lineStarts: List<Int> = emptyList() // 每行起始字符偏移，供跳转换算

    // 样式（字号统一转成像素，避免高密度屏字体过小）
    private var bgColor = 0xFFF7F4EC.toInt()
    private var textColor = 0xFF333333.toInt()
    private var fontSizePx = 19f * 3f
    private var lineHeight = 1.7f
    private var pageMode = 0 // 0仿真 1覆盖 2无动画 3滚动

    // 绘制
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT }
    private val dimPaint = Paint().apply { color = 0xFF000000.toInt() }

    /** 夜间额外压黑遮罩的不透明度（0..1）；直接画在本视图内，避免再叠一层带 alpha 的独立合成层 */
    private var dimAlpha = 0f
    fun setDimAlpha(a: Float) {
        dimAlpha = a.coerceIn(0f, 1f)
        invalidate()
    }

    private val density = resources.displayMetrics.density
    private val paddingH = 30f * density // 左右各 30px→10dp 紧凑排版
    private val paddingTop = 20f * density // 顶部留白（原 40dp 的一半，屏幕上不再空一大块）
    private val paddingBottom = 40f * density

    /** 惯性滚动器：fling 松手后自然减速，替代旧的"整段位移突跳" */
    private val scroller = OverScroller(context)

    /** 底部让出的像素高度（常驻状态栏），分页预算与绘制都避开 */
    var bottomInset = 0f
        set(value) {
            field = value
            recalcMaxScroll()
            invalidate()
        }

    // 翻页动画
    private var slideOffset = 0f // 0..1 当前页向左滑出比例
    private var animating = false
    private var animDirection = 1 // 1下一页 -1上一页

    // 滚动模式
    private var scrollY = 0f
    private var maxScrollY = 0f

    // 回调
    var onPageChanged: ((Int) -> Unit)? = null
    var onTapCenter: (() -> Unit)? = null
    var onTapEdge: ((Int) -> Unit)? = null // 0上一页 1下一页
    var onAutoReachedEnd: (() -> Unit)? = null
    var onScrollProgress: (() -> Unit)? = null // 滚动位置变化（手动拖动/惯性/自动滚动），驱动状态栏刷新
    var onDragEnd: (() -> Unit)? = null        // 手指抬起（滚动模式拖动结束），用于落盘进度

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (pageMode == 3) {
                onTapCenter?.invoke() // 滚动模式：轻点唤出菜单
            } else {
                val w = width
                when {
                    e.x < w * 0.28f -> onTapEdge?.invoke(0)
                    e.x > w * 0.72f -> onTapEdge?.invoke(1)
                    else -> onTapCenter?.invoke()
                }
            }
            return true
        }

        override fun onFling(
            e1: MotionEvent?, e2: MotionEvent,
            velocityX: Float, velocityY: Float,
        ): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (pageMode == 3) {
                // 滚动模式：惯性滑行（自然衰减，不跳变）
                if (abs(dy) > 40) {
                    scroller.forceFinished(true)
                    scroller.fling(
                        0, scrollY.toInt(),
                        0, (-velocityY * 0.8f).toInt(),
                        0, 0,
                        0, maxScrollY.toInt(),
                    )
                    postInvalidateOnAnimation()
                    return true
                }
            } else {
                if (abs(dx) > 60 && abs(dx) > abs(dy)) {
                    if (dx < 0) goNext() else goPrev()
                    return true
                }
            }
            return false
        }

        override fun onScroll(
            e1: MotionEvent?, e2: MotionEvent,
            distanceX: Float, distanceY: Float,
        ): Boolean {
            if (pageMode == 3) {
                scroller.forceFinished(true) // 手指拖动期间终止惯性
                scrollY = (scrollY + distanceY).coerceIn(0f, maxScrollY)
                onScrollProgress?.invoke() // 手动拖动也实时刷新状态栏
                invalidate()
                return true
            }
            return false
        }
    })

    /** OverScroller 惯性滚动的标准驱动：每帧推进 scrollY */
    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat().coerceIn(0f, maxScrollY)
            onScrollProgress?.invoke() // 惯性滑行期间实时刷新状态栏
            invalidate()
            postInvalidateOnAnimation()
        }
    }

    fun setContent(paginated: Paginated, totalLength: Int) {
        this.pages = paginated.pages
        this.starts = paginated.starts
        this.fullTextLength = totalLength.coerceAtLeast(1)
        this.currentIndex = currentIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        recalcMaxScroll()
        invalidate()
    }

    fun getPageCount(): Int = pages.size

    fun getStarts(): List<Int> = starts

    fun setStyle(bg: Int, text: Int, size: Float, line: Float, mode: Int) {
        val oldMode = pageMode
        bgColor = bg
        textColor = text
        fontSizePx = size * resources.displayMetrics.density
        lineHeight = line
        pageMode = mode
        textPaint.color = text
        textPaint.textSize = fontSizePx
        setBackgroundColor(bg)
        recalcMaxScroll()
        if (mode != oldMode) syncPositionAcrossModes(oldMode)
        invalidate()
    }

    /**
     * 模式切换时的位置同步（滚动模式用 scrollY，翻页模式用页码，两者必须换算，
     * 否则从滚动/自动滚动切回翻页后，内部页码停留在旧位置，翻页会"跳回"且进度不动）
     */
    private fun syncPositionAcrossModes(oldMode: Int) {
        if (oldMode == 3 && pageMode != 3) {
            // 滚动 → 翻页：按滚动比例换算页码
            if (pages.isNotEmpty() && maxScrollY > 0) {
                val ratio = (scrollY / maxScrollY).coerceIn(0f, 1f)
                currentIndex = (ratio * (pages.size - 1)).toInt().coerceIn(0, pages.size - 1)
                onPageChanged?.invoke(currentIndex)
            }
        } else if (oldMode != 3 && pageMode == 3) {
            // 翻页 → 滚动：按当前页字符位置换算滚动坐标
            val pos = if (currentIndex < starts.size) starts[currentIndex] else 0
            scrollToChar(pos)
        }
    }

    /** 滚动模式的预断行数据（由 TxtLoader 后台构建） */
    fun setLines(l: List<String>, starts: List<Int>) {
        lines = l
        lineStarts = starts
        recalcMaxScroll()
        invalidate()
    }

    fun isScrollMode(): Boolean = pageMode == 3

    /** 滚动模式：按字符位置滚动到目标行（目录/书签跳转、续读定位） */
    fun scrollToChar(pos: Int) {
        if (lines.isEmpty() || lineStarts.isEmpty()) return
        var k = lineStarts.indexOfLast { it <= pos }
        if (k < 0) k = 0
        val lineH = fontSizePx * lineHeight
        scroller.forceFinished(true)
        // 与 drawScrollMode 的坐标基准保持一致（行 y = paddingTop + k*lineH - scrollY），
        // 否则跳转后目标行会偏移一行，章节起点被判到上一章
        scrollY = (paddingTop + k * lineH).coerceIn(0f, maxScrollY)
        invalidate()
    }

    fun setCurrentIndex(index: Int) {
        currentIndex = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        scrollY = 0f
        onPageChanged?.invoke(currentIndex)
        invalidate()
    }

    fun getCurrentIndex(): Int =
        if (pageMode == 3 && pages.isNotEmpty() && maxScrollY > 0) {
            // 滚动模式：按滚动比例折算近似页码（仅用于页码显示）
            ((scrollY / maxScrollY) * (pages.size - 1)).toInt().coerceIn(0, pages.size - 1)
        } else {
            currentIndex
        }

    /** 当前阅读位置（字符偏移） */
    fun currentPosition(): Int {
        if (pageMode == 3 && maxScrollY > 0) {
            // 滚动模式：按"当前首行"精确换算（行数据由 TxtLoader 预断行给出）。
            // 旧实现按滚动比例折算全文偏移，误差可达几屏，导致章节判定滞后、
            // 下一章/上一章按钮需要连点才生效。
            if (lineStarts.isNotEmpty() && fontSizePx > 0f) {
                val lineH = fontSizePx * lineHeight
                val k = ((scrollY - paddingTop) / lineH).toInt().coerceIn(0, lineStarts.size - 1)
                return lineStarts[k]
            }
            val ratio = (scrollY / maxScrollY).coerceIn(0f, 1f)
            return (ratio * fullTextLength).toInt()
        }
        // 翻页模式：用分页时记录的"每页起始字符偏移"精确映射。
        // 旧实现按页数比例估算，预算页与实际绘制页错位（网文换行密集时误差极大），
        // 导致状态栏章节/百分比严重滞后。
        if (currentIndex < starts.size) return starts[currentIndex]
        return (currentIndex.toFloat() / pages.size * fullTextLength).toInt()
    }

    fun progress(): Float = currentPosition().toFloat() / fullTextLength

    fun goNext() {
        if (animating) return // 动画中忽略新请求，防止重置导致页码不前进
        if (currentIndex >= pages.size - 1) {
            onAutoReachedEnd?.invoke()
            return
        }
        if (pageMode == 0 || pageMode == 1) {
            animDirection = 1
            slideOffset = 0f
            animating = true
            invalidate() // 关键：必须触发重绘，动画循环由 onDraw 推进
        } else {
            currentIndex++
            onPageChanged?.invoke(currentIndex)
            invalidate()
        }
    }

    fun goPrev() {
        if (animating) return
        if (currentIndex <= 0) return
        if (pageMode == 0 || pageMode == 1) {
            animDirection = -1
            slideOffset = 0f
            animating = true
            invalidate() // 关键：必须触发重绘
        } else {
            currentIndex--
            onPageChanged?.invoke(currentIndex)
            invalidate()
        }
    }

    /** 底部翻页按钮：翻页模式走整页翻页；滚动模式按一屏上下翻 */
    fun prevPage() {
        if (pageMode != 3) { goPrev(); return }
        scroller.forceFinished(true)
        val visible = (height - paddingTop - paddingBottom - bottomInset).coerceAtLeast(1f)
        scrollY = (scrollY - visible).coerceIn(0f, maxScrollY)
        onScrollProgress?.invoke()
        onDragEnd?.invoke()
        invalidate()
    }

    /** 底部翻页按钮：翻页模式走整页翻页；滚动模式按一屏上下翻 */
    fun nextPage() {
        if (pageMode != 3) { goNext(); return }
        scroller.forceFinished(true)
        val visible = (height - paddingTop - paddingBottom - bottomInset).coerceAtLeast(1f)
        scrollY = (scrollY + visible).coerceIn(0f, maxScrollY)
        onScrollProgress?.invoke()
        onDragEnd?.invoke()
        invalidate()
    }

    /** 是否已在开头（用于禁用上一页按钮） */
    fun isAtStart(): Boolean =
        if (pageMode == 3) scrollY <= 0f else currentIndex <= 0

    /** 是否已在末尾（用于禁用下一页按钮） */
    fun isAtEnd(): Boolean =
        if (pageMode == 3) scrollY >= maxScrollY else currentIndex >= pages.size - 1

    /** 自动滚动一步；返回是否已到底（同时终止惯性滑行避免打架） */
    fun autoScrollStep(px: Float): Boolean {
        if (pageMode != 3) return true
        scroller.forceFinished(true)
        val next = scrollY + px
        if (next >= maxScrollY) {
            scrollY = maxScrollY
            onScrollProgress?.invoke()
            invalidate()
            return true
        }
        scrollY = next
        onScrollProgress?.invoke()
        invalidate()
        return false
    }

    /** 内容区左右内边距（供分页预算与绘制保持一致） */
    fun contentHPadding(): Float = paddingH

    /** 内容区上下内边距合计（上 20dp + 下 40dp），供分页预算与绘制保持一致 */
    fun contentVPadding(): Float = paddingTop + paddingBottom

    private fun recalcMaxScroll() {
        val visibleH = (height - paddingTop - paddingBottom - bottomInset).coerceAtLeast(1f)
        maxScrollY = if (lines.isNotEmpty()) {
            // 精确：滚动总高 = 全部行高 + 上下边距；可视区之外即为可滚动量
            val total = lines.size * fontSizePx * lineHeight + paddingTop + paddingBottom + bottomInset
            (total - height).coerceAtLeast(0f)
        } else {
            // 行数据未就绪时退回按页估算
            val pageCount = pages.size.coerceAtLeast(1)
            (visibleH * (pageCount - 1)).coerceAtLeast(0f)
        }
        scrollY = scrollY.coerceIn(0f, maxScrollY)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalcMaxScroll()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 滚动模式拖动结束（抬手）：通知外部落盘进度（惯性由 computeScroll 继续）
        if (event.actionMasked == MotionEvent.ACTION_UP && pageMode == 3) {
            onDragEnd?.invoke()
        }
        return gesture.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // SRC 模式整屏铺底色：每帧从一块不透明底色起步，杜绝上一帧文字残留被叠进合成结果（重影/发虚）
        canvas.drawColor(bgColor, PorterDuff.Mode.SRC)
        if (pages.isNotEmpty()) {
            if (pageMode == 3) {
                drawScrollMode(canvas)
            } else {
                drawPageMode(canvas)
            }
        }
        // 压黑遮罩直接画在本视图内，不再用一个带 alpha 的独立 View 去做二次合成
        if (dimAlpha > 0f) {
            dimPaint.alpha = (dimAlpha * 255f).roundToInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        }
    }

    /** 翻页模式：当前页 + 目标页双层绘制（仿真=整体平移，覆盖=目标页垫底当前页滑出） */
    private fun drawPageMode(canvas: Canvas) {
        val page = pages.getOrNull(currentIndex) ?: return
        if (!animating) {
            drawPageText(canvas, page)
            return
        }

        val targetIdx = if (animDirection > 0) currentIndex + 1 else currentIndex - 1
        val targetPage = pages.getOrNull(targetIdx)
        val w = width.toFloat()

        if (pageMode == 1) {
            // 覆盖：目标页静止在下层，当前页向滑动方向滑出
            if (targetPage != null) drawPageText(canvas, targetPage)
            canvas.save()
            canvas.translate(-w * slideOffset * animDirection, 0f)
            drawPageText(canvas, page)
            canvas.restore()
        } else {
            // 仿真：当前页滑出、目标页从另一侧滑入，整体平移
            canvas.save()
            canvas.translate(w * (1f - slideOffset) * animDirection, 0f)
            if (targetPage != null) drawPageText(canvas, targetPage)
            canvas.restore()
            canvas.save()
            canvas.translate(-w * slideOffset * animDirection, 0f)
            drawPageText(canvas, page)
            canvas.restore()
        }

        slideOffset += 0.06f
        if (slideOffset >= 1f) {
            slideOffset = 0f
            animating = false
            currentIndex = targetIdx
            onPageChanged?.invoke(currentIndex)
        }
        postInvalidateOnAnimation()
    }

    /** 绘制一页文字：按行拆分（考虑中文宽度），逐行画 */
    private fun drawPageText(canvas: Canvas, page: String) {
        val lineH = fontSizePx * lineHeight
        val availW = width - paddingH * 2
        val maxLines = ((height - paddingTop - paddingBottom - bottomInset) / lineH).toInt().coerceAtLeast(1)
        var y = paddingTop + fontSizePx

        var lineBuf = StringBuilder()
        var lineWidth = 0f
        var linesDrawn = 0

        for (ch in page) {
            if (linesDrawn >= maxLines) break
            val cw = if (ch.code < 128) textPaint.measureText(ch.toString()) else fontSizePx
            if (lineWidth + cw > availW && lineBuf.isNotEmpty()) {
                canvas.drawText(lineBuf.toString(), paddingH, y, textPaint)
                lineBuf.setLength(0)
                lineWidth = 0f
                y += lineH
                linesDrawn++
            }
            if (ch == '\n') {
                canvas.drawText(lineBuf.toString(), paddingH, y, textPaint)
                lineBuf.setLength(0)
                lineWidth = 0f
                y += lineH
                linesDrawn++
            } else {
                lineBuf.append(ch)
                lineWidth += cw
            }
        }
        if (lineBuf.isNotEmpty() && linesDrawn < maxLines) {
            canvas.drawText(lineBuf.toString(), paddingH, y, textPaint)
        }
    }

    /**
     * 滚动模式：基于预断行数组绘制可视窗口。
     * 修复：旧实现 y 用全局行号累加，滚得越多文字被画到屏幕外越远（大面积空白），
     * 且每帧从第一行扫描全文，越滚越卡。现在只绘制屏幕内的行。
     * v2.2：绘制窗口按「行是否还与屏幕相交」计算，顶部留白也算可见区域——
     * 旧实现从 floor(scrollY/行高) 开始画，行越过留白还没滚出屏幕就被丢掉，
     * 看起来是「到最后一行突然跳一下消失」。现在会一直画到被屏幕上沿裁掉一半。
     */
    private fun drawScrollMode(canvas: Canvas) {
        if (lines.isEmpty()) return
        val lineH = fontSizePx * lineHeight
        // 滚动坐标对齐到整数像素，避免字形落在亚像素位置上导致边缘抗锯齿每帧重算、看着发虚忽深忽浅
        val sy = scrollY.roundToInt()
        val first = ((sy - paddingTop) / lineH).toInt().coerceIn(0, lines.size - 1)
        val last = (((sy - paddingTop + height) / lineH).toInt() + 1).coerceAtMost(lines.size)

        for (k in first until last) {
            val y = paddingTop + k * lineH - sy
            canvas.drawText(lines[k], paddingH, y + fontSizePx, textPaint)
        }
    }
}
