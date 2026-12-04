package com.kutv.music.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 8pt / 4pt 语义化间距体系（Compose 侧统一消费，消除零碎魔法数字）。
 */
object TvSpace {
    val XXS = 4.dp
    val XS = 8.dp
    val SM = 12.dp
    val MD = 16.dp
    val LG = 20.dp
    val XL = 24.dp
    val XXL = 32.dp
    val PageHorizontal = 36.dp
    val SectionGap = 24.dp
}

/**
 * 统一圆角体系。
 */
object TvRadius {
    val XS = 8.dp
    val SM = 10.dp
    val MD = 14.dp
    val LG = 18.dp
    val XL = 22.dp
    val Dialog = 24.dp
}

/**
 * 针对 Android TV 3 米观看距离标定的排版阶梯。
 * 规范：所有含中文的文案/标签最小为 Body (14.sp)；
 * NumericMeta (13.sp) 仅限纯数字（时长、时间戳、序号）并配合等宽数字。
 */
object TvType {
    val HeroTitle = 28.sp
    val HeroTitleLine = 34.sp

    val PageTitle = 24.sp
    val PageTitleLine = 30.sp

    val SectionTitle = 19.sp
    val SectionTitleLine = 24.sp

    val Title = 16.sp
    val TitleLine = 21.sp

    val Body = 14.sp
    val BodyLine = 19.sp

    /** 仅限纯数字（时长、时间戳、序号） */
    val NumericMeta = 13.sp
    val NumericMetaLine = 17.sp

    val TabularStyle = TextStyle(fontFeatureSettings = "tnum")
}

/**
 * 电视端动效时长规范（150–180ms 极速焦点响应，零卡顿）。
 */
object TvMotion {
    const val FocusMs = 170
    const val StateFadeMs = 180
    const val LyricMs = 240
    const val AmbientMs = 800
    const val BannerMs = 2600L
}
