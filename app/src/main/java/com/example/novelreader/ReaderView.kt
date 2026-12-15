package com.example.novelreader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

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

    // 样式
    private var bgColor = 0xFFF7F4EC.toInt()
    private var textColor = 0xFF333333.toInt()
    private var fontSize = 19f
    private var lineHeight = 1.7f
    private var pageMode = 0 // 0仿真 1覆盖 2无动画 3滚动

    // 绘制
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT }
    private val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f
        textAlign = Paint.Align.RIGHT
    }
    private val paddingH = 48f
    private val paddingV = 40f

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
                // 滚动模式：上下滑动滚动
                if (abs(dy) > 40) {
                    smoothScroll(-dy * 1.5f)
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
                scrollY = (scrollY + distanceY).coerceIn(0f, maxScrollY)
                invalidate()
                return true
            }
            return false
        }
    })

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
        bgColor = bg
        textColor = text
        fontSize = size
        lineHeight = line
        pageMode = mode
        textPaint.color = text
        textPaint.textSize = size
        setBackgroundColor(bg)
        recalcMaxScroll()
        invalidate()
    }

    fun setCurrentIndex(index: Int) {
        currentIndex = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        scrollY = 0f
        onPageChanged?.invoke(currentIndex)
        invalidate()
    }

    fun getCurrentIndex(): Int = currentIndex

    /** 当前阅读位置（字符偏移） */
    fun currentPosition(): Int {
        if (pages.isEmpty()) return 0
        if (pageMode == 3 && maxScrollY > 0) {
            val ratio = (scrollY / maxScrollY).coerceIn(0f, 1f)
            return (ratio * fullTextLength).toInt()
        }
        // 翻页模式：估算当前页首字位置
        val ratio = currentIndex.toFloat() / pages.size
        return (ratio * fullTextLength).toInt()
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

    /** 自动滚动一步；返回是否已到底 */
    fun autoScrollStep(px: Float): Boolean {
        if (pageMode != 3) return true
        val next = scrollY + px
        if (next >= maxScrollY) {
            scrollY = maxScrollY
            invalidate()
            return true
        }
        scrollY = next
        invalidate()
        return false
    }

    private fun smoothScroll(delta: Float) {
        scrollY = (scrollY + delta).coerceIn(0f, maxScrollY)
        invalidate()
    }

    private fun recalcMaxScroll() {
        // 粗略估算滚动总高度：每页按可见高度换算
        val visibleH = (height - paddingV * 2).coerceAtLeast(1f)
        val pageCount = pages.size.coerceAtLeast(1)
        val total = visibleH * pageCount
        maxScrollY = (total - visibleH).coerceAtLeast(0f)
        scrollY = scrollY.coerceIn(0f, maxScrollY)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalcMaxScroll()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = gesture.onTouchEvent(event)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(bgColor)
        if (pages.isEmpty()) return

        if (pageMode == 3) {
            drawScrollMode(canvas)
        } else {
            drawPageMode(canvas)
        }
    }

    /** 翻页模式：当前页 + 目标页双层绘制（仿真=整体平移，覆盖=目标页垫底当前页滑出） */
    private fun drawPageMode(canvas: Canvas) {
        val page = pages.getOrNull(currentIndex) ?: return
        if (!animating) {
            drawPageText(canvas, page)
            drawPageIndicator(canvas)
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
        drawPageIndicator(canvas)

        slideOffset += 0.06f
        if (slideOffset >= 1f) {
            slideOffset = 0f
            animating = false
            currentIndex = targetIdx
            onPageChanged?.invoke(currentIndex)
        }
        postInvalidateOnAnimation()
    }

    /** 页码角标：跟随文字色（夜间自动变浅） */
    private fun drawPageIndicator(canvas: Canvas) {
        val indicator = "${currentIndex + 1}/${pages.size}"
        pagePaint.color = (textColor and 0x00FFFFFF) or (0x66 shl 24)
        canvas.drawText(indicator, width - paddingH, height - 16f, pagePaint)
    }

    /** 绘制一页文字：按行拆分（考虑中文宽度），逐行画 */
    private fun drawPageText(canvas: Canvas, page: String) {
        val lineH = fontSize * lineHeight
        val availW = width - paddingH * 2
        val maxLines = ((height - paddingV * 2) / lineH).toInt().coerceAtLeast(1)
        var y = paddingV + fontSize

        var lineBuf = StringBuilder()
        var lineWidth = 0f
        var linesDrawn = 0

        for (ch in page) {
            if (linesDrawn >= maxLines) break
            val cw = if (ch.code < 128) textPaint.measureText(ch.toString()) else fontSize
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

    /** 滚动模式：把所有页文字连起来，按滚动偏移绘制 */
    private fun drawScrollMode(canvas: Canvas) {
        val lineH = fontSize * lineHeight
        val availW = width - paddingH * 2
        val startLine = (scrollY / lineH).toInt().coerceAtLeast(0)
        val visibleLines = ((height - paddingV * 2) / lineH).toInt() + 2

        // 生成可见区间的行（跨页连续）
        var lineIndex = 0
        var y = paddingV - (scrollY - startLine * lineH)
        for (page in pages) {
            var lineBuf = StringBuilder()
            var lineWidth = 0f
            for (ch in page) {
                val cw = if (ch.code < 128) textPaint.measureText(ch.toString()) else fontSize
                if (lineWidth + cw > availW && lineBuf.isNotEmpty()) {
                    if (lineIndex in startLine until startLine + visibleLines) {
                        canvas.drawText(lineBuf.toString(), paddingH, y + fontSize, textPaint)
                    }
                    lineBuf.setLength(0)
                    lineWidth = 0f
                    y += lineH
                    lineIndex++
                }
                if (ch == '\n') {
                    if (lineIndex in startLine until startLine + visibleLines) {
                        canvas.drawText(lineBuf.toString(), paddingH, y + fontSize, textPaint)
                    }
                    lineBuf.setLength(0)
                    lineWidth = 0f
                    y += lineH
                    lineIndex++
                } else {
                    lineBuf.append(ch)
                    lineWidth += cw
                }
                if (lineIndex >= startLine + visibleLines) break
            }
            if (lineIndex >= startLine + visibleLines) break
        }
    }
}
