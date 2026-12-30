package io.github.xzifork.echinos.ui

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.testutil.ScreenshotSamples
import io.github.xzifork.echinos.testutil.ThemeWithFakeImages
import io.github.xzifork.echinos.testutil.captureNotBlank
import io.github.xzifork.echinos.testutil.captureScreen
import io.github.xzifork.echinos.testutil.detailActions
import io.github.xzifork.echinos.testutil.fakeReceiptBitmap
import io.github.xzifork.echinos.testutil.homeActions
import io.github.xzifork.echinos.testutil.updateActions
import io.github.xzifork.echinos.testutil.withImage
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.backup.BackupDialogState
import io.github.xzifork.echinos.ui.backup.BackupSamples
import io.github.xzifork.echinos.ui.backup.BackupSurface
import io.github.xzifork.echinos.ui.detail.DetailSamples
import io.github.xzifork.echinos.ui.detail.DetailStatus
import io.github.xzifork.echinos.ui.detail.EditorTab
import io.github.xzifork.echinos.ui.detail.EditorUi
import io.github.xzifork.echinos.ui.detail.ReceiptDetail
import io.github.xzifork.echinos.ui.detail.ReceiptDetailScreen
import io.github.xzifork.echinos.ui.detail.ReportingUi
import io.github.xzifork.echinos.ui.detail.SharingUi
import io.github.xzifork.echinos.ui.detail.TrashedReceiptInfo
import io.github.xzifork.echinos.ui.error.DatabaseErrorScreen
import io.github.xzifork.echinos.ui.home.HomeMessage
import io.github.xzifork.echinos.ui.home.HomeScreen
import io.github.xzifork.echinos.ui.home.HomeScreenScreenshotTest
import io.github.xzifork.echinos.ui.home.HomeUiState
import io.github.xzifork.echinos.ui.home.receiptListItems
import io.github.xzifork.echinos.ui.home.showHomeMessage
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import io.github.xzifork.echinos.ui.trash.TrashScreen
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The 200 % font set, in light mode (the list also in dark). Every screen follows the "when it does not fit" rules, not
 * a fixed font scale: on this 411 dp phone some things still fit side by side at font scale 2, and that is correct. The
 * font scale is set through the configuration (`@Config(fontScale = 2f)`), not inside the composition, so dialogs and
 * sheets, which are separate windows, are scaled too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7, fontScale = 2f)
class FontScaleScreenshotTest {

