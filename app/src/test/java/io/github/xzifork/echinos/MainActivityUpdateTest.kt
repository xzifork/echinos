package io.github.xzifork.echinos

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.archive.ArchiveJobState
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.update.DownloadNotificationReceiver
import io.github.xzifork.echinos.data.update.DownloadState
import io.github.xzifork.echinos.data.update.ReleaseAnswer
import io.github.xzifork.echinos.data.update.UpdateMemory
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.testutil.FakeUpdateDownloads
import io.github.xzifork.echinos.testutil.TempDocuments
import io.github.xzifork.echinos.testutil.TestApp
import io.github.xzifork.echinos.testutil.ZipItem
import io.github.xzifork.echinos.testutil.appRelease
import io.github.xzifork.echinos.testutil.archiveItems
import io.github.xzifork.echinos.testutil.awaitTheList
import io.github.xzifork.echinos.testutil.tapMenuEntry
import io.github.xzifork.echinos.testutil.zipBytes
import io.github.xzifork.echinos.ui.backup.BackupTestTags
import io.github.xzifork.echinos.ui.components.ListCardTestTags
import io.github.xzifork.echinos.ui.error.DatabaseErrorTestTags
import io.github.xzifork.echinos.ui.home.HomeTestTags
import io.github.xzifork.echinos.ui.update.UpdateTestTags
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * An update in the real app, with GitHub and Android's download service played by the test: from the card to Android's
 * installer and back, what counts as an opening, no installation during a save or a backup, and the two screens that only
 * an update helps.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = MainActivityUpdateTest.UpdateApp::class)
class MainActivityUpdateTest {

    /** Version 0.4.0, allowed to install updates. */
    open class UpdateApp : TestApp() {
        val docs = TempDocuments()
        val downloads by lazy { FakeUpdateDownloads(this) }
        val questions = AtomicInteger()

        @Volatile
        var answer: ReleaseAnswer = ReleaseAnswer.Published(appRelease("0.5.0"))

        /** Runs before GitHub answers, to hold that up. */
        @Volatile
        var beforeAnswer: () -> Unit = {}

        override fun createContainer(): AppContainer {
            shadowOf(packageManager).getInternalMutablePackageInfo(packageName).versionName = "0.4.0"
            shadowOf(packageManager).setCanRequestPackageInstalls(true)
            return AppContainer(
                this,
                archiveDocuments = docs.documents,
                askGitHub = {
                    questions.incrementAndGet()
                    beforeAnswer()
                    answer
                },
                updateDownloads = downloads,
            )
        }
    }

    /** Its receipts cannot be opened. */
    class UnusableDatabaseApp : UpdateApp() {
        override fun onCreate() {
            getDatabasePath(ReceiptDatabase.FILE_NAME).apply { parentFile!!.mkdirs() }.writeBytes(NOT_A_DATABASE)
            super.onCreate()
        }
    }

    /** The debug app as it is, without the test's GitHub. */
    class DebugApp : UpdateApp() {
        override fun createContainer() = AppContainer(this, archiveDocuments = docs.documents)
    }

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<UpdateApp>()
    private val release = appRelease("0.5.0")
    private val memory = UpdateMemory(app)
    private val held = CountDownLatch(1)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @After
    fun tearDown() {
        held.countDown()
        if (::scenario.isInitialized) scenario.close()
        app.docs.cleanUp()
    }

