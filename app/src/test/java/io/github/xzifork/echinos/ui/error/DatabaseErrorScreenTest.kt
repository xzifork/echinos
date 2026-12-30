package io.github.xzifork.echinos.ui.error

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.data.update.UpdateFailure
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.testutil.appRelease
import io.github.xzifork.echinos.testutil.updateActions
import io.github.xzifork.echinos.ui.components.AppButtonTestTags
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.update.UpdateTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The one database-error screen: its title and first line for every cause, its one line on what to do (the database
 * can't be used; the safety copy needs space; another safety-copy failure with its code), "Close app" only after a failed
 * safety copy, and the update in each of its states.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class DatabaseErrorScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private val calls = mutableListOf<String>()
    private var update by mutableStateOf<UpdateState?>(UpdateState())
    private var canInstall by mutableStateOf(true)
    private val release = appRelease("0.5.0")

    private fun setScreen(failure: DatabaseBackupFailure?) {
        composeRule.setContent {
            EchinosTheme {
                DatabaseErrorScreen(
                    updateActions = updateActions(
                        onCheck = { calls += "check" },
                        onUpdate = { calls += "update" },
                        onCancelDownload = { calls += "cancel" },
                        onInstall = { calls += "install" },
                    ),
                    failure = failure,
                    onClose = { calls += "close" },
                    update = update,
                    canInstall = canInstall,
                )
            }
        }
    }

    /** [state]'s line, and its button, whose tap does [call]; no button when [button] is null, one that is off without a [call]. */
    private fun assertStep(state: UpdateState?, line: String, button: String? = null, call: String? = null) {
        update = state
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP).assertTextEquals(line)
        if (button == null) {
            composeRule.onAllNodesWithTag(UpdateTestTags.BUTTON).assertCountEquals(0)
            return
        }
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertTextEquals(button).assertIsDisplayed()
        if (call == null) {
            composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertIsNotEnabled()
        } else {
            calls.clear()
            composeRule.onNodeWithTag(UpdateTestTags.BUTTON).performClick()
            composeRule.waitForIdle()
            assertEquals(listOf(call), calls)
        }
    }

    private fun failed(reason: UpdateFailure) = UpdateState(UpdateStatus.Failed(release, reason))

    private fun assertTitleAndFirstLine() {
        composeRule.onNodeWithText("Receipts can't be opened").assertIsDisplayed()
        composeRule.onNodeWithText("Don't uninstall the app. That deletes all receipts.").assertIsDisplayed()
        // No reassurance line.
        composeRule.onAllNodesWithText("safe", substring = true).assertCountEquals(0)
    }

    @Test
    fun theDatabaseCantBeUsed_offersTheUpdate_inEachOfItsStates() {
        setScreen(failure = null)
        assertTitleAndFirstLine()
        val notChecked = "Update the app. If that doesn't help, report code db-unusable."
        // The debug app.
        assertStep(null, notChecked)
        assertStep(UpdateState(), notChecked, "Check for updates", "check")
        assertStep(UpdateState(isChecking = true), notChecked, "Checking for updates…")
        assertStep(UpdateState(isNewest = true), "You have the newest version. Report code db-unusable.")
        val found = "Version 0.5.0 (33.0\u00A0MB) may fix it. If it doesn't, report code db-unusable."
        assertStep(UpdateState(UpdateStatus.Available(release)), found, "Update", "update")
        // The screen checks by itself, and "Update" asks GitHub, too.
        assertStep(UpdateState(UpdateStatus.Available(release), isChecking = true), found, "Update", "update")
        assertStep(UpdateState(UpdateStatus.Downloading(release)), "Downloading update", "Cancel", "cancel")
        assertStep(
            UpdateState(UpdateStatus.Downloading(release, 12_000_000)),
            "Downloading update: 12.0\u00A0MB of 33.0\u00A0MB", "Cancel", "cancel",
        )
        assertStep(
            UpdateState(UpdateStatus.Downloading(release, 12_000_000, isWaitingForInternet = true)),
            "Waiting for internet: 12.0\u00A0MB of 33.0\u00A0MB", "Cancel", "cancel",
        )
        assertStep(UpdateState(UpdateStatus.Ready(release)), "Version 0.5.0 is ready to install.", "Install", "install")
        assertStep(UpdateState(UpdateStatus.Ready(release), isChecking = true), "Version 0.5.0 is ready to install.", "Install")
        composeRule.onNodeWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertExists()
        assertStep(UpdateState(UpdateStatus.NotUpdated(release)), "Not updated.", "Install", "install")
        composeRule.onNodeWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertDoesNotExist()
        assertStep(
            failed(UpdateFailure.NoInternet),
            "Couldn't download the update. Check the internet connection, then try again.", "Try again", "update",
        )
        assertStep(failed(UpdateFailure.Service), "Couldn't download the update. Try again later.", "Try again", "update")
        assertStep(
            failed(UpdateFailure.WrongFile),
            "Couldn't download the update. Try again later. If it keeps happening, report code update-file.",
            "Try again", "update",
        )
        assertStep(
            failed(UpdateFailure.NoSpace(39_500_000)),
            "Not enough space. Free 40\u00A0MB, then try again.", "Try again", "update",
        )
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.CLOSE).assertCountEquals(0)
    }

    @Test
    fun anotherSafetyCopyFailure_offersTheUpdateOnlyOnceFound_andCloseAppStays() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO))
        val code = "Close and reopen the app. If it keeps happening, report code copy-io."
        assertStep(UpdateState(), code)
        assertStep(UpdateState(isChecking = true), code)
        assertStep(UpdateState(isNewest = true), code)
        val states = listOf(
            Triple(UpdateState(UpdateStatus.Available(release)), "Update", "update") to
                "Close and reopen the app. If that doesn't help, update to 0.5.0 (33.0\u00A0MB).",
            Triple(UpdateState(UpdateStatus.Downloading(release)), "Cancel", "cancel") to "Downloading update",
            Triple(UpdateState(UpdateStatus.Ready(release)), "Install", "install") to "Version 0.5.0 is ready to install.",
            Triple(failed(UpdateFailure.Service), "Try again", "update") to "Couldn't download the update. Try again later.",
        )
        states.forEach { (state, line) ->
            assertStep(state.first, line, state.second, state.third)
            val update = composeRule.onNodeWithTag(UpdateTestTags.BUTTON).getUnclippedBoundsInRoot()
            val close = composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$update $close", update.right < close.left)
        }
    }

    @Test
    fun missingSpace_offersNoUpdate() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000))
        assertStep(UpdateState(UpdateStatus.Available(release)), "Free 15\u00A0MB, then close and reopen the app.")
    }

    /** A tap meant for "Cancel" never presses the "Install" that takes its place. */
    @Test
    fun aTapRightAfterTheButtonChanged_doesNothing() {
        setScreen(failure = null)
        update = UpdateState(UpdateStatus.Downloading(release))
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { update = UpdateState(UpdateStatus.Ready(release)) }
        composeRule.waitForIdle()
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertTextEquals("Install").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(listOf("install"), calls)
    }

    @Test
    fun installIsOff_whileSomethingRuns() {
        canInstall = false
        setScreen(failure = null)
        assertStep(UpdateState(UpdateStatus.Ready(release)), "Version 0.5.0 is ready to install.", "Install")
        assertStep(UpdateState(UpdateStatus.Available(release)), "Version 0.5.0 (33.0\u00A0MB) may fix it. If it doesn't, report code db-unusable.", "Update", "update")
    }

    @Test
    fun aSafetyCopyWithoutEnoughSpace_saysHowMuchToFree_roundedUp_andNoCode() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000))
        assertTitleAndFirstLine()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Free 15\u00A0MB, then close and reopen the app.")
        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).assertIsDisplayed()
    }

    @Test
    fun anyOtherSafetyCopyFailure_showsTheCode_andNoStorageAdvice() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO))
        assertTitleAndFirstLine()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Close and reopen the app. If it keeps happening, report code copy-io.")
    }

    @Test
    fun closeButton_callsBack() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_HASH))
        // The button stays fixed at the bottom, outside the scrolling content.
        composeRule.onNodeWithText(string(R.string.database_error_close)).assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("close"), calls)
    }
}