    private companion object {
        /**
         * A narrow phone (the same 320 dp width as the narrow tests in HomeScreenTest and ReceiptDetailScreenTest), at a
         * high density so the images stay sharp. At font scale 2 the "when it does not fit" fallbacks show here.
         */
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp-xxhdpi"
        const val NARROW_PHONE_DARK = "en-rUS-w320dp-h640dp-night-xxhdpi"

        /** Narrower still: a small phone with Android's largest display size. */
        const val TINY_PHONE = "en-rUS-w260dp-h560dp-xxhdpi"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var defaultTimeZone: TimeZone
    private lateinit var defaultLocale: Locale

    @Before
    fun setUp() {
        defaultTimeZone = TimeZone.getDefault()
        defaultLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(HomeScreenScreenshotTest.SAMPLE_ZONE))
        Locale.setDefault(Locale.US)
        composeRule.activity.enableEdgeToEdge()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    private fun capture(name: String) = captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    private fun setScreen(content: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap()
        // The ring of "Reading…" turns forever, and only while the clock is paused.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { ThemeWithFakeImages(receiptImage, content) }
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    private fun home(receipts: List<ReceiptRow>, importChoiceCount: Int? = null, menuOpen: Boolean = false) =
        setScreen {
            HomeScreen(
                state = HomeUiState(
                    listItems = receiptListItems(receipts, ScreenshotSamples.lastAdded, ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
                    importChoiceCount = importChoiceCount,
                ),
                actions = homeActions(),
                initialMenuOpen = menuOpen,
            )
        }

    /**
     * Rows grow in height (the thumbnail keeps its width, the note keeps two lines, the stub widens). The app-bar title
     * and the capture bar follow the "when it does not fit" rules: on this 411 dp phone both may still fit.
     */
    @Test
    fun font200_home_list() {
        home(ScreenshotSamples.homeRows)
        capture("font200_home_list")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_home_list_dark() {
        home(ScreenshotSamples.homeRows)
        capture("font200_home_list_dark")
    }

    /** On a narrow phone the capture bar stacks (Photos above, Scan at the bottom) and the title is left out. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_home_list() {
        home(ScreenshotSamples.homeRows)
        capture("font200_narrow_home_list")
    }

    /** "Couldn't save the receipt." stays until its ✕ is tapped; the ✕ keeps its 48 dp beside the wrapped text. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_home_save_failed() {
        val snackbarHostState = SnackbarHostState()
        val resources = composeRule.activity.resources
        // The message has no time limit, so the clock is paused instead of waiting for it to go.
        composeRule.mainClock.autoAdvance = false
        setScreen {
            HomeScreen(
                state = HomeUiState(
                    listItems = receiptListItems(
                        ScreenshotSamples.homeRows,
                        ScreenshotSamples.lastAdded,
                        ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE),
                    ),
                ),
                actions = homeActions(),
                snackbarHostState = snackbarHostState,
            )
            LaunchedEffect(Unit) { snackbarHostState.showHomeMessage(HomeMessage.SaveFailed, resources) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("font200_narrow_home_save_failed")
    }

    /** Every "?" beside a day, and a missing total, at 200 %. */
    @Test
    fun font200_home_marks() {
        home(ScreenshotSamples.markedRowsOfOctober())
        capture("font200_home_marks")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_home_marks_dark() {
        home(ScreenshotSamples.markedRowsOfOctober())
        capture("font200_home_marks_dark")
    }

    @Test
    fun font200_home_empty() {
        home(emptyList())
        capture("font200_home_empty")
    }

    @Test
    fun font200_home_import_choice() {
        home(ScreenshotSamples.homeRows, importChoiceCount = 5)
        captureScreen("font200_home_import_choice")
    }

    @Test
    fun font200_home_menu() {
        home(ScreenshotSamples.homeRows, menuOpen = true)
        captureScreen("font200_home_menu")
    }

    /** "Empty trash" keeps its label; the title "Trash" is left out only if it does not fit. */
    @Test
    fun font200_trash_list() {
        trash()
        capture("font200_trash_list")
    }

    private fun trash() = setScreen {
        TrashScreen(
            rows = ScreenshotSamples.trashRows,
            restoringIds = emptySet(),
            isEmptying = false,
            showEmptyTrashDialog = false,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
        )
    }

    /** On a narrow phone the title "Trash" does not fit beside "Empty trash": it is left out, the label is kept. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_trash_list() {
        trash()
        capture("font200_narrow_trash_list")
    }

    private fun detail(
        receipt: ReceiptDetail,
        trash: TrashedReceiptInfo? = null,
        showMoveToTrashDialog: Boolean = false,
        editor: EditorUi? = null,
        pagesToSave: Int? = null,
        isSavingToGallery: Boolean = false,
        reporting: ReportingUi? = null,
    ) = setScreen {
        ReceiptDetailScreen(
            receipt = remember { receipt.withImage(fakeReceiptBitmap()) },
            isWriting = false,
            trash = trash,
            showMoveToTrashDialog = showMoveToTrashDialog,
            editor = editor,
            sharing = SharingUi(pagesToSave = pagesToSave, isSavingToGallery = isSavingToGallery),
            reporting = reporting,
            actions = detailActions(),
        )
    }

    /** The values, the note, Edit and Share; "Move to trash" keeps its label. */
    @Test
    fun font200_detail() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_detail")
    }

    /** With a long note: the strip takes at most 60 % of the screen and its text scrolls; Edit stays. */
    @Test
    fun font200_detail_long_note() {
        detail(DetailSamples.withLongNote.copy(note = DetailSamples.longNote))
        capture("font200_detail_long_note")
    }

    /**
     * Where Edit, "To gallery" and Share do not fit on one row at font scale 2, they stack in the row's order,
     * all at the start.
     */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_narrow_detail")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_long_note() {
        detail(DetailSamples.withLongNote.copy(note = DetailSamples.longNote))
        capture("font200_narrow_detail_long_note")
    }

    /** Narrower still (260 dp, a small phone with Android's largest display size): the same stack, nothing clipped. */
    @Test
    @Config(qualifiers = TINY_PHONE)
    fun font200_tiny_detail() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_tiny_detail")
    }

    /** In the trash: the banner stands first, and the text scrolls above Restore. */
    @Test
    @Config(qualifiers = TINY_PHONE)
    fun font200_tiny_detail_trashed() {
        detail(DetailSamples.withLongNote, trash = DetailSamples.inTrash)
        capture("font200_tiny_detail_trashed")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_trashed() {
        detail(DetailSamples.withLongNote, trash = DetailSamples.inTrash)
        capture("font200_narrow_detail_trashed")
    }

    /** The date's link wraps below it, as the total goes below the merchant where they do not fit side by side. */
    @Test
    fun font200_detail_check_total() {
        detail(DetailSamples.unsure)
        capture("font200_detail_check_total")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_page_failed() {
        detail(DetailSamples.pageFailed)
        capture("font200_narrow_detail_page_failed")
    }

    @Test
    fun font200_detail_needs_play_services() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("font200_detail_needs_play_services")
    }

    @Test
    fun font200_edit_total() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL))
        capture("font200_edit_total")
    }

