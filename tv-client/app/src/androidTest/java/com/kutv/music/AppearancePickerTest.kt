package com.kutv.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.kutv.music.ui.AppearancePicker
import com.kutv.music.ui.theme.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppearancePickerTest {
    @get:Rule val ui = createComposeRule()

    @Test fun movingOnlyPreviewsAndConfirmPersistsWithoutLosingFocus() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val remote = UiDevice.getInstance(instrumentation)
        val prefs = instrumentation.targetContext.getSharedPreferences("native-appearance", 0)
        val mode = prefs.getString("mode", null)
        val font = prefs.getString("fontScale", null)
        try {
            prefs.edit().putString("mode", "DARK").putString("fontScale", "EXTRA_LARGE").apply()
            ui.setContent {
                LiquidGlassTheme {
                    Box(Modifier.padding(44.dp)) { AppearancePicker {} }
                }
            }
            val choices = Appearance.entries
            fun item(choice: Appearance) = ui.onNodeWithTag("theme-${choice.name}")
            item(choices.first()).performSemanticsAction(SemanticsActions.RequestFocus)
            for ((previous, choice) in choices.zipWithNext()) {
                remote.pressDPadRight()
                item(choice).assertIsDisplayed().assertIsFocused().assertIsNotSelected()
                item(previous).assertIsSelected()
                assertEquals(previous.name, prefs.getString("mode", null))
                remote.pressDPadCenter()
                item(choice).assertIsSelected().assertIsFocused()
                assertEquals(choice.name, prefs.getString("mode", null))
            }
        } finally {
            prefs.edit().putString("mode", mode).putString("fontScale", font).apply()
        }
    }
}