    private fun open() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** The user leaves the app's screen and comes back. */
    private fun leaveAndReturn() {
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    private fun knowTheUpdate() {
        memory.checkedAt = System.currentTimeMillis()
        memory.release = release
    }

    private fun awaitText(text: String) = composeRule.waitUntilExactlyOneExists(hasText(text), timeoutMillis = 10_000)

    private fun awaitStatus(what: (UpdateStatus) -> Boolean) =
        composeRule.waitUntil(10_000) { what(app.container.updater!!.state.value.status) }

    private fun assertCards(count: Int) = composeRule.onAllNodesWithTag(UpdateTestTags.CARD).assertCountEquals(count)

    private fun tapButton(label: String) {
        composeRule.waitUntilExactlyOneExists(hasTestTag(UpdateTestTags.BUTTON) and hasText(label), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(UpdateTestTags.BUTTON).assertIsEnabled().performClick()
        composeRule.waitForIdle()
    }

    private fun nextStarted(): Intent? {
        var started: Intent? = null
        scenario.onActivity { started = shadowOf(it).nextStartedActivity }
        return started
    }

    /** Import in the ⋮ menu; returns what was opened to pick the file. */
    private fun tapImport(): Intent {
        composeRule.tapMenuEntry(HomeTestTags.MENU_IMPORT)
        composeRule.waitForIdle()
        return checkNotNull(nextStarted())
    }

    private fun awaitTheInstaller() {
        var next: Intent? = null
        composeRule.waitUntil(10_000) { nextStarted()?.also { next = it } != null }
        val started = checkNotNull(next)
        @Suppress("DEPRECATION")
        assertEquals(Intent.ACTION_INSTALL_PACKAGE, started.action)
        assertEquals("application/vnd.android.package-archive", started.type)
        assertEquals(app.downloads.uri, started.data)
        assertTrue(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val ownTask = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        assertEquals("Open would not open the new version", ownTask, started.flags and ownTask)
    }

    @Test
    fun aWaitingUpdate_isInTheListsFirstFrame_isDownloaded_andInstalled_orSaysNotUpdated() {
        knowTheUpdate()
        open()
        composeRule.awaitTheList()
        awaitText("Update available")
        assertEquals("Known since the last check", 0, app.questions.get())

        tapButton("Update")
        composeRule.waitUntil(10_000) { app.downloads.started == listOf(release) }
        app.downloads.state = DownloadState.Running(12_000_000, isWaitingForInternet = false)
        awaitText("12.0\u00A0MB of 33.0\u00A0MB")
        app.downloads.finish(release.sha256)
        tapButton("Install")
        awaitTheInstaller()

        // The app still runs when the user is back: it was not updated. Installing works again.
        leaveAndReturn()
        awaitText("Not updated")
        tapButton("Install")
        awaitTheInstaller()
    }

    /** Android's installer may cover the app without stopping it. */
    @Test
    fun backFromAnInstallerThatOnlyCoveredTheApp_saysNotUpdated_too() {
        knowTheUpdate()
        memory.downloadId = app.downloads.start(release)
        app.downloads.finish(release.sha256)
        open()
        composeRule.awaitTheList()
        tapButton("Install")
        awaitTheInstaller()
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        awaitText("Not updated")
    }

    /** The photo picker slides over the app without stopping it. */
    @Test
    fun aTapOnInstall_opensNothing_onceSomethingElseCoversTheApp() {
        knowTheUpdate()
        memory.downloadId = app.downloads.start(release)
        app.downloads.finish(release.sha256)
        app.beforeAnswer = { held.await() }
        open()
        composeRule.awaitTheList()
        tapButton("Install")
        composeRule.waitUntil(10_000) { app.questions.get() == 1 }
        scenario.moveToState(Lifecycle.State.STARTED)
        held.countDown()
        composeRule.waitForIdle()
        assertFalse(app.container.updater!!.state.value.isChecking)
        assertNull(nextStarted())

        scenario.moveToState(Lifecycle.State.RESUMED)
        tapButton("Install")
        awaitTheInstaller()
    }

    @Test
    fun aPhoneWithoutAnInstaller_saysNotUpdated() {
        knowTheUpdate()
        memory.downloadId = app.downloads.start(release)
        app.downloads.finish(release.sha256)
        shadowOf(app).checkActivities(true)
        open()
        composeRule.awaitTheList()
        tapButton("Install")
        awaitText("Not updated")
    }

    @Test
    fun anUpdateFoundWhileTheAppIsOpen_showsItsCard_atTheNextOpening_notAfterAScreenTheAppOpened() {
        open()
        composeRule.awaitTheList()
        awaitStatus { it is UpdateStatus.Available }
        composeRule.waitForIdle()
        assertCards(0)
        composeRule.onNodeWithTag(HomeTestTags.UPDATE_DOT).assertExists()

        // Turned.
        scenario.recreate()
        composeRule.awaitTheList()
        assertCards(0)

        // Back from the screen where a file is picked.
        val picker = tapImport()
        leaveAndReturn()
        scenario.onActivity { shadowOf(it).receiveResult(picker, Activity.RESULT_CANCELED, null) }
        assertCards(0)

        // Also when Android closed the app meanwhile, or the phone was turned there.
        tapImport()
        scenario.recreate()
        composeRule.awaitTheList()
        assertCards(0)

        leaveAndReturn()
        assertCards(1)
    }

    @Test
    fun install_neverRunsIntoAnExport() {
        knowTheUpdate()
        memory.downloadId = app.downloads.start(release)
        app.downloads.finish(release.sha256)
        open()
        composeRule.awaitTheList()
        awaitStatus { it is UpdateStatus.Ready }
        app.docs.holdWrites(held)
        assertTrue(app.container.archiveJobs.startExport(app.docs.uri("backup.zip")))
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)

        // The tap came first, and GitHub's answer during the export.
        composeRule.runOnUiThread { app.container.updater!!.install() }
        composeRule.waitUntil(10_000) {
            // The moving progress keeps the rule from doing it.
            shadowOf(Looper.getMainLooper()).idle()
            app.downloads.hashes >= 2 && !app.container.updater!!.state.value.isChecking
        }
        composeRule.waitForIdle()
        assertNull(nextStarted())

        held.countDown()
        composeRule.waitUntil(20_000) { app.container.archiveJobs.state.value !is ArchiveJobState.Running }
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.OK), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        tapButton("Install")
        awaitTheInstaller()
    }

    /** Old downloads that cannot be deleted, or take forever, never keep the receipts from opening. */
    @Test
    fun theReceiptsOpen_whileOldDownloadsAreStillBeingDeleted() {
        val deleting = CountDownLatch(1)
        app.downloads.beforeRemoving = {
            deleting.countDown()
            held.await()
        }
        open()
        composeRule.awaitTheList()
        composeRule.waitUntil(10_000) { deleting.count == 0L }
        assertEquals(DatabaseStatus.Ready, app.container.databaseStatus.value)
    }

    /** The whole update works where the receipts cannot be opened, and their file stays as it is. */
    @Test
    @Config(application = UnusableDatabaseApp::class)
    fun receiptsThatCannotBeOpened_checkByThemselves_andTheUpdateRunsOnTheirScreen() {
        memory.checkedAt = System.currentTimeMillis()
        val files = app.filesDir.walk().toSet()
        open()
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 15_000)
        tapButton("Update")
        composeRule.waitUntil(10_000) { app.downloads.started == listOf(release) }
        app.downloads.state = DownloadState.Failed(isOutOfSpace = true)
        app.downloads.free = 0
        awaitText("Not enough space. Free 99\u00A0MB, then try again.")
        app.downloads.free = Long.MAX_VALUE
        tapButton("Try again")
        composeRule.waitUntil(10_000) { app.downloads.started.size == 2 }
        app.downloads.finish(release.sha256)
        tapButton("Install")
        awaitTheInstaller()
        assertArrayEquals(NOT_A_DATABASE, app.getDatabasePath(ReceiptDatabase.FILE_NAME).readBytes())
        assertEquals("Only the copy made before opening is new", emptyList<File>(), newFiles(files))

        // It asks again whenever the screen comes up, however old the last answer is.
        app.answer = ReleaseAnswer.Unreachable
        val asked = app.questions.get()
        scenario.close()
        composeRule.runOnUiThread { app.container.updater!!.cancelDownload() }
        open()
        composeRule.waitUntil(10_000) { app.questions.get() > asked }
    }

