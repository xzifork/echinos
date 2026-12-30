package io.github.xzifork.echinos.ui.update

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.update.AppRelease
import io.github.xzifork.echinos.data.update.UpdateFailure
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.testutil.ScreenshotSamples
import io.github.xzifork.echinos.testutil.appRelease
import io.github.xzifork.echinos.testutil.homeActions
import io.github.xzifork.echinos.testutil.updateActions
import io.github.xzifork.echinos.ui.components.ListCardTestTags
import io.github.xzifork.echinos.ui.home.HomeScreen
import io.github.xzifork.echinos.ui.home.HomeTestTags
import io.github.xzifork.echinos.ui.home.HomeUiState
import io.github.xzifork.echinos.ui.home.Search
import io.github.xzifork.echinos.ui.home.receiptListItems
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The update on the list: its card, the dot and the last entry of the ⋮ menu, in every state. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class UpdateCardTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val release: AppRelease = appRelease("0.5.0")
    private val available = UpdateState(UpdateStatus.Available(release), showsCard = true, isUnseen = true)
    private var update by mutableStateOf(available)
    private var home by mutableStateOf(
        HomeUiState(listItems = receiptListItems(ScreenshotSamples.homeRows, emptyList(), ZoneId.of("UTC"))),
    )
    private var search by mutableStateOf<Search?>(null)
    private var canInstall by mutableStateOf(true)

    private fun show() = composeRule.setContent {
        EchinosTheme {
            HomeScreen(
                state = home,
                actions = homeActions(
                    onReceiptClick = { calls += "receipt" },
                    update = updateActions(
                        onCheck = { calls += "check" },
                        onUpdate = { calls += "update" },
                        onCancelDownload = { calls += "cancel" },
                        onInstall = { calls += "install" },
                        onCloseCard = { calls += "close" },
                        onMenuOpened = { calls += "menu" },
                    ),
                ),
                search = search,
                update = update,
                canInstall = canInstall,
            )
        }
    }

    private fun failed(reason: UpdateFailure) = UpdateStatus.Failed(release, reason)

    private fun assertCard(status: UpdateStatus, title: String, message: String?, button: String?, call: String?, hasDismiss: Boolean = true) {
        update = available.copy(status = status)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ListCardTestTags.TITLE).assertTextEquals(title)
        if (message == null) {
            composeRule.onAllNodesWithTag(ListCardTestTags.MESSAGE).assertCountEquals(0)
        } else {
            composeRule.onNodeWithTag(ListCardTestTags.MESSAGE).assertTextEquals(message)
        }
        calls.clear()
        if (button == null) {
            composeRule.onAllNodesWithTag(UpdateTestTags.BUTTON).assertCountEquals(0)
        } else {
            composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertTextEquals(button).performClick()
        }
        composeRule.onAllNodesWithTag(ListCardTestTags.DISMISS).assertCountEquals(if (hasDismiss) 1 else 0)
        if (hasDismiss) composeRule.onNodeWithTag(ListCardTestTags.DISMISS).performClick()
        composeRule.waitForIdle()
        assertEquals(listOfNotNull(call, "close".takeIf { hasDismiss }), calls)
        val live = composeRule.onNodeWithTag(ListCardTestTags.TITLE).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion)
        assertEquals("TalkBack says it by itself", hasDismiss && status !is UpdateStatus.Available, live != null)
    }

    @Test
    fun theCard_inEveryState() {
        show()
        assertCard(UpdateStatus.Available(release), "Update available", "Version 0.5.0 · 33.0\u00A0MB", "Update", "update")
        assertCard(UpdateStatus.Downloading(release), "Downloading update", null, "Cancel", "cancel", hasDismiss = false)
        val progress = "12.0\u00A0MB of 33.0\u00A0MB"
        val downloading = UpdateStatus.Downloading(release, 12_000_000)
        assertCard(downloading, "Downloading update", progress, "Cancel", "cancel", hasDismiss = false)
        val bar = composeRule.onNodeWithTag(ListCardTestTags.PROGRESS).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(12f / 33, bar.current, 0.001f)
        assertCard(downloading.copy(isWaitingForInternet = true), "Waiting for internet", progress, "Cancel", "cancel", hasDismiss = false)
        assertCard(UpdateStatus.Ready(release), "Ready to install", "Version 0.5.0", "Install", "install")
        assertCard(
            UpdateStatus.NotUpdated(release), "Not updated", "Don't uninstall the app. That deletes all receipts.", "Install", "install",
        )
        val title = "Couldn't download the update"
        assertCard(failed(UpdateFailure.NoInternet), title, "Check the internet connection, then try again.", "Try again", "update")
        assertCard(failed(UpdateFailure.Service), title, "Try again later.", null, null)
        assertCard(
            failed(UpdateFailure.WrongFile), title, "Try again later. If it keeps happening, report code update-file.", null, null,
        )
        assertCard(failed(UpdateFailure.NoSpace(39_100_000)), "Not enough space", "Free 40\u00A0MB, then try again.", "Try again", "update")
        composeRule.onNodeWithTag(ListCardTestTags.DISMISS, useUnmergedTree = false).assertContentDescriptionEquals("Dismiss")
    }

    @Test
    fun install_isOff_whileSomethingRuns_andWhileGitHubIsAsked() {
        update = available.copy(status = UpdateStatus.Ready(release))
        canInstall = false
        show()
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.onNodeWithTag(HomeTestTags.MENU_UPDATE).assertIsNotEnabled()
        canInstall = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.MENU_UPDATE).assertIsEnabled()
        update = update.copy(isChecking = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.MENU_UPDATE).assertIsNotEnabled()
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertIsNotEnabled()
        val line = composeRule.onNodeWithTag(ListCardTestTags.PROGRESS).fetchSemanticsNode()
        assertEquals(ProgressBarRangeInfo.Indeterminate, line.config[SemanticsProperties.ProgressBarRangeInfo])
        update = update.copy(isChecking = false)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ListCardTestTags.PROGRESS).assertCountEquals(0)
    }

    private fun assertShown(card: Boolean, dot: Boolean) {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(UpdateTestTags.CARD).assertCountEquals(if (card) 1 else 0)
        composeRule.onAllNodesWithTag(HomeTestTags.UPDATE_DOT).assertCountEquals(if (dot) 1 else 0)
    }

    @Test
    fun theDot_standsInForTheCard() {
        show()
        assertShown(card = true, dot = false)
        composeRule.onNodeWithTag(HomeTestTags.MORE).assertContentDescriptionEquals("More options")
        update = available.copy(showsCard = false)
        assertShown(card = false, dot = true)
        composeRule.onNodeWithTag(HomeTestTags.MORE).assertContentDescriptionEquals("More options, update available")
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        assertEquals(listOf("menu"), calls)
        update = available.copy(showsCard = false, isUnseen = false)
        assertShown(card = false, dot = false)
    }

    @Test
    fun theCard_isThereWithoutReceipts_notDuringASearch_andNotWhileTheListLoads() {
        show()
        search = Search()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(UpdateTestTags.CARD).assertCountEquals(0)
        search = null
        home = HomeUiState(listItems = emptyList())
        assertShown(card = true, dot = false)
        home = HomeUiState(listItems = null)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(UpdateTestTags.CARD).assertCountEquals(0)
    }

    @Test
    fun besideTheGooglePlayServicesCard_anUpdateOnlyWhenAskedFor_andWhatFollowsAlways() {
        home = home.copy(readingNotice = ReadingState.NEEDS_INTERNET)
        show()
        assertShown(card = false, dot = true)
        update = available.copy(isCardAskedFor = true)
        assertShown(card = true, dot = false)
        composeRule.onNodeWithTag(HomeTestTags.READING_NOTICE).assertExists()
        listOf(
            UpdateStatus.Downloading(release), failed(UpdateFailure.NoInternet), UpdateStatus.Ready(release), UpdateStatus.NotUpdated(release),
        ).forEach {
            update = available.copy(status = it)
            assertShown(card = true, dot = false)
        }
    }

    private fun assertEntry(status: UpdateStatus, vararg texts: String, call: String?) {
        update = UpdateState(status)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.waitForIdle()
        val entry = composeRule.onNodeWithTag(HomeTestTags.MENU_UPDATE).assertTextEquals(*texts)
        calls.clear()
        if (call == null) {
            entry.assertIsNotEnabled()
            androidx.test.espresso.Espresso.pressBack()
        } else {
            entry.performClick()
            composeRule.waitForIdle()
            assertEquals(listOf(call), calls)
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.MENU).assertCountEquals(0)
    }

    @Test
    fun theMenuEntry_inEveryState() {
        show()
        assertEntry(UpdateStatus.None, "Check for updates", call = "check")
        assertEntry(UpdateStatus.Available(release), "Update", "0.5.0 · 33.0\u00A0MB", call = "update")
        assertEntry(UpdateStatus.Downloading(release), "Downloading update", call = null)
        assertEntry(UpdateStatus.Downloading(release, 12_000_000), "Downloading update", "12.0\u00A0MB of 33.0\u00A0MB", call = null)
        assertEntry(
            UpdateStatus.Downloading(release, 12_000_000, isWaitingForInternet = true),
            "Waiting for internet", "12.0\u00A0MB of 33.0\u00A0MB", call = null,
        )
        assertEntry(failed(UpdateFailure.Service), "Update", "0.5.0 · 33.0\u00A0MB", call = "update")
        assertEntry(failed(UpdateFailure.NoSpace(1)), "Update", "0.5.0 · 33.0\u00A0MB", call = "update")
        assertEntry(UpdateStatus.Ready(release), "Install update", "0.5.0", call = "install")
        assertEntry(UpdateStatus.NotUpdated(release), "Install update", "0.5.0", call = "install")
    }

    /** The card changes in place and moves the list, so a tap meant for what was there does nothing. */
    @Test
    fun tapsRightAfterAChange_doNothing_onTheCardAndOnTheList() {
        update = available.copy(status = UpdateStatus.Downloading(release, 32_000_000))
        show()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        fun change(next: UpdateState) {
            composeRule.runOnUiThread { update = next }
            composeRule.waitForIdle()
            repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        }

        change(available.copy(status = UpdateStatus.Ready(release)))
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(listOf("install"), calls)

        calls.clear()
        change(available.copy(showsCard = false))
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(listOf("receipt"), calls)
    }

    /** More bytes are no change of the card: Cancel works at every moment. */
    @Test
    fun aTapRightAfterMoreBytes_works() {
        update = available.copy(status = UpdateStatus.Downloading(release, 12_000_000))
        show()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { update = available.copy(status = UpdateStatus.Downloading(release, 13_000_000)) }
        composeRule.waitForIdle()
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).performClick()
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(listOf("cancel"), calls)
    }
}
