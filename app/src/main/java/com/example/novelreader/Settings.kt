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
     * 日间亮度：-1 = 跟随系统亮度，0.1~1.0 = 应用内窗口亮度。
     * 只作用于本应用的窗口，不改系统设置、不需要任何权限。
     */
    var dayBrightness: Float
        get() = sp.getFloat("day_brightness", -1f)
        set(value) = sp.edit().putFloat("day_brightness", value).apply()

    /** 夜间亮度：默认 0.35，解决夜间主题仍然刺眼的问题 */
    var nightBrightness: Float
        get() = sp.getFloat("night_brightness", 0.35f)
        set(value) = sp.edit().putFloat("night_brightness", value).apply()

    /** 当前主题是否属于暗色（暗棕 / 夜间），决定用哪套亮度与状态栏图标颜色 */
    val isNight: Boolean
        get() = luminance(bgColor) < 0.45f

    /** 当前生效的窗口亮度：-1 表示跟随系统 */
    fun brightness(): Float = if (isNight) nightBrightness else dayBrightness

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
