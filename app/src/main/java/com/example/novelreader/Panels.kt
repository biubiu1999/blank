package com.example.novelreader

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.example.novelreader.Settings.Companion.THEMES
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * 阅读设置 / 自动阅读弹层。
 * 视觉规范：面板背景与文字色跟随当前阅读主题（夜间自动变深），
 * 顶部圆角卡片、主题选择为圆形色块、翻页方式为胶囊 chips、主按钮为填充胶囊。
 * 注意：Kotlin 局部函数/lambda 只能引用在它之前声明的变量，控件与刷新函数
 * 必须遵循「先声明容器 → 再定义刷新 → 再填充内容 → 最后组装」的顺序。
 */

/** 顶部圆角面板背景 */
private fun panelBg(color: Int, dens: Float): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadii = floatArrayOf(
        26f * dens, 26f * dens,
        26f * dens, 26f * dens,
        0f, 0f, 0f, 0f,
    )
}

/** 胶囊/chip 背景：可选中填充或描边 */
private fun pillBg(fill: Int, stroke: Int, strokeW: Float, radiusDp: Float, dens: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radiusDp * dens
        if (strokeW > 0f) setStroke((strokeW * dens).toInt(), stroke)
    }

/** 文字色 60% 透明版（次级文字） */
private fun faded(color: Int): Int = (0x99 shl 24) or (color and 0x00FFFFFF)

/** 亮度档位：0 = 跟随系统，1~100 = 相对系统变暗（1 最暗） */
private fun pctLabel(p: Int): String = if (p <= 0) "跟随系统" else "$p%"

object SettingsSheet {
    fun show(
        activity: FragmentActivity,
        settings: Settings,
        onStyleChanged: () -> Unit,
        onLayoutChanged: () -> Unit,
        onBrightnessChanged: () -> Unit,
        onAutoOpen: () -> Unit,
    ) {
        val ctx = activity
        val dens = ctx.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * dens).toInt()

        var theme = THEMES.firstOrNull { it.bg == settings.bgColor } ?: THEMES[0]
        val subViews = ArrayList<TextView>()
        val seekViews = ArrayList<SeekBar>()
        val chips = ArrayList<TextView>()
        val dots = ArrayList<Pair<View, Settings.Theme>>()

