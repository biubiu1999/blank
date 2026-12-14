package com.example.novelreader

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.novelreader.Settings.Companion.THEMES

/** 排版设置面板：字号 / 行距 / 背景色 / 翻页方式 */
object SettingsSheet {
    fun show(
        activity: FragmentActivity,
        settings: Settings,
        onStyleChanged: () -> Unit,
        onLayoutChanged: () -> Unit,
        onAutoOpen: () -> Unit,
    ) {
        val ctx = activity
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 48)
        }

        fun sectionTitle(text: String) = TextView(ctx).apply {
            this.text = text
            textSize = 14f
            setTextColor(Color.parseColor("#666666"))
            setPadding(0, 24, 0, 8)
        }

        // 字号
        root.addView(sectionTitle("字号"))
        val sizeLabel = TextView(ctx).apply { textSize = 14f; gravity = Gravity.END }
        val sizeSeek = SeekBar(ctx).apply { max = 30; progress = settings.fontSize.toInt() }
        sizeSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.fontSize = p.coerceAtLeast(12).toFloat()
            sizeLabel.text = "${settings.fontSize.toInt()}sp"
            onLayoutChanged()
        })
        sizeLabel.text = "${settings.fontSize.toInt()}sp"
        root.addView(sizeSeek)
        root.addView(sizeLabel)

        // 行距
        root.addView(sectionTitle("行距"))
        val lineSeek = SeekBar(ctx).apply { max = 25; progress = ((settings.lineHeight - 1.2f) * 10).toInt() }
        lineSeek.setOnSeekBarChangeListener(simpleSeek { p ->
            settings.lineHeight = 1.2f + p / 10f
            onLayoutChanged()
        })
        root.addView(lineSeek)

        // 背景色
        root.addView(sectionTitle("背景色 / 主题"))
        val colorsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        THEMES.forEach { t ->
            Button(ctx).apply {
                text = t.name
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(2, 0, 2, 0)
                }
                setOnClickListener {
                    settings.bgColor = t.bg
                    settings.textColor = t.text
                    onStyleChanged()
                }
                colorsRow.addView(this)
            }
        }
        root.addView(colorsRow)

        // 翻页方式
        root.addView(sectionTitle("翻页方式"))
        val modes = arrayOf("仿真", "覆盖", "无动画", "滚动")
        val modeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        modes.forEachIndexed { i, label ->
            Button(ctx).apply {
                text = label
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    settings.pageMode = i
                    onStyleChanged()
                }
                modeRow.addView(this)
            }
        }
        root.addView(modeRow)

        val sheet = BottomSheetDialog(ctx)
        val autoBtn = Button(ctx).apply {
            text = "自动阅读设置"
            setOnClickListener { sheet.dismiss(); onAutoOpen() }
        }
        root.addView(autoBtn)

        sheet.apply {
            setContentView(root)
            show()
        }
    }
}

/** 自动阅读面板：翻页间隔 / 滚动速度 / 方式 */
object AutoSheet {
    fun show(
        activity: FragmentActivity,
        settings: Settings,
        onStart: (Boolean, Float, Long) -> Unit,
    ) {
        val ctx = activity
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 48)
        }

        fun label(text: String) = TextView(ctx).apply {
            this.text = text; textSize = 14f; setTextColor(Color.parseColor("#666666")); setPadding(0, 20, 0, 8)
        }

        val scrollSwitch = android.widget.CheckBox(ctx).apply {
            text = "使用自动滚动（不勾则为自动翻页）"
            isChecked = false
            textSize = 14f
        }
        root.addView(scrollSwitch)

        root.addView(label("翻页间隔（秒）"))
        val intervalSeek = SeekBar(ctx).apply { max = 29; progress = (settings.autoInterval / 1000).toInt() - 3 }
        val intervalLabel = TextView(ctx).apply { textSize = 13f }
        fun updateIntervalLabel() {
            intervalLabel.text = "${(intervalSeek.progress + 3)} 秒 / 页"
        }
        intervalSeek.setOnSeekBarChangeListener(simpleSeek { updateIntervalLabel() })
        updateIntervalLabel()
        root.addView(intervalSeek)
        root.addView(intervalLabel)

        root.addView(label("滚动速度"))
        val speedSeek = SeekBar(ctx).apply { max = 40; progress = (settings.scrollSpeed * 10).toInt() }
        val speedLabel = TextView(ctx).apply { textSize = 13f }
        fun updateSpeedLabel() {
            speedLabel.text = "速度 ${(speedSeek.progress / 10f + 0.3f)}"
        }
        speedSeek.setOnSeekBarChangeListener(simpleSeek { updateSpeedLabel() })
        updateSpeedLabel()
        root.addView(speedSeek)
        root.addView(speedLabel)

        val sheet = BottomSheetDialog(ctx)
        val startBtn = Button(ctx).apply {
            text = "开始自动阅读"
            setOnClickListener {
                val scrollMode = scrollSwitch.isChecked
                val interval = (intervalSeek.progress + 3) * 1000L
                val speed = speedSeek.progress / 10f + 0.3f
                settings.autoInterval = interval
                settings.scrollSpeed = speed
                sheet.dismiss()
                onStart(scrollMode, speed, interval)
            }
        }
        root.addView(startBtn)

        sheet.apply {
            setContentView(root)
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
