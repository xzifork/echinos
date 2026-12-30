package io.github.xzifork.echinos

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.DatabaseBackup
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.ReceiptSource
import io.github.xzifork.echinos.testutil.awaitTheList
import io.github.xzifork.echinos.testutil.findReceiptByUuid
import io.github.xzifork.echinos.testutil.installV1Fixture
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.noGitHub
import io.github.xzifork.echinos.testutil.pagesOfReceipt
import io.github.xzifork.echinos.testutil.pngBytes
import io.github.xzifork.echinos.testutil.readOnlyUserVersion
import io.github.xzifork.echinos.testutil.registerContentUri
import io.github.xzifork.echinos.testutil.saveScan
import io.github.xzifork.echinos.testutil.scannerOutputFile
import io.github.xzifork.echinos.ui.components.DialogTestTags
import io.github.xzifork.echinos.ui.error.DatabaseErrorTestTags
import io.github.xzifork.echinos.ui.home.HomeTestTags
import io.github.xzifork.echinos.ui.home.HomeViewModel
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The real app: database opened at start, home screen, Scan without Google Play services, a saved receipt in the list,
 * gallery import through the photo picker's activity result, and the database-error screen when a required safety copy
 * fails.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as EchinosApp).container

    private fun string(id: Int) = composeRule.activity.getString(id)

    @Test
    fun opensDatabaseAndShowsEmptyHome() {
        composeRule.awaitTheList()
        assertEquals(DatabaseStatus.Ready, container.databaseStatus.value)
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.home_empty)), timeoutMillis = 10_000)
        composeRule.onNodeWithText(string(R.string.home_title)).assertIsDisplayed()
    }

    @Test
    fun scanTap_withoutGooglePlayServices_showsTheScannerDialog_withoutTheFirstScanHint() {
        composeRule.awaitTheList()
        assertTrue(!container.preferences.scanHintShown)

        // Robolectric has no Google Play services: the hint (about their download) is skipped and the scanner cannot
        // start, so a dialog instead of a crash that says the scanner needs them and points to Photos (updating Google
        // Play services cannot help where they are missing). The same on every tap.
        repeat(2) {
            composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
            composeRule.waitUntilExactlyOneExists(hasText(string(R.string.scan_unavailable_title)), timeoutMillis = 10_000)
            composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
            composeRule.onNodeWithText(string(R.string.scan_unavailable_no_play_services)).assertIsDisplayed()
            composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText(string(R.string.scan_unavailable_title)).fetchSemanticsNodes().isEmpty()
            }
        }
        assertTrue(!container.preferences.scanHintShown)
    }

    @Test
    fun savedReceiptAppearsInTheList() {
        composeRule.awaitTheList()
        runBlocking { container.saveScan(pages = 2) }

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    // --- Gallery import ---

    @Test
    fun importTwoPhotos_theQuestionSurvivesRecreation_andCombineSavesOneReceiptWithBothPages() {
        composeRule.awaitTheList()
        val app = composeRule.activity.application
        val firstBytes = pngBytes(width = 41)
        val secondBytes = jpegBytes(width = 42)
        val first = registerContentUri(app, "main/first", firstBytes)
        val second = registerContentUri(app, "main/second", secondBytes)

        // Photos tap: the photo picker is started (images only, numbered in tap order).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitForIdle()
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull("The photo picker must be started", started)
        assertEquals("android.provider.action.PICK_IMAGES", started.intent.action)
        assertEquals("image/*", started.intent.type)
        assertTrue(started.intent.getBooleanExtra("android.provider.extra.PICK_IMAGES_IN_ORDER", false))

        // The picker returns two photos in ClipData, in tap order.
        val result = Intent().apply {
            clipData = ClipData.newRawUri(null, first).apply { addItem(ClipData.Item(second)) }
        }
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(started.intent, Activity.RESULT_OK, result)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 photos picked").assertIsDisplayed()

        // Rotation: the question is still there.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 photos picked").assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_COMBINE).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
        val row = runBlocking { container.receiptRepository.observeReceiptList().first() }.single()
        assertEquals(ReceiptSource.IMPORT, container.database.findReceiptByUuid(row.uuid)!!.source)
        val pages = container.database.pagesOfReceipt(row.id)
        assertArrayEquals(firstBytes, container.receiptFiles.pageFile(row.uuid, pages[0].fileName).readBytes())
        assertArrayEquals(secondBytes, container.receiptFiles.pageFile(row.uuid, pages[1].fileName).readBytes())
    }

    @Test
    fun noPickerApp_showsTheNoPhotoPickerDialog_andAfterOkASecondTapTriesAgain() {
        composeRule.awaitTheList()
        // Strict like a real phone: an intent that no app resolves throws ActivityNotFoundException.
        shadowOf(composeRule.activity.application).checkActivities(true)
        val title = string(R.string.import_picker_unavailable_title)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 10_000)
        composeRule.onNodeWithText(string(R.string.import_picker_unavailable_message)).assertIsDisplayed()
        // A dialog, not a message that goes away on its own.
        composeRule.mainClock.advanceTimeBy(10_000)
        composeRule.onNodeWithText(title).assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()
        }

        // The guard was reset, so the next tap tries again (and fails the same way).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 10_000)
        assertTrue(runBlocking { container.receiptRepository.observeReceiptList().first() }.isEmpty())
    }

    // --- A safety copy that cannot be made ---

    /**
     * An app that finds a version-1 database at start (so the upgrade needs a safety copy) whose copy fails as
     * [backup] makes it fail, and that records the process-ending call instead of ending the test's process.
     */
    abstract class BackupFailingApp : EchinosApp() {
        var endProcessCalls = 0

        abstract fun backup(context: Context, name: String): DatabaseBackup

        override fun onCreate() {
            installV1Fixture(this, ReceiptDatabase.FILE_NAME)
            super.onCreate()
        }

        override fun createContainer(): AppContainer = AppContainer(
            this,
            buildDatabase = { c, name, hooks -> ReceiptDatabase.build(c, name, hooks, backup = backup(c, name)) },
            askGitHub = noGitHub,
        )

        override fun endProcess() {
            endProcessCalls++
        }
    }

    /** 14.2 MB short of the space the copy needs. */
    class NoSpaceApp : BackupFailingApp() {
        override fun backup(context: Context, name: String) = DatabaseBackup(
            context.getDatabasePath(name),
            File(context.filesDir, DatabaseBackup.BACKUPS_DIR),
            ReceiptDatabase.VERSION,
            usableSpace = { context.getDatabasePath(name).length() + DatabaseBackup.HEADROOM_BYTES - 14_200_000 },
        )
    }

    /** The copy throws an I/O error. */
    class CopyFailsApp : BackupFailingApp() {
        override fun backup(context: Context, name: String) = DatabaseBackup(
            context.getDatabasePath(name),
            File(context.filesDir, DatabaseBackup.BACKUPS_DIR),
            ReceiptDatabase.VERSION,
            copyFile = { _, _ -> throw IOException("forced copy failure") },
        )
    }

    private fun awaitErrorScreenAfterAFailedCopy() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 10_000)
        assertTrue(container.databaseStatus.value is DatabaseStatus.BackupFailed)
        composeRule.onNodeWithText(string(R.string.database_error_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
    }

    @Test
    @Config(application = NoSpaceApp::class)
    fun aCopyWithoutEnoughSpace_showsTheErrorScreenWithTheAmount_andSavesNoScanResult() {
        awaitErrorScreenAfterAFailedCopy()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Free 15\u00A0MB, then close and reopen the app.")

        // A scan result delivered now (to the activity's view model, as the scanner's launcher does) is not saved.
        val page = scannerOutputFile(composeRule.activity, "late_scan.jpg", jpegBytes())
        val homeViewModel = ViewModelProvider(composeRule.activity, HomeViewModel.factory(container))[HomeViewModel::class.java]
        composeRule.runOnUiThread { homeViewModel.onScanFinished(listOf(page)) }
        composeRule.waitForIdle()
        assertTrue("The scanner's output is kept", File(page.path!!).isFile)
        assertTrue(container.receiptFiles.receiptsRoot.list().orEmpty().isEmpty())
        assertEquals(1, readOnlyUserVersion(composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)))
    }

    @Test
    @Config(application = NoSpaceApp::class)
    fun afterAFailedCopy_backAlsoFinishesTheTaskAndEndsTheProcess() {
        awaitErrorScreenAfterAFailedCopy()
        val app = composeRule.activity.application as NoSpaceApp

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()

        assertTrue("The task is finished", composeRule.activity.isFinishing)
        assertEquals(1, app.endProcessCalls)
    }

    @Test
    @Config(application = CopyFailsApp::class)
    fun aCopyThatFails_showsTheCode_andCloseFinishesTheTaskAndEndsTheProcess() {
        awaitErrorScreenAfterAFailedCopy()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Close and reopen the app. If it keeps happening, report code copy-io.")
        val app = composeRule.activity.application as CopyFailsApp
        assertEquals(0, app.endProcessCalls)

        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).performClick()
        composeRule.waitForIdle()

        assertTrue("The task is finished", composeRule.activity.isFinishing)
        assertEquals(1, app.endProcessCalls)
        assertEquals(1, readOnlyUserVersion(composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)))
    }
}