        // 1) 容器与静态控件
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(20f), dp(22f), dp(28f))
        }
        val title = TextView(ctx).apply {
            text = "排版设置"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        }

        fun sectionLabel(text: String): TextView = TextView(ctx).apply {
            this.text = text
            textSize = 13f
            subViews.add(this)
        }

        fun labelRow(label: String, value: TextView): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(sectionLabel(label), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }

        fun spacer(h: Float): View = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(h))
        }

        val sizeValue = TextView(ctx).apply { textSize = 13f; subViews.add(this) }
        val sizeSeek = SeekBar(ctx).apply { max = 28; progress = settings.fontSize.toInt() - 12 }
        val lineValue = TextView(ctx).apply { textSize = 13f; subViews.add(this) }
        val lineSeek = SeekBar(ctx).apply { max = 16; progress = ((settings.lineHeight - 1.2f) * 10).toInt() }
        val dayValue = TextView(ctx).apply { textSize = 13f; subViews.add(this) }
        val daySeek = SeekBar(ctx).apply { max = 100; progress = settings.dayBrightnessPct.coerceIn(0, 100) }
        val nightValue = TextView(ctx).apply { textSize = 13f; subViews.add(this) }
        val nightSeek = SeekBar(ctx).apply { max = 100; progress = settings.nightBrightnessPct.coerceIn(0, 100) }
        val dimValue = TextView(ctx).apply { textSize = 13f; subViews.add(this) }
        val dimSeek = SeekBar(ctx).apply { max = 95; progress = settings.nightDimPct.coerceIn(0, 95) }

        val dotsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chipsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

        val sheet = BottomSheetDialog(ctx)

        // BottomSheet 是独立窗口，Activity 的亮度管不到它，这里同步一份
        fun applySheetBrightness() {
            val w = sheet.window ?: return
            val lp = w.attributes
            lp.screenBrightness = settings.windowBrightness(settings.brightnessPct())
            w.attributes = lp
        }

        val outlineBtn = TextView(ctx).apply {
            text = "自动阅读设置"
            textSize = 14f
            gravity = Gravity.CENTER
            // 必须先有初始背景：refreshAll 里会对 background 做 GradientDrawable 转换，
            // 缺失会导致点开设置面板时 ClassCastException 闪退
            background = pillBg(0x00000000, 0, 0f, 14f, dens)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44f),
            ).apply { topMargin = dp(22f) }
            setOnClickListener {
                sheet.dismiss()
                onAutoOpen()
            }
        }
        // 版本号：运行时从包信息读取，与 build.gradle 的 versionName 自动同步
        val verText = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "未知"
        } catch (_: Exception) {
            "未知"
        }
        val verView = TextView(ctx).apply {
            text = "版本 $verText"
            textSize = 11f
            gravity = Gravity.CENTER
            subViews.add(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14f) }
        }

        // 2) 刷新函数（引用以上全部已声明控件）
        fun styleChip(tv: TextView, selected: Boolean) {
            tv.background = if (selected) {
                pillBg(theme.text, 0, 0f, 16f, dens)
            } else {
                pillBg((0x14 shl 24) or (theme.text and 0x00FFFFFF), faded(theme.text), 1f, 16f, dens)
            }
            tv.setTextColor(if (selected) theme.bg else theme.text)
        }

        fun refreshAll() {
            panel.background = panelBg(theme.bg, dens)
            title.setTextColor(theme.text)
            // 面板内标签 / 数值与标题共用同一套文字亮度
            subViews.forEach { it.setTextColor(theme.text) }
            seekViews.forEach {
                it.progressTintList = ColorStateList.valueOf(theme.text)
                it.thumbTintList = ColorStateList.valueOf(theme.text)
            }
            chips.forEachIndexed { i, tv -> styleChip(tv, settings.pageMode == i) }
            dots.forEach { (v, t) ->
                (v.background as? GradientDrawable)?.setStroke(
                    dp(2f),
                    if (t.bg == settings.bgColor) theme.text else 0x33888888,
                )
            }
            outlineBtn.setTextColor(theme.text)
            (outlineBtn.background as? GradientDrawable)?.setStroke(dp(1f), faded(theme.text))
        }

        // 3) 填充主题色块（点击 lambda 引用 refreshAll，此时已声明）
        THEMES.forEach { t ->
            val dot = View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply {
                    setMargins(dp(9f), 0, dp(9f), 0)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(t.bg)
                    setStroke(dp(2f), 0x33888888)
                }
                setOnClickListener {
                    settings.bgColor = t.bg
                    settings.textColor = t.text
                    theme = THEMES.firstOrNull { it.bg == t.bg } ?: t
                    onStyleChanged()
                    applySheetBrightness() // 切到夜间/日间主题时，弹层亮度跟着换
                    refreshAll()
                }
            }
            dots.add(dot to t)
            dotsRow.addView(dot)
        }

        // 4) 填充翻页方式 chips
        listOf("仿真", "覆盖", "无动画", "滚动").forEachIndexed { i, label ->
            val chip = TextView(ctx).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(34f), 1f).apply {
                    setMargins(dp(4f), 0, dp(4f), 0)
                }
                setOnClickListener {
                    settings.pageMode = i
                    onStyleChanged()
                    refreshAll()
                }
            }
            chips.add(chip)
            chipsRow.addView(chip)
        }

        // 5) 滑条事件
        sizeSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.fontSize = (p + 12).toFloat()
            sizeValue.text = "${p + 12}sp"
            onLayoutChanged()
        })
        sizeValue.text = "${settings.fontSize.toInt()}sp"
        lineSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.lineHeight = 1.2f + p / 10f
            lineValue.text = "%.1fx".format(settings.lineHeight)
            onLayoutChanged()
        })
        lineValue.text = "%.1fx".format(settings.lineHeight)
        // 日间 / 夜间变暗：分开存，切主题自动换用对应那套；最左为跟随系统
        daySeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.dayBrightnessPct = p
            dayValue.text = pctLabel(p)
            applySheetBrightness()
            onBrightnessChanged()
        })
        dayValue.text = pctLabel(settings.dayBrightnessPct)
        nightSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.nightBrightnessPct = p
            nightValue.text = pctLabel(p)
            applySheetBrightness()
            onBrightnessChanged()
        })
        nightValue.text = pctLabel(settings.nightBrightnessPct)
        // 夜间变暗：叠加黑遮罩，背光压不下去的机型靠它继续变暗（只在暗色主题生效）
        dimSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.nightDimPct = p
            dimValue.text = "$p%"
            onBrightnessChanged()
        })
        dimValue.text = "${settings.nightDimPct}%"
        seekViews.add(sizeSeek)
        seekViews.add(lineSeek)
        seekViews.add(daySeek)
        seekViews.add(nightSeek)
        seekViews.add(dimSeek)

        // 6) 初始着色后组装
        refreshAll()
        panel.addView(title, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(6f) })
        panel.addView(spacer(10f))
        panel.addView(labelRow("字号", sizeValue))
        panel.addView(sizeSeek)
        panel.addView(spacer(14f))
        panel.addView(labelRow("行距", lineValue))
        panel.addView(lineSeek)
        panel.addView(spacer(16f))
        panel.addView(sectionLabel("亮度：0 跟随系统，其余为相对系统变暗"))
        panel.addView(spacer(8f))
        panel.addView(labelRow("日间变暗", dayValue))
        panel.addView(daySeek)
        panel.addView(spacer(10f))
        panel.addView(labelRow("夜间变暗", nightValue))
        panel.addView(nightSeek)
        panel.addView(spacer(10f))
        panel.addView(labelRow("夜间遮罩（额外压黑）", dimValue))
        panel.addView(dimSeek)
        panel.addView(spacer(18f))
        panel.addView(sectionLabel("主题"))
        panel.addView(spacer(8f))
        panel.addView(dotsRow)
        panel.addView(spacer(18f))
        panel.addView(sectionLabel("翻页方式"))
        panel.addView(spacer(8f))
        panel.addView(chipsRow)
        panel.addView(outlineBtn)
        panel.addView(verView)

        sheet.apply {
            setContentView(panel)
            show()
            applySheetBrightness()
        }
    }
}

