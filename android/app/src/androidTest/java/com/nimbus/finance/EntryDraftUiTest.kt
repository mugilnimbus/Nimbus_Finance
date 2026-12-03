package com.nimbus.finance

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.FriendGroup
import com.nimbus.finance.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Synthetic forms only. Run on a disposable emulator, never the owner's Finance installation. */
class EntryDraftUiTest {
    @get:Rule val compose = createComposeRule()
    private val store = EntryDraftStore()
    private var visible by mutableStateOf(true)

    private fun transaction(existing: Transaction? = null, onSave: (TransactionDraft) -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalEntryDraftStore provides store) {
                MaterialTheme {
                    if (visible) TransactionEditorSheet("EUR", emptyList(), expenseSets = emptyList(), accounts = emptyList(),
                        existing = existing, onDismiss = { visible = false }, onSave = { onSave(it); visible = false })
                }
            }
        }
    }

    private fun reopen() { compose.runOnIdle { visible = true }; compose.waitForIdle() }

    @Test fun explicitClosePreservesTypedInputAndSaveStartsFresh() {
        var saved: TransactionDraft? = null
        transaction(onSave = { saved = it })
        compose.onNodeWithText("Income").performClick()
        compose.onNodeWithText("Amount").performTextInput("42.50")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        reopen()
        compose.onNodeWithText("Amount").assertTextContains("42.50")
        compose.onNodeWithText("Save transaction").performClick()
        compose.runOnIdle { assertEquals(4250L, saved?.amountMinor); assertEquals(TransactionType.INCOME, saved?.type) }
        reopen()
        compose.onNodeWithText("Amount").assertTextContains("")
        compose.onNodeWithText("Save transaction").assertIsNotEnabled()
    }

    @Test fun outsideTapBackAndDownwardSwipeCannotDiscardForm() {
        transaction()
        compose.onNodeWithText("Amount").performTextInput("17.25")
        Espresso.closeSoftKeyboard()
        compose.onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(10f, height * .045f)) }
        Espresso.pressBack()
        compose.onAllNodes(isRoot()).onLast().performTouchInput {
            swipe(Offset(width / 2f, height * .15f), Offset(width / 2f, height * .95f), 400)
        }
        compose.onNodeWithText("New transaction").assertIsDisplayed()
        compose.onNodeWithText("Amount").assertTextContains("17.25")
    }

    @Test fun clearAllRequiresConfirmationAndClearsReopenedDraft() {
        transaction()
        compose.onNodeWithText("Amount").performTextInput("81.2")
        compose.onNodeWithText("Clear all").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Amount").assertTextContains("81.2")
        compose.onNodeWithText("Clear all").performClick()
        compose.onAllNodesWithText("Clear all").onLast().performClick()
        compose.onNodeWithText("Save transaction").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        reopen()
        compose.onNodeWithText("Save transaction").assertIsNotEnabled()
    }

    @Test fun editResetRestoresSavedValuesInsteadOfChangingLedger() {
        val existing = Transaction("edit-1", 4250L, TransactionType.EXPENSE, "Other", "bank", 20000)
        transaction(existing)
        compose.onNodeWithText("Amount").performTextReplacement("99")
        compose.onNodeWithText("Reset").performClick()
        compose.onAllNodesWithText("Reset").onLast().performClick()
        compose.onNodeWithText("Amount").assertTextContains("42.5")
        assertEquals(4250L, existing.amountMinor)
    }

    @Test fun transferDialogRetainsRawAmountOnClose() {
        compose.setContent {
            CompositionLocalProvider(LocalEntryDraftStore provides store) {
                MaterialTheme {
                    if (visible) TransferDialog(emptyList(), onDismiss = { visible = false }, onSave = { _, _, _, _, _ -> })
                }
            }
        }
        compose.onNodeWithText("Amount").performTextInput("12.")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        reopen()
        compose.onNodeWithText("Amount").assertTextContains("12.")
    }

    @Test fun sharedGroupsKeepSeparateDrafts() {
        var group by mutableStateOf(FriendGroup("g1", "Trip", listOf("You", "Alex")))
        compose.setContent {
            CompositionLocalProvider(LocalEntryDraftStore provides store) {
                MaterialTheme {
                    if (visible) SharedEntryEditorSheet(group, emptyList(), onDismiss = { visible = false }, onSave = {})
                }
            }
        }
        compose.onNodeWithText("What was it?").performTextInput("Dinner in group one")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        compose.runOnIdle { group = FriendGroup("g2", "Other trip", listOf("You", "Sam")) }
        reopen()
        compose.onNodeWithText("What was it?").performTextInput("Lunch in group two")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        compose.runOnIdle { group = FriendGroup("g1", "Trip", listOf("You", "Alex")) }
        reopen()
        compose.onNodeWithText("What was it?").assertTextContains("Dinner in group one")
    }

    @Test fun loanRetainsCounterpartyAndRawPrincipal() {
        compose.setContent {
            CompositionLocalProvider(LocalEntryDraftStore provides store) {
                MaterialTheme {
                    if (visible) LoanEditorSheet("EUR", emptyList(), onDismiss = { visible = false }, onSave = {})
                }
            }
        }
        compose.onNodeWithText("Friend, lender, or bank").performScrollTo().performTextInput("My lender")
        compose.onNodeWithText("Principal amount").performScrollTo().performTextInput("1200.")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        reopen()
        compose.onNodeWithText("Friend, lender, or bank").assertTextContains("My lender")
        compose.onNodeWithText("Principal amount").assertTextContains("1200.")
    }

    @Test fun scheduleRetainsNameAndAmount() {
        compose.setContent {
            CompositionLocalProvider(LocalEntryDraftStore provides store) {
                MaterialTheme {
                    if (visible) ScheduledPaymentEditorSheet("EUR", emptyList(), emptyList(), onDismiss = { visible = false }, onSave = {})
                }
            }
        }
        compose.onNodeWithText("Subscription or payment name").performTextInput("Internet")
        compose.onNodeWithText("Expected amount").performTextInput("28.50")
        compose.onNodeWithContentDescription("Close and keep draft").performClick()
        reopen()
        compose.onNodeWithText("Subscription or payment name").assertTextContains("Internet")
        compose.onNodeWithText("Expected amount").assertTextContains("28.50")
    }

    @Test fun headerAndSaveStayReachableWhileTyping() {
        transaction()
        compose.onNodeWithText("Amount").performClick().performTextInput("9.99")
        compose.onNodeWithText("Clear all").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close and keep draft").assertIsDisplayed()
        compose.onNodeWithText("Save transaction").assertIsDisplayed()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        checkNotNull(bitmap)
        File(instrumentation.targetContext.getExternalFilesDir(null), "entry-draft-keyboard.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
}
