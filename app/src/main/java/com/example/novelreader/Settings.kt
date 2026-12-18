package com.example.novelreader

import android.content.Context
import android.content.SharedPreferences

/** 阅读偏好设置，全部存本地 SharedPreferences */
class Settings(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)

    var fontSize: Float
        get() = sp.getFloat("font_size", 22f)
        set(value) = sp.edit().putFloat("font_size", value).apply()

    var lineHeight: Float
        get() = sp.getFloat("line_height", 1.7f)
        set(value) = sp.edit().putFloat("line_height", value).apply()

    var bgColor: Int
        get() = sp.getInt("bg_color", 0xFFF7F4EC.toInt())
        set(value) = sp.edit().putInt("bg_color", value).apply()

    var textColor: Int
        get() = sp.getInt("text_color", 0xFF333333.toInt())
        set(value) = sp.edit().putInt("text_color", value).apply()

    var pageMode: Int
        get() = sp.getInt("page_mode", 0)
        set(value) = sp.edit().putInt("page_mode", value).apply()

    /** 自动翻页间隔（毫秒） */
    var autoInterval: Long
        get() = sp.getLong("auto_interval", 5000L)
        set(value) = sp.edit().putLong("auto_interval", value).apply()

    /** 自动滚动速度（像素/帧） */
    var scrollSpeed: Float
        get() = sp.getFloat("scroll_speed", 1.2f)
        set(value) = sp.edit().putFloat("scroll_speed", value).apply()

    /**
     * 亮度档位：0 = 跟随系统，1~100 = 应用内亮度（1 最暗）。
     * 只作用于本应用的窗口，不改系统设置、不需要任何权限。
     */
    var dayBrightnessPct: Int
        get() = sp.getInt("day_brightness_pct", 0)
        set(value) = sp.edit().putInt("day_brightness_pct", value.coerceIn(0, 100)).apply()

    /** 夜间亮度档位：默认 25（旧版固定 35 仍偏亮），可一路调到 1 */
    var nightBrightnessPct: Int
        get() = sp.getInt("night_brightness_pct", 25)
        set(value) = sp.edit().putInt("night_brightness_pct", value.coerceIn(0, 100)).apply()

    /** 当前主题是否属于暗色（暗棕 / 夜间），决定用哪套亮度与状态栏图标颜色 */
    val isNight: Boolean
        get() = luminance(bgColor) < 0.45f

    /** 当前生效的亮度档位（0 = 跟随系统） */
    fun brightnessPct(): Int = if (isNight) nightBrightnessPct else dayBrightnessPct

    /** 窗口背光：0 档跟随系统（-1），1~100 档映射到 5%~100% */
    fun windowBrightness(pct: Int): Float =
        if (pct <= 0) -1f else 0.05f + 0.95f * (pct - 1) / 99f

    /**
     * 额外变暗遮罩：30 档以下逐级叠加，最低档叠加 60% 黑。
     * 部分机型把窗口亮度钳在系统下限（压不到 5%），这层遮罩保证「调到最低是真的黑」。
     */
    fun dimAlpha(pct: Int): Float =
        if (pct in 1..30) (30 - pct) / 29f * 0.6f else 0f

    companion object {
        // 7 套背景：名称 + 背景色 + 文字色（含夜间）
        val THEMES = listOf(
            Theme("米白", 0xFFF7F4EC.toInt(), 0xFF333333.toInt()),
            Theme("纯白", 0xFFFFFFFF.toInt(), 0xFF222222.toInt()),
            Theme("护眼", 0xFFE3F1DF.toInt(), 0xFF2C3B2A.toInt()),
            Theme("米黄", 0xFFFFF4D6.toInt(), 0xFF4A3B1F.toInt()),
            Theme("浅灰", 0xFFEEEEEE.toInt(), 0xFF333333.toInt()),
            Theme("暗棕", 0xFF4A3F35.toInt(), 0xFFE8DCC8.toInt()),
            Theme("夜间", 0xFF1C1C1E.toInt(), 0xFFC8C8CC.toInt()),
        )

        /** 颜色感知亮度 0..1，用于判断主题明暗（0.45 以下算暗色） */
        fun luminance(color: Int): Float {
            val r = (color shr 16 and 0xFF) / 255f
            val g = (color shr 8 and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            return 0.299f * r + 0.587f * g + 0.114f * b
        }
    }

    data class Theme(val name: String, val bg: Int, val text: Int)
}