    private fun newFiles(before: Set<File>) = app.filesDir.walk().filter { it.isFile && it !in before }
        .filterNot { it.path.contains("backup") }.toList()

    @Test
    fun aFileFromANewerVersion_checksByItself_andUpdate_goesToTheListsCard() {
        memory.checkedAt = System.currentTimeMillis()
        open()
        composeRule.awaitTheList()
        importAFileFromANewerVersion()
        awaitText("The file was made by a newer version. Update to 0.5.0 (33.0\u00A0MB), then import again.")
        assertEquals(1, app.questions.get())
        tapButton("Update")
        composeRule.onAllNodesWithTag(BackupTestTags.SURFACE).assertCountEquals(0)
        assertCards(1)
        composeRule.onNodeWithTag(ListCardTestTags.TITLE).assertTextEquals("Downloading update")
        composeRule.waitUntil(10_000) { app.downloads.started == listOf(release) }
    }

    private fun importAFileFromANewerVersion() {
        val file = app.docs.uri("newer.zip")
        val items = archiveItems(emptyList())
        val manifest = String(items[1].bytes).replace("\"format_version\": 2", "\"format_version\": 99")
        items[1] = ZipItem("manifest.json", manifest.toByteArray(), false)
        app.docs.file(file).writeBytes(zipBytes(items))
        val picker = tapImport()
        scenario.onActivity { shadowOf(it).receiveResult(picker, Activity.RESULT_OK, Intent().setData(file)) }
    }

    /** No release can update "Echinos Debug", a separate app; offering one would install a second app. */
    @Test
    @Config(application = DebugApp::class)
    fun theDebugApp_neverAsksGitHub_andOffersNoUpdate() {
        assertNull(app.container.updater)
        knowTheUpdate()
        open()
        composeRule.awaitTheList()
        assertCards(0)
        composeRule.onAllNodesWithTag(HomeTestTags.UPDATE_DOT).assertCountEquals(0)
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).assertExists()
        composeRule.onAllNodesWithTag(HomeTestTags.MENU_UPDATE).assertCountEquals(0)
        Espresso.pressBack()

        importAFileFromANewerVersion()
        awaitText("The file was made by a newer version. Update the app, then import again.")
        composeRule.onAllNodesWithTag(UpdateTestTags.BUTTON).assertCountEquals(0)
    }

    @Test
    fun aTapOnTheDownloadNotification_opensTheApp_andNoDatabase() {
        val clicked = Intent(DownloadManager.ACTION_NOTIFICATION_CLICKED).setPackage(app.packageName)
        val receivers = app.packageManager.queryBroadcastReceivers(clicked, PackageManager.MATCH_ALL).map { it.activityInfo.name }
        assertEquals(listOf(DownloadNotificationReceiver::class.java.name), receivers)

        DownloadNotificationReceiver().onReceive(app, clicked)

        val started = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, started.component!!.className)
        assertNull("As the icon's, or Android 11 to 13 open the app a second time", started.`package`)
        assertEquals(DatabaseStatus.Opening, app.container.databaseStatus.value)
        assertFalse(app.getDatabasePath(ReceiptDatabase.FILE_NAME).exists())
        assertEquals(0, app.questions.get())
    }

    private companion object {
        val NOT_A_DATABASE = ByteArray(8192) { 'x'.code.toByte() }
    }
}
