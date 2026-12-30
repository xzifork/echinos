package io.github.xzifork.echinos.ui.detail

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.AppPreferences
import io.github.xzifork.echinos.data.GallerySaveResult
import io.github.xzifork.echinos.data.LineReconstruction
import io.github.xzifork.echinos.data.PageRecognition
import io.github.xzifork.echinos.data.PageWords
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptRepository
import io.github.xzifork.echinos.data.ReceiptSource
import io.github.xzifork.echinos.data.ReceiptStager
import io.github.xzifork.echinos.data.ReceiptWithPages
import io.github.xzifork.echinos.data.TrashedRef
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import io.github.xzifork.echinos.testutil.clearFileProviderRootCache
import io.github.xzifork.echinos.testutil.findReceiptByUuid
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.mistakeReports
import io.github.xzifork.echinos.testutil.pagesOfReceipt
import io.github.xzifork.echinos.testutil.scannerOutputFile
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * "Report mistake" on the receipt screen with the real view model, files, settings and database: what the mail app gets,
 * when the line shows, and what the screen says when it can't be done.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptReportTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = composeRule.activity.applicationContext

    /** Tue, Nov 3, 2026, 7:10 PM in Los Angeles: every receipt here is saved at this time. */
    private val clock = Clock.fixed(Instant.parse("2026-11-04T03:10:00Z"), ZoneId.of("America/Los_Angeles"))
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var repository: ReceiptRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val started = mutableListOf<Intent>()
    private var startActivity: (Intent) -> Unit = { started += it }

    private var wordsOf: suspend (ReceiptWithPages) -> Map<Int, PageWords> = { row ->
        row.pages.associate { it.pageIndex to PageWords(listOf(word("Milk${it.pageIndex}")), 40, 60) }
    }

    @Before
    fun setUp() {
        clearFileProviderRootCache()
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
        repository = ReceiptRepository(database.receiptDao(), files, ReceiptStager(files, context.contentResolver), clock)
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    private fun word(text: String) =
        LineReconstruction.Word(text, floatArrayOf(2f, 2f, 22f, 2f, 22f, 8f, 2f, 8f), 0.5f)

    private class Saved(val id: Long, val uuid: String, val pageFiles: List<File>)

    /** A receipt that was read; by default its unsure total 171.02 was corrected to 182.64. */
    private fun save(
        pages: Int = 1,
        values: String = "extracted_total = '171.02', extracted_total_unsure = 1, manual_total = '182.64'",
    ): Saved = runBlocking {
        val uris = (0 until pages).map { scannerOutputFile(context, "report_$it.jpg", jpegBytes(color = 0xFF000000.toInt() + it)) }
        val uuid = repository.createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        val db = database.openHelper.writableDatabase
        db.execSQL("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION}, note = 'My secret note', $values WHERE id = $id")
        db.execSQL(
            "UPDATE receipt_pages SET ocr_status = 'done', ocr_text = 'Milk', " +
                "ocr_version = ${PageRecognition.READING_VERSION} WHERE receipt_id = $id",
        )
        Saved(id, uuid, database.pagesOfReceipt(id).map { files.pageFile(uuid, it.fileName) })
    }

    private fun viewModel(id: Long, mode: DetailMode = DetailMode.ACTIVE, handle: SavedStateHandle = SavedStateHandle()) =
        ReceiptDetailViewModel(
            receiptId = id,
            mode = mode,
            repository = repository,
            receiptFiles = files,
            clock = clock,
            savedStateHandle = handle,
            writeScope = scope,
            onLoadFailed = {},
            saveToGallery = { GallerySaveResult.Failed },
            // New preferences each time, as after a restart.
            reports = mistakeReports(context, AppPreferences(context)) { wordsOf(it) },
        )

    private var shown: ReceiptDetailViewModel? by mutableStateOf(null)

    private fun show(viewModel: ReceiptDetailViewModel): ReceiptDetailViewModel {
        val first = shown == null
        composeRule.runOnUiThread { shown = viewModel }
        if (first) {
            composeRule.setContent {
                EchinosTheme {
                    shown?.let { current ->
                        key(current) {
                            ReceiptDetailRoute(viewModel = current, onClose = {}, startActivity = { startActivity(it) })
                        }
                    }
                }
            }
        }
        waitFor(ReceiptDetailTestTags.INFO_STRIP)
        return viewModel
    }

    /** An app with the filters real mail apps have: a mail address without a type, and files of every type. */
    private fun installMailApp(
        name: String = "mail",
        takesAddress: Boolean = true,
        takesFiles: Boolean = true,
        activity: String = "Compose",
    ) {
        val component = ComponentName("com.example.$name", "com.example.$name.$activity")
        fun filter(action: String, data: IntentFilter.() -> Unit) = shadowOf(context.packageManager).addIntentFilterForActivity(
            component,
            IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                data()
            },
        )
        shadowOf(context.packageManager).addActivityIfNotPresent(component)
        if (takesAddress) filter(Intent.ACTION_SENDTO) { addDataScheme("mailto") }
        if (takesFiles) filter(Intent.ACTION_SEND_MULTIPLE) { addDataType("*/*") }
    }

    private fun waitFor(tag: String) = composeRule.waitUntilExactlyOneExists(hasTestTag(tag), timeoutMillis = 10_000)

    private fun waitForText(id: Int) =
        composeRule.waitUntilExactlyOneExists(hasText(composeRule.activity.getString(id)), timeoutMillis = 10_000)

    private fun isShown(tag: String): Boolean {
        composeRule.waitForIdle()
        return composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    /** Taps [tag]; a dialog's buttons ignore taps for a moment after it appears. */
    private fun tap(tag: String) {
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
    }

    /** Taps up to the mail app and returns what it was started with. */
    private fun openMailApp(): Intent {
        val before = started.size
        tap(ReceiptDetailTestTags.REPORT)
        tap(ReceiptDetailTestTags.REPORT_CONFIRM)
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            started.size > before
        }
        return started.last()
    }

    private fun Intent.streams(): List<Uri> = getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!

    private fun read(uri: Uri): ByteArray = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun nameOf(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
            it.moveToFirst()
            it.getString(0)
        }

    // --- What the mail app gets ---

    private fun assertOpensAndLendsItsFiles(mail: Intent) {
        assertNotNull("Android finds the app", mail.resolveActivity(context.packageManager))
        assertEquals(listOf("echinos@agentmail.to"), mail.getStringArrayExtra(Intent.EXTRA_EMAIL)!!.toList())
        assertEquals("Read only", Intent.FLAG_GRANT_READ_URI_PERMISSION, mail.flags)
        val lent = mail.clipData!!
        assertEquals("Every URI is lent", mail.streams(), (0 until lent.itemCount).map { lent.getItemAt(it).uri })
    }

    @Test
    fun theMail_opensTheOneMailApp_withTheTextTheStoredPicturesAndTheFile() {
        installMailApp(takesAddress = false, activity = "AttachToChat")
        installMailApp()
        installMailApp("notes", takesAddress = false)
        val saved = save(pages = 2)
        show(viewModel(saved.id))

        val mail = openMailApp()

        assertEquals(Intent.ACTION_SEND_MULTIPLE, mail.action)
        assertEquals(ComponentName("com.example.mail", "com.example.mail.Compose"), mail.component)
        assertOpensAndLendsItsFiles(mail)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        assertEquals("Misread receipt, Echinos Debug $version", mail.getStringExtra(Intent.EXTRA_SUBJECT))
        val text = mail.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.startsWith("Total: 171.02? → 182.64\n\nYou can add a message here:\n"))

        val streams = mail.streams()
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-2.jpg", "receipt-2026-11-03-1910-page-2-of-2.jpg", "receipt-2026-11-03-1910.txt"),
            streams.map(::nameOf),
        )
        saved.pageFiles.forEachIndexed { i, file -> assertArrayEquals(file.readBytes(), read(streams[i])) }
        assertEquals("text/plain", context.contentResolver.getType(streams.last()))
        val file = read(streams.last()).decodeToString()
        assertTrue(file, "#V app 40 60 0\nMilk0\u00012.0 2.0 22.0 2.0 22.0 8.0 2.0 8.0\u00010.5\n" in file && "Milk1" in file)
        assertFalse("The note stays on the phone", "secret" in file + text)
        assertFalse("No internal numbers", saved.uuid in file)
    }

    @Test
    fun severalMailApps_areOfferedInAndroidsList_andOnlyThey() {
        installMailApp("one")
        installMailApp("two")
        installMailApp("three")
        installMailApp("notes", takesAddress = false)
        installMailApp("addresses", takesFiles = false)
        show(viewModel(save().id))

        val list = openMailApp()

        assertEquals(Intent.ACTION_CHOOSER, list.action)
        val mails = listOf(list.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!) +
            list.getParcelableArrayExtra(Intent.EXTRA_ALTERNATE_INTENTS, Intent::class.java)!!
        assertEquals(setOf("com.example.one", "com.example.two", "com.example.three"), mails.map { it.`package` }.toSet())
        assertEquals(3, mails.size)
        mails.forEach { mail ->
            assertOpensAndLendsItsFiles(mail)
            assertEquals(2, mail.streams().size)
        }
    }

    @Test
    fun aMailApp_thatTakesFilesInAnotherActivity_isOpenedToo() {
        installMailApp(takesFiles = false)
        installMailApp(takesAddress = false, activity = "Attach")
        show(viewModel(save().id))

        val mail = openMailApp()

        assertEquals("com.example.mail", mail.`package`)
        assertEquals("com.example.mail.Attach", mail.resolveActivity(context.packageManager)!!.className)
    }

    @Test
    fun aMissedAnEmptiedAndAnUnreadablePage_areInTheMail() {
        installMailApp()
        val saved = save(pages = 2, values = "manual_merchant = 'City Hardware', extracted_date = '2026-11-02', manual_date = ''")
        assertTrue(saved.pageFiles[0].delete())
        wordsOf = { emptyMap() }
        show(viewModel(saved.id))

        val mail = openMailApp()

        val text = mail.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.startsWith("Merchant: not found → City Hardware\nDate: 2026-11-02 → none\n\n"))
        assertEquals(listOf("receipt-2026-11-03-1910-page-2-of-2.jpg", "receipt-2026-11-03-1910.txt"), mail.streams().map(::nameOf))
        assertEquals(2, Regex("#V app 1 1 0\n#E ").findAll(read(mail.streams().last()).decodeToString()).count())
    }

    // --- When the line shows ---

    @Test
    fun onceTheMailAppCoveredTheApp_theLineIsGone_alsoAfterARestart_untilAValueIsCorrectedAgain() {
        installMailApp()
        val saved = save(values = "extracted_merchant = 'CITY HARDWARE', extracted_total = '171.02', manual_total = '182.64'")
        val viewModel = show(viewModel(saved.id))

        openMailApp()
        assertTrue("Android may still ask which mail app", isShown(ReceiptDetailTestTags.REPORT_LINE))
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitUntil(10_000) { !isShown(ReceiptDetailTestTags.REPORT_LINE) }
        show(viewModel(saved.id))
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_LINE))

        edit(EditorTab.NOTE, "Another note")
        assertFalse("A note corrects nothing", isShown(ReceiptDetailTestTags.REPORT_LINE))
        edit(EditorTab.MERCHANT, "City-Hardware")
        assertFalse("Nor does another spelling", isShown(ReceiptDetailTestTags.REPORT_LINE))
        edit(EditorTab.TOTAL, "182.65")
        waitFor(ReceiptDetailTestTags.REPORT_LINE)
        assertFalse(viewModel.reporting.isActive)
    }

    private fun edit(tab: EditorTab, text: String) {
        val viewModel = shown!!
        composeRule.runOnUiThread { viewModel.onEditClick(tab) }
        waitFor(ReceiptDetailTestTags.EDITOR)
        composeRule.runOnUiThread {
            viewModel.onEditorTextChange(text)
            viewModel.onEditSave()
        }
        waitFor(ReceiptDetailTestTags.INFO_STRIP)
    }

    @Test
    fun backFromTheListOfMailApps_theLineStays() {
        installMailApp()
        val saved = save()
        val viewModel = show(viewModel(saved.id))

        openMailApp()
        // The list covers only a part of the app, which is paused, not stopped.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertTrue(isShown(ReceiptDetailTestTags.REPORT_LINE))
        assertFalse(viewModel.reporting.isActive)
    }

    @Test
    fun aReportedReceipt_thatWasDeletedAndComesBackFromABackup_isNotOfferedAgain() {
        val saved = save()
        AppPreferences(context).setReported(saved.uuid, true)
        runBlocking {
            repository.moveToTrash(saved.id)
            val deletedAt = database.findReceiptByUuid(saved.uuid)!!.deletedAt!!
            repository.deletePermanently(listOf(TrashedRef(saved.id, deletedAt)))
        }
        assertNull(database.findReceiptByUuid(saved.uuid))
        val back = save()
        assertTrue(files.receiptDir(back.uuid).renameTo(files.receiptDir(saved.uuid)))
        database.openHelper.writableDatabase.execSQL("UPDATE receipts SET uuid = '${saved.uuid}' WHERE id = ${back.id}")

        show(viewModel(back.id))

        assertFalse(isShown(ReceiptDetailTestTags.REPORT_LINE))
    }

    @Test
    fun theLine_isNotOfferedInTheTrash_whileThePagesAreRead_orWithoutAMistake() {
        val trashed = save()
        runBlocking { repository.moveToTrash(trashed.id) }
        show(viewModel(trashed.id, DetailMode.TRASHED))
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_LINE))

        val unread = save()
        database.openHelper.writableDatabase.execSQL("UPDATE receipt_pages SET ocr_version = 0 WHERE receipt_id = ${unread.id}")
        show(viewModel(unread.id))
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_LINE))

        val right = save(values = "extracted_total = '171.02', extracted_total_unsure = 1, manual_total = '171.02'")
        show(viewModel(right.id))
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_LINE))
    }

    // --- When it can't be done ---

    @Test
    fun withoutAMailAppThatTakesFiles_theTapSaysSo_andAsksNothing() {
        installMailApp(takesFiles = false)
        installMailApp("notes", takesAddress = false)
        show(viewModel(save().id))

        tap(ReceiptDetailTestTags.REPORT)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.NO_MAIL_APP_DIALOG).assertIsDisplayed()
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_QUESTION_DIALOG))
        tap(ReceiptDetailTestTags.NO_MAIL_APP_OK)
        assertFalse(isShown(ReceiptDetailTestTags.NO_MAIL_APP_DIALOG))
        assertTrue(isShown(ReceiptDetailTestTags.REPORT_LINE))
    }

    @Test
    fun aMailAppThatRefuses_aFullPhone_andALostPage_eachSaySo_andTheLineStays() {
        installMailApp()
        val saved = save()
        val viewModel = show(viewModel(saved.id))

        fun assertFails(message: Int = R.string.report_failed) {
            tap(ReceiptDetailTestTags.REPORT)
            tap(ReceiptDetailTestTags.REPORT_CONFIRM)
            waitForText(message)
            if (message == R.string.no_space_title) tap(ReceiptDetailTestTags.SAVE_NO_SPACE_OK)
            assertTrue(isShown(ReceiptDetailTestTags.REPORT_LINE))
            assertFalse(viewModel.reporting.isActive)
            composeRule.waitUntil(20_000) {
                composeRule.mainClock.advanceTimeBy(1_000)
                viewModel.reporting.message == null
            }
        }
        startActivity = { throw ActivityNotFoundException() }
        assertFails()
        startActivity = { throw SecurityException() }
        assertFails()
        startActivity = { started += it }
        val words = wordsOf
        wordsOf = { throw IOException("write failed: ENOSPC (No space left on device)") }
        assertFails(R.string.no_space_title)
        wordsOf = words
        assertTrue(saved.pageFiles.single().delete())
        assertFails(R.string.share_no_images)
        assertEquals(0, started.size)
    }

    @Test
    fun cancelWhilePreparing_opensNothing() {
        installMailApp()
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        wordsOf = {
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val viewModel = show(viewModel(save().id))

        tap(ReceiptDetailTestTags.REPORT)
        tap(ReceiptDetailTestTags.REPORT_CONFIRM)
        waitFor(ReceiptDetailTestTags.REPORT_PREPARING_DIALOG)
        runBlocking { entered.await() }
        tap(ReceiptDetailTestTags.REPORT_CANCEL)
        runBlocking { cancelled.await() }

        assertFalse(isShown(ReceiptDetailTestTags.REPORT_PREPARING_DIALOG))
        assertTrue(isShown(ReceiptDetailTestTags.REPORT_LINE))
        assertEquals(0, started.size)
        assertNull(viewModel.reporting.message)
        assertFalse(viewModel.reporting.isActive)
    }

    @Test
    fun aDoubleTap_opensTheMailAppOnce_andNothingElseStartsMeanwhile() {
        installMailApp()
        val viewModel = show(viewModel(save().id))
        tap(ReceiptDetailTestTags.REPORT)

        composeRule.runOnUiThread {
            viewModel.reporting.onReportClick(hasMailApp = true)
            viewModel.reporting.onConfirm()
            viewModel.reporting.onConfirm()
            viewModel.onEditClick()
            viewModel.onMoveToTrashClick()
        }
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            started.isNotEmpty()
        }
        composeRule.runOnUiThread { viewModel.reporting.onReportClick(hasMailApp = true) }
        composeRule.waitForIdle()

        assertEquals(1, started.size)
        assertNull(viewModel.editor)
        assertFalse(viewModel.isMoveToTrashDialogOpen)
        assertFalse(viewModel.reporting.isQuestionOpen)
    }

    // --- "Who sees it" ---

    @Test
    fun whoSeesIt_opensThePage_andTheQuestionIsStillOpen_alsoAfterThePhoneWasTurned() {
        installMailApp()
        val handle = SavedStateHandle()
        val saved = save()
        show(viewModel(saved.id, handle = handle))
        tap(ReceiptDetailTestTags.REPORT)

        tap(ReceiptDetailTestTags.REPORT_WHO_SEES_IT)

        val page = shadowOf(context as Application).nextStartedActivity ?: shadowOf(composeRule.activity).nextStartedActivity
        assertNotNull(page)
        assertEquals("https://github.com/xzifork/echinos/blob/main/PRIVACY.md", page.dataString)
        show(viewModel(saved.id, handle = handle))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.REPORT_QUESTION_DIALOG).assertIsDisplayed()
    }

    @Test
    fun whoSeesIt_withoutABrowser_saysSo() {
        installMailApp()
        show(viewModel(save().id))
        tap(ReceiptDetailTestTags.REPORT)
        shadowOf(context as Application).checkActivities(true)

        tap(ReceiptDetailTestTags.REPORT_WHO_SEES_IT)

        waitForText(R.string.report_no_browser)
        assertFalse(isShown(ReceiptDetailTestTags.REPORT_QUESTION_DIALOG))
        assertTrue(isShown(ReceiptDetailTestTags.REPORT_LINE))
    }
}
