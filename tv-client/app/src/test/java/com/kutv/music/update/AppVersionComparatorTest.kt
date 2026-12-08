package com.kutv.music.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionComparatorTest {
    @Test
    fun `compares multi-digit native pre-release numbers numerically`() {
        assertTrue(AppVersionComparator.isNewer("v0.5.0-native.10", "0.5.0-native.9"))
        assertTrue(AppVersionComparator.isNewer("v0.5.0-native.11", "0.5.0-native.10"))
        assertFalse(AppVersionComparator.isNewer("v0.5.0-native.10", "0.5.0-native.10"))
        assertFalse(AppVersionComparator.isNewer("v0.5.0-native.9", "0.5.0-native.10"))
    }

    @Test
    fun `strips v prefix and debug suffix before comparing`() {
        assertEquals("0.5.0-native.10", AppVersionComparator.normalize(" v0.5.0-native.10-debug "))
        assertFalse(AppVersionComparator.isNewer("v0.5.0-native.10", "0.5.0-native.10-debug"))
        assertTrue(AppVersionComparator.isNewer("v0.5.0-native.11", "0.5.0-native.10-debug"))
    }

    @Test
    fun `stable release outranks pre-release and higher core versions outrank stable`() {
        assertTrue(AppVersionComparator.isNewer("v0.5.0", "0.5.0-native.10"))
        assertTrue(AppVersionComparator.isNewer("v0.6.0-native.1", "0.5.0"))
        assertTrue(AppVersionComparator.isNewer("v1.0.0", "0.99.99"))
    }
}
