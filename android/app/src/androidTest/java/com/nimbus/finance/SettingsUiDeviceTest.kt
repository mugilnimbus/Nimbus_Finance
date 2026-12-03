package com.nimbus.finance

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Rule
import org.junit.Test

class SettingsUiDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun settingsUsesFocusedPagesAndKeepsAiInsideAdvanced() {
        compose.onNodeWithContentDescription("Open settings").performClick()

        compose.onNodeWithText("Personalisation").assertIsDisplayed()
        compose.onNodeWithText("Advanced options").assertIsDisplayed()
        compose.onAllNodesWithText("Finance AI assistant").assertCountEquals(0)
        compose.onAllNodesWithText("Invoice scanning").assertCountEquals(0)

        compose.onNodeWithText("Advanced options").performScrollTo()
        compose.onNode(
            hasClickAction() and hasAnyDescendant(hasText("Advanced options")),
            useUnmergedTree = true
        ).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithContentDescription("Back to Settings").assertExists()
        compose.onNodeWithText("Finance AI assistant").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        compose.onNodeWithText("Invoice scanning").assertExists()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithContentDescription("Back to Settings").performClick()
        compose.onNodeWithText("Data & protection").assertIsDisplayed()
    }
}
