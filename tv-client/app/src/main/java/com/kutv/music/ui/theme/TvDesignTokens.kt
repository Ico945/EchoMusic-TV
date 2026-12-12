package com.kutv.music.ui.theme

/**
 * 设计 token：Apple 原生极简质感 · Acoustic Obsidian 视觉系统。
 * 纯 Kotlin 常量（无 Android/Compose 运行时依赖），可在 JVM 与设备测试中断言。
 */
object TvDesignTokens {

    // ---- 色彩（ARGB Long）----
    /** 基础背景：接近黑但不使用绝对纯黑（Acoustic Obsidian 深底） */
    const val BG_DEEP = 0xFF0A0B0FL
    /** 抬升面（卡片底） */
    const val BG_RAISED = 0xFF141822L
    /** 抬升面聚焦态 */
    const val BG_RAISED_FOCUSED = 0xFF202636L
    /** 玻璃高光面：半透明白（顶部导航等浮层） */
    const val GLASS_TOP = 0x24FFFFFFL
    const val GLASS_BOTTOM = 0x12FFFFFFL
    /** 全局品牌点缀色：声学珊瑚红 */
    const val ACCENT = 0xFFFF6B5BL
    /** 文字三级：主 / 次 / 环境 */
    const val TEXT_PRIMARY = 0xFFFFFFFFL
    const val TEXT_SECONDARY = 0xFFA3AAB8L
    const val TEXT_TERTIARY = 0xFF666E7DL
    /** 焦点环 */
    const val FOCUS_RING = 0xFFEBF2FAL
    /** 警告 / 错误 */
    const val WARN = 0xFFFF5252L

    // ---- 字号（1080p 等效 sp）----
    const val PAGE_TITLE_SP = 36f
    const val NAV_SP = 22f
    const val PRIMARY_LABEL_SP = 20f
    const val SECONDARY_LABEL_SP = 18f
    const val METADATA_SP = 16f

    // ---- 圆角（dp）----
    const val RADIUS_CARD_DP = 16f
    const val RADIUS_HERO_DP = 22f
    const val RADIUS_NAV_DP = 12f

    // ---- 间距（dp）----
    /** TV 安全区边距 */
    const val SAFE_MARGIN_DP = 48f
    const val TOP_NAV_HEIGHT_DP = 88f
    const val ROW_SPACING_DP = 24f
    const val COL_SPACING_DP = 16f

    // ---- 焦点动效（150-180ms 极速跟手）----
    const val FOCUS_SCALE = 1.06f
    const val FOCUS_SHADOW_DP = 12f
    const val FOCUS_TRANSITION_MS = 170L
    const val HERO_FOCUS_SCALE = 1.05f
    const val AMBIENT_TRANSITION_MS = 800
    const val GLASS_EDGE_DP = 1f
    const val FOCUS_EDGE_DP = 1.5f
    const val LIST_BOTTOM_DP = 132
    const val LIGHT_BASE = 0xFFC4BAAAL
    const val LIGHT_INK = 0xFF241F1AL

    // ---- 顶层导航（三个主栏目）----
    val TOP_NAV_ITEMS = listOf("推荐", "发现", "我的")

    // ---- 横幅/封面动态调色板（高光/主色/深底 三色渐变，确定性）----
    val HERO_PALETTES: List<List<Long>> = listOf(
        listOf(0xFFFF6B5BL, 0xFFE0485BL, 0xFF1A0F14L),
        listOf(0xFF4D8DFFL, 0xFF6A5BFFL, 0xFF0B1120L),
        listOf(0xFF31C4A0L, 0xFF2A7FE4L, 0xFF0A1A1EL),
        listOf(0xFFB388FFL, 0xFF5C6BC0L, 0xFF141020L),
        listOf(0xFFFF9A5CL, 0xFFFF5C8AL, 0xFF201218L),
        listOf(0xFF36D1DCL, 0xFF5B86E5L, 0xFF0A141EL),
    )

    /** 依据 seed（如 track id）确定性选择调色板 */
    fun paletteFor(seed: String): List<Long> {
        val hash = seed.hashCode()
        val absHash = if (hash == Int.MIN_VALUE) 0 else kotlin.math.abs(hash)
        return HERO_PALETTES[absHash % HERO_PALETTES.size]
    }
}
