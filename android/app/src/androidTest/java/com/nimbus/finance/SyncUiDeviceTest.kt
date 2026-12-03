package com.nimbus.finance

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

class SyncUiDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun restoredPhoneCanUploadDependencyOrderedSnapshot() {
        compose.onNodeWithContentDescription("Open settings").performClick()
        compose.onNodeWithText("Sync & backup").performScrollTo()
        compose.onNode(
            hasClickAction() and hasAnyDescendant(hasText("Sync & backup")),
            useUnmergedTree = true
        ).performClick()
        compose.onNodeWithText("Sync now").performClick()

        compose.waitUntil(timeoutMillis = 60_000) {
            compose.onAllNodesWithText("Up to date").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Up to date").assertIsDisplayed()
    }
}
