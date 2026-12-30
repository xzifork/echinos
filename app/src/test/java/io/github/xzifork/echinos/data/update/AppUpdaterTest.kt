package io.github.xzifork.echinos.data.update

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.FakeUpdateDownloads
import io.github.xzifork.echinos.testutil.MutableClock
import io.github.xzifork.echinos.testutil.appRelease
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Everything the app does about its updates, with GitHub, Android's download service and the clock played by the test.
 * [restart] is a new process: only what is remembered is left.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-12-30T10:00:00Z"))
    private val scheduler = TestCoroutineScheduler()
    private val memory = UpdateMemory(context)
    private val downloads = FakeUpdateDownloads(context)

    private var published: ReleaseAnswer = ReleaseAnswer.Published(appRelease("0.5.0"))
    private var questions = 0
    private var mayInstall = true
    private var hasList = true

    private var scope = newScope()
    private var updater = newUpdater()
    private val state get() = updater.state.value

    private fun newScope() = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))

    private fun newUpdater(installed: String = "0.4.0") = AppUpdater(
        installed = installed,
        memory = memory,
        downloads = downloads,
        askGitHub = {
            questions++
            published
        },
        mayInstall = { mayInstall },
        hasList = { hasList },
        clock = clock,
        scope = scope,
        io = StandardTestDispatcher(scheduler),
    )

    @After
    fun tearDown() = scope.cancel()

    /** Everything that can happen now has happened, without time passing. */
    private fun settle() = scheduler.runCurrent()

    private fun pass(duration: Duration) {
        clock.advance(duration)
        scheduler.advanceTimeBy(duration.toMillis())
        scheduler.runCurrent()
    }

    private fun open(isOpening: Boolean = true) {
        updater.onStart(isOpening)
        updater.onResume()
        settle()
    }

    private fun restart(installed: String = "0.4.0") {
        scope.cancel()
        scope = newScope()
        updater = newUpdater(installed)
    }

    /** The app is open, and 0.5.0 is known and on its card. */
    private fun openWithTheCard() {
        open()
        updater.onStop()
        open()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
        assertTrue(state.showsCard)
    }

    private fun openWithADownload() {
        openWithTheCard()
        updater.update()
        settle()
        assertEquals(UpdateStatus.Downloading(appRelease("0.5.0")), state.status)
    }

    private fun finishDownload(sha256: String = appRelease("0.5.0").sha256) {
        downloads.finish(sha256)
        pass(Duration.ofSeconds(1))
    }

    private fun openReady() {
        openWithADownload()
        finishDownload()
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
    }

    // --- Checking ---

    @Test
    fun nothingIsAskedBeforeTheScreenShows() {
        settle()
        assertEquals(0, questions)
    }

    @Test
    fun anUpdateFoundAfterTheOpening_showsOnlyTheDot_andTheCardAtTheNextOpening() {
        open()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
        assertFalse(state.showsCard)
        assertTrue(state.isUnseen)
        assertNull(state.dialog)

        updater.onStop()
        // Before anything is asked: in the list's first frame.
        updater.onStart(isOpening = true)
        assertTrue(state.showsCard)
        settle()

        updater.onStop()
        restart()
        updater.onStart(isOpening = true)
        assertTrue(state.showsCard)
    }

    @Test
    fun comingBackFromWhatTheAppOpened_showsNoCard() {
        open()
        updater.onStop()
        open(isOpening = false)
        assertFalse(state.showsCard)
    }

    /** Android closed the app while the scanner was in front: a download can still be cancelled on its card. */
    @Test
    fun comingBackAfterAndroidClosedTheApp_stillShowsTheCard() {
        openWithADownload()
        updater.onStop()
        restart()
        open(isOpening = false)
        assertTrue(state.showsCard)

        updater.cancelDownload()
        updater.closeCard()
        updater.onStop()
        restart()
        open(isOpening = false)
        assertFalse(state.showsCard)
    }

    @Test
    fun itAsksAgain_onlySixHoursAfterTheLastAnswer() {
        open()
        assertEquals(1, questions)
        updater.onStop()
        clock.advance(Duration.ofHours(6).minusMinutes(1))
        open()
        assertEquals(1, questions)
        updater.onStop()
        clock.advance(Duration.ofMinutes(1))
        open()
        assertEquals(2, questions)
    }

    @Test
    fun withoutAnAnswer_nothingShows_andTheNextOpeningAsksAgain() {
        listOf(ReleaseAnswer.Unreachable, ReleaseAnswer.Refused, ReleaseAnswer.NothingPublished).forEachIndexed { index, answer ->
            published = answer
            open()
            assertEquals(UpdateState(installedVersion = "0.4.0"), state)
            assertEquals(index + 1, questions)
            updater.onStop()
        }
    }

    @Test
    fun aClockThatWasSetBack_doesNotStopTheChecks() {
        open()
        updater.onStop()
        clock.advance(Duration.ofDays(-30))
        open()
        assertEquals(2, questions)
    }

    @Test
    fun theSameOrAnOlderVersion_isNoUpdate() {
        listOf("0.4.0", "0.3.9").forEach { version ->
            published = ReleaseAnswer.Published(appRelease(version))
            updater.check(withDialogs = true)
            settle()
            assertEquals(UpdateStatus.None, state.status)
            assertEquals(UpdateDialog.NEWEST, state.dialog)
            assertFalse(state.isUnseen)
        }
    }

    @Test
    fun aWithdrawnVersion_goes() {
        openWithTheCard()
        published = ReleaseAnswer.Published(appRelease("0.4.0"))
        updater.onStop()
        clock.advance(Duration.ofHours(7))
        open()
        assertEquals(UpdateStatus.None, state.status)
        assertFalse(state.showsCard)
        assertNull(memory.release)
    }

    @Test
    fun checkingByHand_waitsInADialog_andEndsWithTheCard() {
        updater.check(withDialogs = true)
        assertEquals(UpdateDialog.CHECKING, state.dialog)
        settle()
        assertNull(state.dialog)
        assertTrue(state.showsCard)
        assertTrue(state.isCardAskedFor)
    }

    @Test
    fun checkingByHand_canBeCancelled() {
        updater.check(withDialogs = true)
        updater.closeDialog()
        settle()
        assertEquals(UpdateState(installedVersion = "0.4.0"), state)
    }

    @Test
    fun checkingByHand_saysWhyItFailed() {
        published = ReleaseAnswer.Unreachable
        updater.check(withDialogs = true)
        settle()
        assertEquals(UpdateDialog.CHECK_NO_INTERNET, state.dialog)
        published = ReleaseAnswer.Refused
        updater.check(withDialogs = true)
        settle()
        assertEquals(UpdateDialog.CHECK_FAILED, state.dialog)
    }

    @Test
    fun aScreenThatOnlyAnUpdateHelps_checksEveryTime_withItsButtonOff_andNoDialog() {
        published = ReleaseAnswer.Published(appRelease("0.4.0"))
        open()
        repeat(3) {
            updater.checkForScreen()
            assertTrue(state.isChecking)
            assertFalse(state.isNewest)
            settle()
            assertFalse(state.isChecking)
            assertTrue(state.isNewest)
            assertNull(state.dialog)
        }
        assertEquals(4, questions)
    }

    /** "Update" stays on meanwhile, because it asks GitHub itself. */
    @Test
    fun aScreenThatOnlyAnUpdateHelps_keepsAKnownUpdateReady_whileItChecks() {
        openWithTheCard()
        val asked = questions
        updater.checkForScreen()
        assertFalse(state.isChecking)
        updater.update()
        settle()
        assertEquals("The tap's takes the place of the check's", asked + 1, questions)
        assertEquals(UpdateStatus.Downloading(appRelease("0.5.0")), state.status)
    }

    @Test
    fun aFailedCheckOfAScreen_saysNothing_andOneByHandDoes() {
        published = ReleaseAnswer.Unreachable
        updater.checkForScreen()
        settle()
        assertEquals(UpdateState(installedVersion = "0.4.0"), state)
        updater.check(withDialogs = false)
        settle()
        assertEquals(UpdateDialog.CHECK_NO_INTERNET, state.dialog)
    }

    // --- The card, the dot and the menu ---

    @Test
    fun aClosedCard_staysAway_untilANewerVersion() {
        openWithTheCard()
        updater.closeCard()
        assertFalse(state.showsCard)
        updater.onStop()
        restart()
        open()
        assertFalse(state.showsCard)

        published = ReleaseAnswer.Published(appRelease("0.6.0"))
        clock.advance(Duration.ofHours(7))
        updater.onStop()
        open()
        updater.onStop()
        open()
        assertTrue(state.showsCard)
    }

    /** × on a result is for now only: the user asked for this update. */
    @Test
    fun aClosedResult_comesBackAtTheNextOpening() {
        fun closeAndReopen() {
            updater.closeCard()
            assertFalse(state.showsCard)
            updater.onStop()
            open(isOpening = false)
            assertFalse(state.showsCard)
            updater.onStop()
            open()
            assertTrue(state.showsCard)
        }
        openWithADownload()
        downloads.state = DownloadState.Failed(isOutOfSpace = false)
        pass(Duration.ofSeconds(1))
        assertTrue(state.status is UpdateStatus.Failed)
        closeAndReopen()

        updater.update()
        settle()
        finishDownload()
        closeAndReopen()

        updater.install()
        settle()
        updater.onFileTaken()
        updater.onNotUpdated()
        closeAndReopen()
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
    }

    @Test
    fun aClosedCard_comesBackWithItsMenuEntry() {
        openWithTheCard()
        updater.closeCard()
        updater.update()
        assertTrue(state.showsCard)
        settle()
        updater.onStop()
        open()
        assertTrue(state.showsCard)
    }

    @Test
    fun theDot_goesWithTheMenu_andComesBackForANewerVersion() {
        open()
        assertTrue(state.isUnseen)
        updater.onMenuOpened()
        assertFalse(state.isUnseen)
        updater.onStop()
        restart()
        open()
        assertFalse(state.isUnseen)

        published = ReleaseAnswer.Published(appRelease("0.6.0"))
        updater.check(withDialogs = true)
        settle()
        assertTrue(state.isUnseen)
    }

    // --- The first update ---

    @Test
    fun withoutAndroidsPermission_itAsks_andGoesOnAfterTheSettings() {
        openWithTheCard()
        mayInstall = false
        updater.update()
        settle()
        assertEquals(UpdateDialog.PERMISSION, state.dialog)
        assertEquals(0, downloads.started.size)

        // Back without it.
        updater.onStop()
        open(isOpening = false)
        assertEquals(UpdateDialog.PERMISSION, state.dialog)

        mayInstall = true
        updater.onStop()
        open(isOpening = false)
        assertNull(state.dialog)
        assertEquals(1, downloads.started.size)
    }

    /** Android 11 closes the app when the switch is turned on. */
    @Test
    fun thePermissionGiven_whileTheAppWasClosed_startsTheDownload() {
        listOf(true, false).forEach { isOpening ->
            openWithTheCard()
            mayInstall = false
            updater.update()
            updater.onStop()
            mayInstall = true
            restart()
            open(isOpening)
            assertTrue(state.showsCard)
            assertEquals(UpdateStatus.Downloading(appRelease("0.5.0")), state.status)
            updater.cancelDownload()
            settle()
        }
        assertEquals(2, downloads.started.size)
    }

    @Test
    fun notNow_startsNothingLater() {
        openWithTheCard()
        mayInstall = false
        updater.update()
        updater.closeDialog()
        assertNull(state.dialog)
        mayInstall = true
        updater.onStop()
        open(isOpening = false)
        assertEquals(0, downloads.started.size)
    }

    @Test
    fun theQuestion_isGoneAtTheNextOpening() {
        openWithTheCard()
        mayInstall = false
        updater.update()
        updater.onStop()
        open()
        assertNull(state.dialog)
        assertNull(memory.afterSettings)
    }

    // --- Downloading ---

    @Test
    fun theDownload_showsItsProgress_andTheWaitForInternet_untilItIsReady() {
        openWithTheCard()
        updater.update()
        // At once, before GitHub answers.
        assertEquals(UpdateStatus.Downloading(appRelease("0.5.0")), state.status)
        settle()
        assertEquals(listOf(appRelease("0.5.0")), downloads.started)

        downloads.state = DownloadState.Running(12_000_000, isWaitingForInternet = false)
        pass(Duration.ofSeconds(1))
        assertEquals(UpdateStatus.Downloading(appRelease("0.5.0"), 12_000_000), state.status)

        downloads.state = DownloadState.Running(12_000_000, isWaitingForInternet = true)
        pass(Duration.ofSeconds(1))
        assertEquals(UpdateStatus.Downloading(appRelease("0.5.0"), 12_000_000, isWaitingForInternet = true), state.status)

        finishDownload()
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
        assertTrue(state.showsCard)
    }

    @Test
    fun theDownload_goesOnWithoutTheApp_andIsCheckedAtTheNextOpening() {
        openWithADownload()
        updater.onStop()
        downloads.finish(appRelease("0.5.0").sha256)
        pass(Duration.ofMinutes(5))
        assertEquals("Only the app's screen checks the file", 0, downloads.hashes)

        restart()
        open()
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
        assertTrue(state.showsCard)
        assertEquals(1, downloads.started.size)
    }

    @Test
    fun cancelInTheApp_removesTheDownload_andOffersTheUpdateAgain() {
        openWithADownload()
        updater.cancelDownload()
        settle()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
        assertTrue(state.showsCard)
        assertTrue(downloads.ids.isEmpty())
    }

    @Test
    fun cancelBeforeGitHubAnswers_startsNothing() {
        openWithTheCard()
        updater.update()
        updater.cancelDownload()
        settle()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
        assertTrue(downloads.started.isEmpty())
    }

    @Test
    fun cancelInTheNotification_offersTheUpdateAgain_nowOrAtTheNextOpening() {
        openWithADownload()
        downloads.cancelledInTheNotification()
        pass(Duration.ofSeconds(1))
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)

        updater.update()
        settle()
        updater.onStop()
        downloads.cancelledInTheNotification()
        restart()
        open()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
    }

    @Test
    fun aFileAndroidDeleted_offersTheUpdateAgain() {
        openReady()
        updater.onStop()
        downloads.cancelledInTheNotification()
        restart()
        open()
        assertEquals(UpdateStatus.Available(appRelease("0.5.0")), state.status)
    }

    private fun assertFailed(reason: UpdateFailure) {
        assertEquals(UpdateStatus.Failed(appRelease("0.5.0"), reason), state.status)
        assertTrue("Nothing is kept", downloads.ids.isEmpty())
        assertTrue(state.showsCard)
        updater.onStop()
        open()
        assertEquals("At the next opening", UpdateStatus.Available(appRelease("0.5.0")), state.status)
        assertTrue(state.showsCard)
    }

    @Test
    fun noInternetAtTheTap() {
        openWithTheCard()
        published = ReleaseAnswer.Unreachable
        updater.update()
        settle()
        assertFailed(UpdateFailure.NoInternet)
    }

    @Test
    fun gitHubRefusesAtTheTap() {
        openWithTheCard()
        published = ReleaseAnswer.Refused
        updater.update()
        settle()
        assertFailed(UpdateFailure.Service)
    }

    @Test
    fun theDownloadServiceFails() {
        openWithADownload()
        downloads.state = DownloadState.Failed(isOutOfSpace = false)
        pass(Duration.ofSeconds(1))
        assertFailed(UpdateFailure.Service)
    }

    @Test
    fun theDownloadServiceIsTurnedOff() {
        openWithTheCard()
        downloads.isTurnedOff = true
        updater.update()
        settle()
        assertFailed(UpdateFailure.Service)
    }

    @Test
    fun aDamagedFile_isNeverOffered() {
        openWithADownload()
        finishDownload(sha256 = "0".repeat(64))
        assertFailed(UpdateFailure.WrongFile)
    }

    /** Room for the download and the installer's copies. */
    @Test
    fun tooLittleSpace_isSaidBeforeTheDownload() {
        openWithTheCard()
        downloads.free = 3 * 33_000_000L - 1
        updater.update()
        settle()
        assertTrue(downloads.started.isEmpty())
        assertFailed(UpdateFailure.NoSpace(1))

        downloads.free = 3 * 33_000_000L
        updater.update()
        settle()
        assertEquals(1, downloads.started.size)
    }

    @Test
    fun spaceThatRunsOutMeanwhile() {
        openWithADownload()
        downloads.free = 0
        downloads.state = DownloadState.Failed(isOutOfSpace = true)
        pass(Duration.ofSeconds(1))
        assertFailed(UpdateFailure.NoSpace(99_000_000))
    }

    @Test
    fun update_takesTheNewestVersion_orSaysThatItWasWithdrawn() {
        openWithTheCard()
        published = ReleaseAnswer.Published(appRelease("0.6.0"))
        updater.update()
        settle()
        assertEquals(listOf(appRelease("0.6.0")), downloads.started)
        updater.cancelDownload()

        published = ReleaseAnswer.Published(appRelease("0.4.0"))
        updater.update()
        settle()
        assertEquals(1, downloads.started.size)
        assertEquals(UpdateStatus.None, state.status)
        assertEquals(UpdateDialog.NEWEST, state.dialog)
        assertFalse(state.showsCard)
    }

    /** The same number with another file: the old one is not the one GitHub names any more. */
    @Test
    fun aReplacedFile_dropsTheDownload() {
        openReady()
        val replaced = appRelease("0.5.0").copy(sha256 = "cd".repeat(32))
        published = ReleaseAnswer.Published(replaced)
        updater.check(withDialogs = true)
        settle()
        assertEquals(UpdateStatus.Available(replaced), state.status)
        assertTrue(downloads.ids.isEmpty())
    }

    // --- Installing ---

    @Test
    fun install_asksGitHub_checksTheFileAgain_andHandsItOver() {
        openReady()
        val asked = questions
        updater.install()
        assertTrue(state.isChecking)
        settle()
        assertFalse(state.isChecking)
        assertEquals(asked + 1, questions)
        assertEquals(2, downloads.hashes)
        assertEquals(downloads.uri, state.fileToInstall)
        updater.onFileTaken()
        assertNull(state.fileToInstall)
    }

    @Test
    fun install_offersANewerVersion_insteadOfTheOldFile() {
        openReady()
        published = ReleaseAnswer.Published(appRelease("0.6.0"))
        updater.install()
        settle()
        assertEquals(UpdateStatus.Available(appRelease("0.6.0")), state.status)
        assertNull(state.fileToInstall)
        assertTrue(downloads.ids.isEmpty())
    }

    @Test
    fun install_ofAWithdrawnVersion_saysThatThisIsTheNewest() {
        openReady()
        published = ReleaseAnswer.Published(appRelease("0.4.0"))
        updater.install()
        settle()
        assertEquals(UpdateStatus.None, state.status)
        assertEquals(UpdateDialog.NEWEST, state.dialog)
        assertNull(state.fileToInstall)
        assertTrue(downloads.ids.isEmpty())
    }

    /** Without the list the screen itself says it. */
    @Test
    fun install_ofAWithdrawnVersion_withoutTheList_showsNoDialog() {
        openReady()
        hasList = false
        published = ReleaseAnswer.Published(appRelease("0.4.0"))
        updater.install()
        settle()
        assertTrue(state.isNewest)
        assertNull(state.dialog)
    }

    @Test
    fun install_goesAhead_whenGitHubCannotBeReached_orRefusesToAnswer() {
        openReady()
        listOf(ReleaseAnswer.Unreachable, ReleaseAnswer.Refused).forEach { answer ->
            published = answer
            val hashes = downloads.hashes
            updater.install()
            settle()
            assertEquals("$answer", downloads.uri, state.fileToInstall)
            assertNull(state.dialog)
            assertEquals("The file is checked all the same", hashes + 1, downloads.hashes)
            updater.onFileTaken()
        }
    }

    @Test
    fun install_waitsOnlyAFewSecondsForASlowGitHub() {
        openReady()
        updater.onStop()
        scope.cancel()
        scope = newScope()
        val answer = CountDownLatch(1)
        val stuck = java.util.concurrent.Executors.newSingleThreadExecutor()
        updater = AppUpdater(
            "0.4.0", memory, downloads, { answer.await().let { published } }, { true }, { true }, clock, scope,
            // Only the question blocks: everything else is over before it.
            io = stuck.asCoroutineDispatcher(),
        )
        try {
            updater.install()
            scheduler.runCurrent()
            scheduler.advanceTimeBy(4_900)
            scheduler.runCurrent()
            assertTrue(state.isChecking)
            scheduler.advanceTimeBy(200)
            scheduler.runCurrent()
            answer.countDown()
            val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
            while (state.fileToInstall == null && System.nanoTime() < end) {
                Thread.sleep(5)
                scheduler.runCurrent()
            }
            assertEquals(downloads.uri, state.fileToInstall)
        } finally {
            answer.countDown()
            stuck.shutdownNow()
        }
    }

    @Test
    fun install_doesNotGoAhead_whenNothingIsPublished() {
        openReady()
        published = ReleaseAnswer.NothingPublished
        updater.install()
        settle()
        assertNull(state.fileToInstall)
        assertEquals(UpdateDialog.CHECK_FAILED, state.dialog)
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
    }

    @Test
    fun install_neverHandsOverAFileDamagedLater() {
        openReady()
        downloads.sha256 = "0".repeat(64)
        updater.install()
        settle()
        assertNull(state.fileToInstall)
        assertFailed(UpdateFailure.WrongFile)
    }

    @Test
    fun install_neverOpensOverAnythingElse() {
        openReady()
        updater.install()
        updater.onPause()
        settle()
        assertNull(state.fileToInstall)
        assertFalse(state.isChecking)
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
    }

    @Test
    fun closingTheCard_rightAfterInstall_opensNoInstaller() {
        openReady()
        updater.install()
        updater.closeCard()
        settle()
        assertNull(state.fileToInstall)
        assertFalse(state.isChecking)
        assertFalse(state.showsCard)
    }

    @Test
    fun thePermissionTakenBackLater_isAskedForAgain_andInstallGoesOn() {
        openReady()
        mayInstall = false
        updater.install()
        settle()
        assertEquals(UpdateDialog.PERMISSION, state.dialog)
        assertNull(state.fileToInstall)
        mayInstall = true
        updater.onStop()
        open(isOpening = false)
        assertEquals(downloads.uri, state.fileToInstall)
    }

    /** Only the tap on Install opens the installer, not an opening of the app. */
    @Test
    fun thePermissionForInstall_doesNotInstallAtAnOpening() {
        openReady()
        mayInstall = false
        updater.install()
        updater.onStop()
        mayInstall = true
        open()
        assertNull(state.fileToInstall)
        assertNull(state.dialog)
    }

    @Test
    fun backFromTheInstaller_saysNotUpdated_untilTheNextOpening_andInstallsAgain() {
        openReady()
        updater.install()
        settle()
        updater.onFileTaken()
        updater.onStop()
        updater.onStart(isOpening = false)
        updater.onNotUpdated()
        updater.onResume()
        settle()
        assertEquals(UpdateStatus.NotUpdated(appRelease("0.5.0")), state.status)
        updater.install()
        settle()
        assertEquals(downloads.uri, state.fileToInstall)

        updater.onNotUpdated()
        updater.onStop()
        open()
        assertEquals(UpdateStatus.Ready(appRelease("0.5.0")), state.status)
    }

    @Test
    fun theUpdatedApp_knowsOfNoUpdate_andDeletesTheDownload() {
        openReady()
        updater.onStop()
        restart(installed = "0.5.0")
        assertEquals(UpdateStatus.None, state.status)
        open()
        assertTrue(downloads.ids.isEmpty())
        assertNull(memory.release)
    }

    @Test
    fun aDownloadThatCouldNotBeDeleted_isDeletedAtTheNextOpening() {
        openReady()
        updater.onStop()
        restart(installed = "0.5.0")
        downloads.keepsEverything = true
        open()
        assertEquals(1, downloads.ids.size)
        downloads.keepsEverything = false
        updater.onStop()
        open()
        assertTrue(downloads.ids.isEmpty())
    }

    // --- Android's download service ---

    @Test
    fun theServicesStates_areReadAsTheCardShowsThem() {
        fun state(status: Int, reason: Int = 0) = downloadState(status, reason, bytes = 5)
        val running = DownloadState.Running(5, isWaitingForInternet = false)
        assertEquals(running, state(DownloadManager.STATUS_PENDING))
        assertEquals(running, state(DownloadManager.STATUS_RUNNING))
        val waiting = DownloadState.Running(5, isWaitingForInternet = true)
        assertEquals(waiting, state(DownloadManager.STATUS_PAUSED, DownloadManager.PAUSED_WAITING_FOR_NETWORK))
        // The connection broke, or a server error: the service tries again by itself.
        assertEquals(waiting, state(DownloadManager.STATUS_PAUSED, DownloadManager.PAUSED_WAITING_TO_RETRY))
        assertEquals(DownloadState.Done, state(DownloadManager.STATUS_SUCCESSFUL))
        assertEquals(DownloadState.Failed(false), state(DownloadManager.STATUS_FAILED, DownloadManager.ERROR_HTTP_DATA_ERROR))
        assertEquals(DownloadState.Failed(true), state(DownloadManager.STATUS_FAILED, DownloadManager.ERROR_INSUFFICIENT_SPACE))
    }

    @Test
    fun theRequest_showsTheDownloadOnlyWhileItRuns() {
        val service = org.robolectric.Shadows.shadowOf(context.getSystemService(DownloadManager::class.java))
        val id = UpdateDownloads(context).start(appRelease("0.5.0"))
        val request = org.robolectric.Shadows.shadowOf(service.getRequest(id))
        assertEquals(Uri.parse(appRelease("0.5.0").url), request.uri)
        assertEquals("Echinos Debug 0.5.0", request.title.toString())
        assertEquals("application/vnd.android.package-archive", request.mimeType.toString())
        assertEquals(DownloadManager.Request.VISIBILITY_VISIBLE, request.notificationVisibility)
        UpdateDownloads(context).removeAllExcept(id)
        assertEquals(1, service.requestCount)
        UpdateDownloads(context).removeAllExcept(null)
        assertEquals(0, service.requestCount)
    }
}
