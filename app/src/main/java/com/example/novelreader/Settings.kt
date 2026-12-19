package com.example.novelreader

import android.content.Context
import android.content.SharedPreferences

/** 阅读偏好设置，全部存本地 SharedPreferences */
class Settings(context: Context) {
    private val appCtx = context.applicationContext
    private val sp: SharedPreferences =
        appCtx.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)

    var fontSize: Float
        get() = sp.getFloat("font_size", 22f)
        set(value) = sp.edit().putFloat("font_size", value).apply()

    var lineHeight: Float
        get() = sp.getFloat("line_height", 1.7f)
        set(value) = sp.edit().putFloat("line_height", value).apply()

    var bgColor: Int
        // v2.5/2.6 曾把夜间底色存成纯黑 #000000；纯黑 + 近白文字在 OLED 高刷屏上滚动彩边明显，
        // v2.7 起回到深灰近黑 #1C1C1E 低对比，旧存档里的纯黑一并迁移过来
        get() {
            val c = sp.getInt("bg_color", 0xFFF7F4EC.toInt())
            return if (c == 0xFF000000.toInt()) 0xFF1C1C1E.toInt() else c
        }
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
     * 变暗档位：0 = 跟随系统；1~100 = 相对系统背光的比例。
     * 手动档最高只到系统的 95%（严格暗于跟随系统），最低约系统的 5%；
     * 只作用于本应用窗口，不改系统设置、不需要权限。
     */
    var dayBrightnessPct: Int
        get() = sp.getInt("day_brightness_pct", 0)
        set(value) = sp.edit().putInt("day_brightness_pct", value.coerceIn(0, 100)).apply()

    /** 夜间变暗档位：默认 30（系统的约 32%），1 最暗、100 最亮（仍略暗于系统） */
    var nightBrightnessPct: Int
        get() = sp.getInt("night_brightness_pct", 30)
        set(value) = sp.edit().putInt("night_brightness_pct", value.coerceIn(0, 100)).apply()

    /** 夜间额外变暗遮罩（%黑，0~95）：只在暗色主题叠加，背光压不下去时靠它继续变暗 */
    var nightDimPct: Int
        get() = sp.getInt("night_dim_pct", 45)
        set(value) = sp.edit().putInt("night_dim_pct", value.coerceIn(0, 95)).apply()

    /** 当前主题是否属于暗色（暗棕 / 夜间），决定用哪套亮度与状态栏图标颜色 */
    val isNight: Boolean
        get() = luminance(bgColor) < 0.45f

    /** 当前生效的变暗档位（0 = 跟随系统） */
    fun brightnessPct(): Int = if (isNight) nightBrightnessPct else dayBrightnessPct

    /** 系统当前背光档位（0~255），读不到时按 128（中值）兜底 */
    private fun systemBrightness(): Int = try {
        android.provider.Settings.System.getInt(
            appCtx.contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS,
            128,
        )
    } catch (_: Exception) { 128 }

    /**
     * 窗口背光：0 档跟随系统（-1）；手动档 = 系统亮度 ×（5%~95%），最低钳到 3%。
     * 因为乘了系数，手动档一定暗于跟随系统；系数再低也压不下去的部分交给遮罩。
     */
    fun windowBrightness(pct: Int): Float {
        if (pct <= 0) return -1f
        val base = systemBrightness() / 255f
        val factor = 0.05f + (pct - 1) / 99f * 0.90f
        return (base * factor).coerceIn(0.03f, 1f)
    }

    /**
     * 极暗遮罩 alpha：暗色主题下取 nightDimPct，最高 95% 黑。
     * 部分机型把窗口亮度钳在系统下限（背光根本压不下去），这层遮罩才是真正管用的变暗手段。
     */
    fun dimAlpha(): Float = if (isNight) nightDimPct / 100f else 0f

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