object AutoSheet {
    fun show(
        activity: FragmentActivity,
        settings: Settings,
        onStart: (Boolean, Float, Long) -> Unit,
    ) {
        val ctx = activity
        val dens = ctx.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * dens).toInt()

        val theme = THEMES.firstOrNull { it.bg == settings.bgColor } ?: THEMES[0]

        fun spacer(h: Float): View = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(h))
        }

        val title = TextView(ctx).apply {
            text = "自动阅读"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text)
        }

        val scrollSwitch = SwitchMaterial(ctx).apply {
            text = "自动滚动模式（关闭则为自动翻页）"
            textSize = 14f
            setTextColor(theme.text)
            thumbTintList = ColorStateList.valueOf(theme.text)
            trackTintList = ColorStateList.valueOf((0x3F shl 24) or (theme.text and 0x00FFFFFF))
        }

        val intervalValue = TextView(ctx).apply { textSize = 13f; setTextColor(theme.text) }
        val intervalSeek = SeekBar(ctx).apply { max = 27; progress = (settings.autoInterval / 1000).toInt() - 3 }
        val speedValue = TextView(ctx).apply { textSize = 13f; setTextColor(theme.text) }
        val speedSeek = SeekBar(ctx).apply { max = 27; progress = ((settings.scrollSpeed - 0.3f) * 10).toInt() }

        fun label(txt: String): TextView = TextView(ctx).apply {
            this.text = txt; textSize = 13f; setTextColor(theme.text)
        }

        fun labelRow(l: TextView, v: TextView): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(l, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(v)
        }

        val startBtn = TextView(ctx).apply {
            text = "开始自动阅读"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(theme.bg)
            background = pillBg(theme.text, 0, 0f, 14f, dens)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46f),
            ).apply { topMargin = dp(24f) }
        }

        val sheet = BottomSheetDialog(ctx)
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(20f), dp(22f), dp(28f))
            background = panelBg(theme.bg, dens)
        }

        intervalSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            intervalValue.text = "${p + 3} 秒 / 页"
        })
        intervalValue.text = "${(settings.autoInterval / 1000).toInt()} 秒 / 页"
        speedSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            speedValue.text = "%.1fx".format(0.3f + p / 10f)
        })
        speedValue.text = "%.1fx".format(settings.scrollSpeed)
        listOf(intervalSeek, speedSeek).forEach {
            it.progressTintList = ColorStateList.valueOf(theme.text)
            it.thumbTintList = ColorStateList.valueOf(theme.text)
        }

        startBtn.setOnClickListener {
            val interval = (intervalSeek.progress + 3) * 1000L
            val speed = 0.3f + speedSeek.progress / 10f
            settings.autoInterval = interval
            settings.scrollSpeed = speed
            sheet.dismiss()
            onStart(scrollSwitch.isChecked, speed, interval)
        }

        panel.addView(title, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(6f) })
        panel.addView(spacer(12f))
        panel.addView(scrollSwitch)
        panel.addView(spacer(16f))
        panel.addView(labelRow(label("翻页间隔"), intervalValue))
        panel.addView(intervalSeek)
        panel.addView(spacer(14f))
        panel.addView(labelRow(label("滚动速度"), speedValue))
        panel.addView(speedSeek)
        panel.addView(startBtn)

        sheet.apply {
            setContentView(panel)
            show()
        }
    }
}

private fun simpleSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
        if (fromUser) onChange(progress)
    }
    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
}
