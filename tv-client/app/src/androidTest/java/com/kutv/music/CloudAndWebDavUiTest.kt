package com.kutv.music

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudAndWebDavUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun libraryShowsKugouCloudAndCustomWebDavAndDialogsRestoreFocus() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.waitUntil(10_000) {
            ui.onAllNodesWithTag("top-nav-LIBRARY").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("top-nav-LIBRARY").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()

        ui.waitUntil(5_000) {
            ui.onAllNodesWithTag("library-entry-kugou-cloud").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithTag("library-entry-webdav").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("library-entry-kugou-cloud").assertIsDisplayed()
        ui.onNodeWithTag("library-entry-webdav").assertIsDisplayed()

        // Enter Custom WebDAV screen without KuGou login.
        ui.onNodeWithTag("library-entry-webdav").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()

        ui.waitUntil(5_000) {
            ui.onAllNodesWithTag("webdav-add-qr").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("自定义网盘 (WebDAV / SMB)").assertIsDisplayed()
        ui.onNodeWithTag("webdav-add-qr").assertIsDisplayed()
        ui.onNodeWithTag("webdav-add-manual").assertIsDisplayed()

        // Open QR pairing dialog and verify clean dismissal restores focus.
        ui.onNodeWithTag("webdav-add-qr").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("手机扫码添加网盘").assertIsDisplayed()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(3_000) {
            ui.onAllNodes(hasTestTag("webdav-add-qr") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("webdav-add-qr").assertIsFocused()

        // Open manual config dialog and dismiss via Back.
        ui.onNodeWithTag("webdav-add-manual").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("手动添加网盘 / NAS").assertIsDisplayed()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(3_000) {
            ui.onAllNodes(hasTestTag("webdav-add-manual") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("webdav-add-manual").assertIsFocused()

        // Back exits WebDAV screen and restores focus to the library entry card.
        remote.pressBack()
        ui.waitUntil(5_000) {
            ui.onAllNodesWithTag("library-entry-webdav").fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitUntil(3_000) {
            ui.onAllNodes(hasTestTag("library-entry-webdav") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("library-entry-webdav").assertIsFocused()
    }
}
