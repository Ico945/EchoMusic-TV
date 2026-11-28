package com.kutv.music.ui

import com.kutv.music.ui.theme.TvDesignTokens
import org.junit.Assert.assertEquals
import org.junit.Test

class TvDesignTokensUnitTest {

    @Test
    fun topNavigationContainsThreeDestinationsInProductOrder() {
        assertEquals(
            listOf("推荐", "发现", "我的"),
            TvDesignTokens.TOP_NAV_ITEMS,
        )
    }
}