    @Test
    fun font200_edit_date() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE))
        capture("font200_edit_date")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_total() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount)
        capture("font200_narrow_edit_total")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_note() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("font200_narrow_edit_note")
    }

    @Test
    fun font200_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_edit_changed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_edit_changed_dark")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_narrow_edit_changed_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun font200_narrow_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_narrow_edit_changed_dark")
    }

    @Test
    fun font200_currency_list() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("font200_currency_list")
    }

    /** "Save 2 pages to gallery?" at 200 % on a narrow phone: the title wraps; the buttons stay reachable. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_save_question_dialog() {
        detail(DetailSamples.scanTwoPages, pagesToSave = 2)
        captureScreen("font200_narrow_save_question_dialog")
    }

    /** "Saving…" with its spinner at 200 % on a narrow phone. The spinner turns forever, so the clock is paused. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_saving_dialog() {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.scanTwoPages, isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen("font200_narrow_saving_dialog")
    }

    /** "Report mistake" moves below its question. */
    @Test
    fun font200_detail_corrected() {
        detail(DetailSamples.corrected)
        capture("font200_detail_corrected")
    }

    /** The note scrolls; "Report mistake" and the buttons stay. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_corrected_with_note() {
        detail(DetailSamples.correctedWithNote)
        capture("font200_narrow_detail_corrected_with_note")
    }

    @Test
    fun font200_report_question_dialog() {
        detail(DetailSamples.corrected, reporting = ReportingUi.QUESTION)
        captureScreen("font200_report_question_dialog")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_report_question_two_pages_dialog() {
        detail(DetailSamples.scanTwoPages.copy(canReport = true), reporting = ReportingUi.QUESTION)
        captureScreen("font200_narrow_report_question_two_pages_dialog")
    }

    @Test
    fun font200_no_mail_app_dialog() {
        detail(DetailSamples.corrected, reporting = ReportingUi.NO_MAIL_APP)
        captureScreen("font200_no_mail_app_dialog")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_preparing_report() {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.corrected, reporting = ReportingUi.PREPARING)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen("font200_narrow_preparing_report")
    }

    /**
     * What the dialog's fit rule produces on this 411 dp phone ("Cancel" and "Move to trash" may still fit side by
     * side); the stacked case is proved on a narrow phone in ReceiptDetailScreenTest.
     */
    @Test
    fun font200_move_to_trash_dialog() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("font200_move_to_trash_dialog")
    }

    /** On a narrow phone the buttons do not fit side by side: "Move to trash" on top, "Cancel" below it. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_move_to_trash_dialog() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("font200_narrow_move_to_trash_dialog")
    }

    private fun backupSurface(state: BackupDialogState) =
        setScreen { BackupSurface(state = state, onCancel = {}, onDone = {}) }

    /** The import's stages and amount wrap, never cut; Cancel stays at the bottom. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_import_progress() {
        backupSurface(BackupSamples.importProgress)
        capture("font200_narrow_import_progress")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_export_failed() {
        backupSurface(BackupSamples.exportFailed)
        capture("font200_narrow_export_failed")
    }

    @Test
    fun font200_export_done() {
        backupSurface(BackupSamples.exportDone)
        capture("font200_export_done")
    }

    @Test
    fun font200_import_done() {
        backupSurface(BackupSamples.importDone)
        capture("font200_import_done")
    }

    /** Every state of export and import at 200 %, so their corresponding states can be compared side by side. */
    @Test
    fun font200_export_reading() {
        backupSurface(BackupSamples.exportReading)
        capture("font200_export_reading")
    }

    @Test
    fun font200_export_progress() {
        backupSurface(BackupSamples.exportProgress)
        capture("font200_export_progress")
    }

    @Test
    fun font200_export_cancelled() {
        backupSurface(BackupSamples.exportCancelled)
        capture("font200_export_cancelled")
    }

    @Test
    fun font200_export_failed() {
        backupSurface(BackupSamples.exportFailed)
        capture("font200_export_failed")
    }

    @Test
    fun font200_import_reading() {
        backupSurface(BackupSamples.importReading)
        captureScreen("font200_import_reading")
    }

    @Test
    fun font200_import_preview() {
        backupSurface(BackupSamples.importPreview)
        capture("font200_import_preview")
    }

    @Test
    fun font200_import_preview_nothing() {
        backupSurface(BackupSamples.importPreviewNothing)
        capture("font200_import_preview_nothing")
    }

    @Test
    fun font200_import_checking() {
        backupSurface(BackupSamples.importChecking)
        capture("font200_import_checking")
    }

    @Test
    fun font200_import_progress() {
        backupSurface(BackupSamples.importProgress)
        capture("font200_import_progress")
    }

    @Test
    fun font200_import_cancelled() {
        backupSurface(BackupSamples.importCancelled)
        capture("font200_import_cancelled")
    }

    @Test
    fun font200_import_error_newer() {
        backupSurface(BackupSamples.errorNewer)
        capture("font200_import_error_newer")
    }

    @Test
    fun font200_import_error_no_space() {
        backupSurface(BackupSamples.errorNoSpace)
        capture("font200_import_error_no_space")
    }

    /** On a narrow phone at 200 % the preview's Cancel and Import still fit side by side, neither cut. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_import_preview() {
        backupSurface(BackupSamples.importPreview)
        capture("font200_narrow_import_preview")
    }

    /** The content scrolls and "Close app" stays at the bottom. */
    @Test
    fun font200_database_backup_failed() {
        composeRule.setContent {
            EchinosTheme {
                DatabaseErrorScreen(updateActions(), failure = DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO))
            }
        }
        composeRule.waitForIdle()
        capture("font200_database_backup_failed")
    }
}
