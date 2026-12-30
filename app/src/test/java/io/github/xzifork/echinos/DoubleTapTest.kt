package io.github.xzifork.echinos

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.awaitTheList
import io.github.xzifork.echinos.testutil.saveScan
import io.github.xzifork.echinos.testutil.tapOutsideTheLatestDialog
import io.github.xzifork.echinos.ui.detail.ReceiptDetailTestTags
import io.github.xzifork.echinos.ui.home.HomeTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What you see is what you tap, for double taps in the real app: the second tap of the double tap that opened a dialog
 * neither closes it nor presses one of its buttons, and a deliberate tap a moment later works as usual. Screens
 * themselves have no such pause.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class DoubleTapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as EchinosApp).container

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size
    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }
    private fun trashCount() = runBlocking { container.receiptRepository.observeTrash().first() }.size

    /** Saves a receipt and opens its screen from the list; returns where its "Move to trash" lies. */
    private fun openAReceipt(): Offset {
        composeRule.awaitTheList()
        runBlocking { container.saveScan() }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        return composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).fetchSemanticsNode().boundsInRoot.center
    }

    /** With the clock paused: the first tap of a double tap on "Move to trash", and the frames until its question. */
    private fun tapMoveToTrash_untilTheQuestionShows(point: Offset) {
        composeRule.mainClock.autoAdvance = false
        composeRule.onRoot().performTouchInput { click(point) }
        var n = 0
        while (count(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG) == 0) {
            // Well within the guard (350 ms): the second tap of a quick double tap comes about 160 ms after the first.
            check(n < 10) { "The question did not show within 10 frames" }
            frames(1)
            n++
        }
    }

    /** Lets everything settle with the clock running again, including writes on the database's threads. */
    private fun settle() {
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    @Test
    fun aDoubleTapOnMoveToTrash_opensTheQuestion_whichTheSecondTapLeavesOpen() {
        val point = openAReceipt()

        tapMoveToTrash_untilTheQuestionShows(point)
        // The second tap lands outside the question (below it, where "Move to trash" is).
        composeRule.tapOutsideTheLatestDialog()
        frames(3)
        settle()

        assertEquals(1, count(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG))
        assertEquals(0, trashCount())
    }

    @Test
    fun aTapOnTheQuestionsMoveToTrashRightAfterItOpened_doesNothing_andOneAMomentLaterMovesTheReceipt() {
        val point = openAReceipt()

        tapMoveToTrash_untilTheQuestionShows(point)
        // As if the question's button lay under the finger of the double tap.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performTouchInput { click() }
        frames(3)
        assertEquals(1, count(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG))
        assertEquals(0, trashCount())

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performTouchInput { click() }
        settle()

        assertEquals(1, trashCount())
        composeRule.awaitTheList()
        assertEquals(0, count(ReceiptDetailTestTags.SCREEN))
    }
}
