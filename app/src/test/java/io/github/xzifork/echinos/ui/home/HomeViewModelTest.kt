package io.github.xzifork.echinos.ui.home

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.AppPreferences
import io.github.xzifork.echinos.data.PageText
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.ReceiptEdit
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptRepository
import io.github.xzifork.echinos.data.ReceiptSource
import io.github.xzifork.echinos.data.ReceiptStager
import io.github.xzifork.echinos.data.TrashedRef
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import io.github.xzifork.echinos.testutil.DelegatingReceiptDao
import io.github.xzifork.echinos.testutil.HookedReceiptFiles
import io.github.xzifork.echinos.testutil.allPages
import io.github.xzifork.echinos.testutil.allReceipts
import io.github.xzifork.echinos.testutil.avifBytes
import io.github.xzifork.echinos.testutil.filesBelow
import io.github.xzifork.echinos.testutil.findReceiptByUuid
import io.github.xzifork.echinos.testutil.gifBytes
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.pagesOfReceipt
import io.github.xzifork.echinos.testutil.pngBytes
import io.github.xzifork.echinos.testutil.pngSignatureWithGarbage
import io.github.xzifork.echinos.testutil.registerContentUri
import io.github.xzifork.echinos.testutil.scannerOutputFile
import io.github.xzifork.echinos.testutil.updateNote
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.STOP_TIMEOUT_MS
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPausedLooper

@RunWith(AndroidJUnit4::class)
class HomeViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var preferences: AppPreferences
    private lateinit var saveScope: CoroutineScope

    /** Holds a running save between the file move and the insert while the test checks `isSaving`. */
    private var saveGate: CountDownLatch? = null

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = HookedReceiptFiles(context, afterCommit = { saveGate?.await(10, TimeUnit.SECONDS) })
        preferences = AppPreferences(context)
        saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    /** Releases sources that block while they are read. */
    private val releases = mutableListOf<CountDownLatch>()

    @After
    fun tearDown() {
        releases.forEach { it.countDown() }
        saveGate?.countDown()
        saveScope.cancel()
        shownMessages.keys.forEach { it.viewModelScope.cancel() }
        // Nothing this test started may still run when its database closes or the next test starts.
        runMainUntil("the test's coroutines to end") {
            Unit.takeIf {
                saveScope.coroutineContext.job.isCompleted &&
                    shownMessages.keys.all { it.viewModelScope.coroutineContext.job.isCompleted }
            }
        }
        database.close()
    }

    private fun repository(
        clock: Clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        isDatabaseFailed: () -> Boolean = { false },
    ) = ReceiptRepository(
        dao = database.receiptDao(),
        files = files,
        stager = ReceiptStager(files, context.contentResolver),
        clock = clock,
        isDatabaseFailed = isDatabaseFailed,
    )

    private fun viewModel(repository: ReceiptRepository = repository(), handle: SavedStateHandle = SavedStateHandle()) =
        observe(HomeViewModel(repository, files, preferences, saveScope, onListLoadFailed = {}, savedStateHandle = handle))

    /*
     * Threads as in the app: the test thread is the main thread, and Dispatchers.Main is the real main looper (not
     * replaced by a test dispatcher). So everything the view model does on the main thread runs on the test thread,
     * in order: what background threads (saves, Room queries) hand to the main thread waits in the main looper until
     * the helpers below run it. A state read after the main looper has run reflects every call made before it.
     */

    /** The messages each view model of this test has shown and the test has not taken yet, oldest first. */
    private val shownMessages = mutableMapOf<HomeViewModel, ArrayDeque<HomeMessage>>()

    /** Collects [vm]'s state and messages on the main thread, as the Home screen does. */
    private fun observe(vm: HomeViewModel): HomeViewModel {
        val shown = ArrayDeque<HomeMessage>().also { shownMessages[vm] = it }
        vm.viewModelScope.launch { vm.uiState.collect {} }
        vm.viewModelScope.launch { vm.messages.collect { shown += it } }
        return vm
    }

    private val mainLooper get() = shadowOf(Looper.getMainLooper()) as ShadowPausedLooper

    /** Runs what background threads hand to the main thread until [result] is not null; fails after 10 s. */
    private fun <T : Any> runMainUntil(what: String, result: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            mainLooper.idle()
            result()?.let { return it }
            val leftMillis = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (leftMillis <= 0) throw AssertionError("Timed out waiting for $what")
            mainLooper.poll(leftMillis)
        }
    }

    private fun HomeViewModel.awaitState(predicate: (HomeUiState) -> Boolean): HomeUiState =
        runMainUntil("the state") { uiState.value.takeIf(predicate) }

    /** The state the screen shows now, once the main thread has run what was handed to it. */
    private fun HomeViewModel.currentState(): HomeUiState {
        mainLooper.idle()
        return uiState.value
    }

    private fun page(name: String): Uri = scannerOutputFile(context, name, jpegBytes())

    @Test
    fun listFlowsFromDatabase_newestFirst_withThumbnailAndPageCount() {
        val older = repository(Clock.fixed(Instant.parse("2026-11-20T09:00:00Z"), ZoneOffset.UTC))
        val newer = repository(Clock.fixed(Instant.parse("2026-11-27T18:30:00Z"), ZoneOffset.UTC))
        val olderUuid = runBlocking { older.createReceipt(listOf(page("o.jpg")), "scan") }
        val newerUuid = runBlocking { newer.createReceipt(listOf(page("n0.jpg"), page("n1.jpg"), page("n2.jpg")), "scan") }
        val vm = viewModel()

        val rows = vm.awaitState { it.receipts?.size == 2 }.receipts!!

        assertEquals(
            listOf(Instant.parse("2026-11-27T18:30:00Z"), Instant.parse("2026-11-20T09:00:00Z")).map { it.toEpochMilli() },
            rows.map { it.addedAtMillis },
        )
        assertEquals(listOf(3, 1), rows.map { it.pageCount })
        val newerFirstPage = runBlocking {
            database.pagesOfReceipt(database.findReceiptByUuid(newerUuid)!!.id).first { it.pageIndex == 0 }
        }
        assertEquals(files.pageFile(newerUuid, newerFirstPage.fileName), rows[0].thumbnail)
        assertEquals(files.receiptDir(olderUuid), rows[1].thumbnail!!.parentFile)
        assertTrue(rows.all { it.thumbnail!!.isFile })
    }

    @Test
    fun thumbnailPathThatThrowsIoException_showsNoThumbnail_andDoesNotFailTheDatabase() {
        runBlocking { repository().createReceipt(listOf(page("io.jpg")), "scan") }
        val throwingFiles = object : ReceiptFiles(context.filesDir, context.cacheDir) {
            override fun pageFile(uuid: String, fileName: String): File = throw IOException("canonicalFile failed")
        }
        var listLoadFailures = 0
        val vm = observe(
            HomeViewModel(repository(), throwingFiles, preferences, saveScope, onListLoadFailed = { listLoadFailures++ }),
        )

        val state = vm.awaitState { it.receipts != null || it.loadFailed }

        assertFalse(state.loadFailed)
        assertEquals(0, listLoadFailures)
        assertNull(state.receipts!!.single().thumbnail)
    }

    @Test
    fun rowsCarryTheNote() {
        val repo = repository()
        val withNote = runBlocking { repo.createReceipt(listOf(page("with.jpg")), "scan") }
        runBlocking { repo.createReceipt(listOf(page("without.jpg")), "scan") }
        runBlocking { repo.updateNote(database.findReceiptByUuid(withNote)!!.id, "  Lunch\nwith the team ") }
        val vm = viewModel(repo)

        val rows = vm.awaitState { state -> state.receipts?.any { it.note != null } == true }.receipts!!

        assertEquals(2, rows.size)
        val withNoteId = database.findReceiptByUuid(withNote)!!.id
        assertEquals("Lunch\nwith the team", rows.single { it.id == withNoteId }.note)
        assertNull(rows.single { it.id != withNoteId }.note)
    }

    @Test
    fun emptyDatabase_givesEmptyList() {
        val state = viewModel().awaitState { it.receipts != null }
        assertEquals(emptyList<ReceiptRow>(), state.receipts)
        assertFalse(state.isSaving)
        assertFalse(state.loadFailed)
    }

    @Test
    fun scanFinished_savesInBackground_andIsSavingToggles() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts == emptyList<ReceiptRow>() }
        saveGate = CountDownLatch(1)

        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(page("a.jpg"), page("b.jpg")))

        vm.awaitState { it.isSaving }
        saveGate!!.countDown()
        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 1 }
        assertEquals(2, state.receipts!!.single().pageCount)
    }

    /** Back closed the list (Android 11), and the app was opened again while its save still runs. */
    @Test
    fun aSaveOfAnEarlierScreen_isStillSaving() {
        val saves = MutableStateFlow(0)
        fun screen() = observe(HomeViewModel(repository(), files, preferences, saveScope, onListLoadFailed = {}, savesInProgress = saves))
        saveGate = CountDownLatch(1)
        screen().onScanFinished(listOf(page("a.jpg")))

        val next = screen()
        next.awaitState { it.isSaving }
        saveGate!!.countDown()
        next.awaitState { !it.isSaving && it.receipts?.size == 1 }
    }

    @Test
    fun saveError_emitsOneShotMessage_andSavesNothing() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val missing = Uri.fromFile(File(context.cacheDir, "mlkit_docscan_ui_client/missing.jpg"))

        vm.onScanFinished(listOf(missing))

        val message = vm.awaitMessage()
        assertEquals(HomeMessage.SaveFailed, message)
        val state = vm.awaitState { !it.isSaving }
        assertEquals(emptyList<ReceiptRow>(), state.receipts)
        // Delivered once: no second message.
        vm.assertNoMessage()
    }

    @Test
    fun scanResultWhileDatabaseFailed_savesNothing() {
        preferences.scanHintShown = true
        val vm = viewModel(repository(isDatabaseFailed = { true }))
        val scan = page("while_failed.jpg")

        // For example a result delivered after a process restart, once the database turned out to be unusable.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(scan))

        assertFalse(vm.currentState().isSaving)
        // No message either: the database-error screen is showing.
        vm.assertNoMessage()
        assertTrue(runBlocking { database.receiptDao().observeReceiptList().first() }.isEmpty())
        assertTrue("Nothing may be moved into receipts/", filesBelow(files.receiptsRoot).isEmpty())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        assertTrue("The scanner's output stays in cacheDir", File(scan.path!!).isFile)
        // The launch is over, so the state machine is not stuck.
        assertTrue(vm.onScanClick())
    }

    @Test
    fun cancelledScan_savesNothing_andShowsNoMessage() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts != null }

        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())

        vm.assertNoMessage()
        assertEquals(emptyList<ReceiptRow>(), vm.awaitState { it.receipts != null }.receipts)
        // The launch is over, so Scan works again.
        assertTrue(vm.onScanClick())
    }

    @Test
    fun secondScanTapDuringLaunch_isIgnored() {
        preferences.scanHintShown = true
        val vm = viewModel()

        assertTrue(vm.onScanClick())
        assertFalse(vm.onScanClick())
        assertFalse(vm.onScanClick())

        vm.onScanFinished(emptyList())
        assertTrue(vm.onScanClick())
    }

    // --- Blocking problems are dialogs, not messages ---

    @Test
    fun scannerUnavailable_showsTheDialog_okClearsIt_andScanWorksAgain() {
        preferences.scanHintShown = true
        val handle = SavedStateHandle()
        val vm = viewModel(handle = handle)

        assertTrue(vm.onScanClick())
        vm.onScannerUnavailable()

        assertEquals(HomeBlockingProblem.SCANNER_UNAVAILABLE, vm.awaitState { it.blockingProblem != null }.blockingProblem)
        // No snackbar message for it.
        vm.assertNoMessage()
        // It survives recreation from saved state.
        assertEquals(
            HomeBlockingProblem.SCANNER_UNAVAILABLE,
            viewModel(handle = handle).awaitState { it.receipts != null }.blockingProblem,
        )

        vm.onBlockingProblemAcknowledged()
        assertNull(vm.awaitState { it.blockingProblem == null }.blockingProblem)
        assertNull(viewModel(handle = handle).awaitState { it.receipts != null }.blockingProblem)

        // Google Play services missing or too old: the dialogs that say so.
        for (problem in listOf(HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES, HomeBlockingProblem.SCANNER_OUTDATED)) {
            assertTrue(vm.onScanClick())
            vm.onScannerUnavailable(problem)
            assertEquals(problem, vm.awaitState { it.blockingProblem != null }.blockingProblem)
            assertEquals(problem, viewModel(handle = handle).awaitState { it.receipts != null }.blockingProblem)
            vm.onBlockingProblemAcknowledged()
            assertNull(vm.awaitState { it.blockingProblem == null }.blockingProblem)
        }
        assertTrue(vm.onScanClick())
    }

    @Test
    fun movedToTrash_sendsExactlyOneMovedToTrashMessage() {
        val vm = viewModel()

        vm.onMovedToTrash()

        val message = vm.awaitMessage()
        assertEquals(HomeMessage.MovedToTrash, message)
        assertEquals(context.getString(R.string.moved_to_trash), message.text(context.resources))
        vm.assertNoMessage()
    }

    @Test
    fun twoEqualFailures_showOneAfterTheOther_andMovedToTrashBeforeThem() {
        val vm = HomeViewModel(repository(), files, preferences, saveScope, onListLoadFailed = {}).also { shownMessages[it] = ArrayDeque() }
        repeat(2) { vm.onScanFinished(listOf(unreadablePhoto("twice-$it"))) }
        runMainUntil("the saves to finish") { Unit.takeIf { saveScope.coroutineContext.job.children.none() } }
        mainLooper.idle()
        vm.onMovedToTrash()
        // As a snackbar, each stays until it is closed.
        val closed = Channel<Unit>(Channel.UNLIMITED)
        vm.viewModelScope.launch {
            vm.messages.collect {
                shownMessages.getValue(vm) += it
                closed.receive()
            }
        }

        for (message in listOf(HomeMessage.MovedToTrash, HomeMessage.SaveFailed, HomeMessage.SaveFailed)) {
            assertEquals(message, vm.awaitMessage())
            vm.assertNoMessage()
            closed.trySend(Unit)
        }
        vm.assertNoMessage()
    }

    @Test
    fun firstScanHint_isShownOnce() {
        assertFalse(preferences.scanHintShown)
        val vm = viewModel()

        // First tap: the hint instead of the scanner.
        assertFalse(vm.onScanClick())
        assertTrue(vm.awaitState { it.receipts != null }.showScanHint)
        // Taps while the hint is open do nothing.
        assertFalse(vm.onScanClick())

        // "Scan now" starts the scanner and remembers the hint.
        assertTrue(vm.onScanHintConfirmed())
        assertTrue(preferences.scanHintShown)
        assertFalse(vm.awaitState { !it.showScanHint }.showScanHint)
        vm.onScanFinished(emptyList())

        // Later taps, and a new screen instance, go straight to the scanner.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())
        val another = viewModel()
        assertTrue(another.onScanClick())
        assertFalse(another.awaitState { it.receipts != null }.showScanHint)
    }

    @Test
    fun withoutGooglePlayServices_theFirstTapStartsTheScannerAtOnce_andTheHintStaysForLater() {
        val vm = viewModel()

        // The scanner is started (and fails into its "Scanner not available" dialog) without the hint.
        assertTrue(vm.onScanClick(playServicesAvailable = false))
        assertFalse(vm.awaitState { it.receipts != null }.showScanHint)
        assertFalse(preferences.scanHintShown)
        vm.onScannerUnavailable()
        assertEquals(HomeBlockingProblem.SCANNER_UNAVAILABLE, vm.awaitState { it.blockingProblem != null }.blockingProblem)
        vm.onBlockingProblemAcknowledged()

        // Once Google Play services is there, the first tap shows the hint.
        assertFalse(vm.onScanClick(playServicesAvailable = true))
        assertTrue(vm.awaitState { it.showScanHint }.showScanHint)
    }

    @Test
    fun dismissedHint_isShownAgainNextTime() {
        val vm = viewModel()

        assertFalse(vm.onScanClick())
        vm.onScanHintDismissed()

        assertFalse(preferences.scanHintShown)
        assertFalse(vm.awaitState { it.receipts != null && !it.showScanHint }.showScanHint)
        assertFalse(vm.onScanClick())
        assertTrue(vm.awaitState { it.showScanHint }.showScanHint)
    }

    // --- Gallery import ---

    private val opens = mutableMapOf<String, AtomicInteger>()

    /** A picked photo: a picker-like content:// URI whose opens are counted in [opens]. */
    private fun photo(name: String, bytes: ByteArray = jpegBytes(width = 40 + opens.size), stream: (() -> InputStream)? = null): Uri {
        val counter = AtomicInteger().also { opens[name] = it }
        return registerContentUri(context, "home-vm/$name", bytes, counter, stream ?: { ByteArrayInputStream(bytes) })
    }

    /** A picked photo that blocks while it is read until the returned latch is released. */
    private fun blockedPhoto(name: String, bytes: ByteArray = jpegBytes()): Pair<Uri, CountDownLatch> {
        val release = CountDownLatch(1).also { releases += it }
        val uri = photo(name, bytes) {
            check(release.await(20, TimeUnit.SECONDS))
            ByteArrayInputStream(bytes)
        }
        return uri to release
    }

    /** A picked photo that cannot be read (for example an offline cloud photo). */
    private fun unreadablePhoto(name: String): Uri = photo(name, ByteArray(0)) {
        object : InputStream() {
            override fun read(): Int = throw IOException("unreadable test photo")
        }
    }

    private fun HomeViewModel.awaitMessage(): HomeMessage =
        runMainUntil("a message") { shownMessages.getValue(this).removeFirstOrNull() }

    /** No (further) message: every save has finished, and none of them showed one. */
    private fun HomeViewModel.assertNoMessage() {
        runMainUntil("the saves to finish") { Unit.takeIf { saveScope.coroutineContext.job.children.none() } }
        // A save hands its message to the main thread before it finishes.
        mainLooper.idle()
        assertNull(shownMessages.getValue(this).firstOrNull())
    }

    /** The uuids of all receipts in creation order (oldest row first). */
    private fun receiptsInCreationOrder(): List<String> =
        database.openHelper.readableDatabase.query("SELECT uuid FROM receipts ORDER BY id").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    /** The bytes of each page of receipt [uuid], in page order. */
    private fun pageBytes(uuid: String): List<ByteArray> =
        database.pagesOfReceipt(database.findReceiptByUuid(uuid)!!.id).map { files.pageFile(uuid, it.fileName).readBytes() }

    @Test
    fun onePhoto_isImportedDirectly_withoutAQuestion_andTheListScrollsToIt() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val bytes = jpegBytes(width = 33)

        assertTrue(vm.onImportClick())
        vm.onImagesPicked(listOf(photo("single", bytes)))

        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 1 && it.scrollToReceiptUuid != null }
        assertNull(state.importChoiceCount)
        val uuid = receiptsInCreationOrder().single()
        assertEquals(uuid, state.scrollToReceiptUuid)
        assertEquals(uuid, state.receipts!!.single().uuid)
        assertEquals(ReceiptSource.IMPORT, database.findReceiptByUuid(uuid)!!.source)
        assertArrayEquals(bytes, pageBytes(uuid).single())
        assertEquals(1, opens.getValue("single").get())
        vm.assertNoMessage()
    }

    @Test
    fun severalPhotos_showTheQuestionWithTheCount_andReadNothingYet() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }

        assertTrue(vm.onImportClick())
        vm.onImagesPicked(listOf(photo("q0"), photo("q1"), photo("q2")))

        assertEquals(3, vm.awaitState { it.importChoiceCount != null }.importChoiceCount)
        assertFalse(vm.currentState().isSaving)
        assertEquals(listOf(0, 0, 0), opens.values.map { it.get() })
        assertTrue(receiptsInCreationOrder().isEmpty())
        // The picker launch is over: Photos works again.
        assertTrue(vm.onImportClick())
    }

    @Test
    fun combine_oneReceiptWithAllPhotosInTapOrder() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val second = jpegBytes(width = 51)
        val first = pngBytes(width = 52)
        // Tapped in this order in the picker: the PNG first, then the JPEG.
        vm.onImagesPicked(listOf(photo("tap1", first), photo("tap2", second)))
        vm.awaitState { it.importChoiceCount == 2 }

        vm.onCombineChosen()

        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 1 && it.scrollToReceiptUuid != null }
        assertNull(state.importChoiceCount)
        val uuid = receiptsInCreationOrder().single()
        assertEquals(uuid, state.scrollToReceiptUuid)
        val pages = pageBytes(uuid)
        assertEquals(2, pages.size)
        assertArrayEquals(first, pages[0])
        assertArrayEquals(second, pages[1])
        assertEquals(listOf(1, 1), opens.values.map { it.get() })
        vm.assertNoMessage()
        // A second answer does nothing: the selection is gone.
        vm.onCombineChosen()
        vm.onImportSeparatelyChosen()
        assertEquals(1, receiptsInCreationOrder().size)
    }

    @Test
    fun theQuestionKeepsThePickedPhotos_alsoWhenThePickersListChanges() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val bytes = listOf(pngBytes(width = 53), jpegBytes(width = 54))
        val picked = mutableListOf(photo("kept-b", bytes[0]), photo("kept-a", bytes[1]))
        vm.onImagesPicked(picked)
        picked.clear()
        assertEquals(2, vm.awaitState { it.importChoiceCount != null }.importChoiceCount)

        vm.onCombineChosen()

        vm.awaitState { !it.isSaving && it.receipts?.size == 1 }
        val pages = pageBytes(receiptsInCreationOrder().single())
        assertEquals(2, pages.size)
        bytes.forEachIndexed { i, b -> assertArrayEquals("page $i", b, pages[i]) }
    }

    @Test
    fun importSeparately_oneReceiptPerPhoto_oneAfterAnotherInTapOrder() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val bytes = listOf(jpegBytes(width = 61), pngBytes(width = 62), jpegBytes(width = 63))
        vm.onImagesPicked(bytes.mapIndexed { i, b -> photo("sep$i", b) })
        vm.awaitState { it.importChoiceCount == 3 }

        vm.onImportSeparatelyChosen()

        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 3 && it.scrollToReceiptUuid != null }
        assertNull(state.importChoiceCount)
        val uuids = receiptsInCreationOrder()
        assertEquals(3, uuids.size)
        uuids.forEachIndexed { i, uuid -> assertArrayEquals("receipt $i", bytes[i], pageBytes(uuid).single()) }
        // The list scrolls to the first created receipt (in tap order).
        assertEquals(uuids.first(), state.scrollToReceiptUuid)
        // All succeeded: no message.
        vm.assertNoMessage()
    }

    @Test
    fun importSeparately_someFail_showsHowManyWereImported() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val good = jpegBytes(width = 71)
        vm.onImagesPicked(listOf(photo("some-gif", gifBytes()), photo("some-good", good), unreadablePhoto("some-unreadable")))
        vm.awaitState { it.importChoiceCount == 3 }

        vm.onImportSeparatelyChosen()

        assertEquals(HomeMessage.ImportedSome(imported = 1, total = 3), vm.awaitMessage())
        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 1 }
        val uuid = receiptsInCreationOrder().single()
        assertArrayEquals(good, pageBytes(uuid).single())
        assertEquals(uuid, state.scrollToReceiptUuid)
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        vm.assertNoMessage()
    }

    @Test
    fun importSeparately_allFail_showsZeroOfN() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("all-gif", gifBytes()), unreadablePhoto("all-unreadable")))
        vm.awaitState { it.importChoiceCount == 2 }

        vm.onImportSeparatelyChosen()

        assertEquals(HomeMessage.ImportedSome(imported = 0, total = 2), vm.awaitMessage())
        val state = vm.awaitState { !it.isSaving }
        assertEquals(emptyList<ReceiptRow>(), state.receipts)
        assertNull(state.scrollToReceiptUuid)
    }

    @Test
    fun importedSome_carriesBothCounts_andIsShownWithThePlural() {
        val message = HomeMessage.ImportedSome(imported = 2, total = 5)
        assertEquals(2, message.imported)
        assertEquals(5, message.total)
        assertEquals(
            "2 of 5 photos added. The rest couldn't be opened or aren't JPEG, PNG, WebP or HEIC.",
            message.text(context.resources),
        )
        assertEquals(
            "0 of 2 photos added. They couldn't be opened or aren't JPEG, PNG, WebP or HEIC.",
            HomeMessage.ImportedSome(imported = 0, total = 2).text(context.resources),
        )
        assertEquals(
            "0 of 1 photo added. It couldn't be opened or isn't JPEG, PNG, WebP or HEIC.",
            HomeMessage.ImportedSome(imported = 0, total = 1).text(context.resources),
        )
        assertEquals(context.getString(R.string.import_failed), HomeMessage.ImportFailed.text(context.resources))
    }

    @Test
    fun cancelOnTheQuestion_dropsTheSelection_andReadsNothing() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("cancel0"), photo("cancel1")))
        vm.awaitState { it.importChoiceCount == 2 }

        vm.onImportChoiceDismissed()

        assertNull(vm.awaitState { it.importChoiceCount == null }.importChoiceCount)
        vm.onCombineChosen()
        vm.onImportSeparatelyChosen()
        assertFalse(vm.currentState().isSaving)
        assertEquals(listOf(0, 0), opens.values.map { it.get() })
        assertTrue(receiptsInCreationOrder().isEmpty())
        vm.assertNoMessage()
    }

    @Test
    fun isSaving_staysOnForTheWholeBatch_andTheTargetIsSetOnceAfterTheLastPhoto() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val (blocked, release) = blockedPhoto("batch-blocked")
        vm.onImagesPicked(listOf(photo("batch-first"), blocked))
        vm.onImportSeparatelyChosen()

        // The first photo is saved; the second one is still being read.
        val during = vm.awaitState { it.receipts?.size == 1 }
        assertTrue(during.isSaving)
        // The single saves inside a batch do not set the target.
        assertNull(during.scrollToReceiptUuid)

        release.countDown()
        val after = vm.awaitState { !it.isSaving && it.receipts?.size == 2 }
        assertEquals(receiptsInCreationOrder().first(), vm.awaitState { it.scrollToReceiptUuid != null }.scrollToReceiptUuid)
        assertEquals(2, after.receipts!!.size)
    }

    @Test
    fun unsupportedPhoto_singleOrCombine_showsTheFormatMessage() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }

        vm.onImagesPicked(listOf(photo("unsupported-gif", gifBytes())))
        assertEquals(HomeMessage.ImportUnsupported, vm.awaitMessage())

        vm.onImagesPicked(listOf(photo("combine-jpeg"), photo("combine-avif", avifBytes())))
        vm.onCombineChosen()
        assertEquals(HomeMessage.ImportUnsupported, vm.awaitMessage())

        assertFalse(vm.awaitState { !it.isSaving }.isSaving)
        assertTrue(receiptsInCreationOrder().isEmpty())
        assertNull(vm.currentState().scrollToReceiptUuid)
    }

    @Test
    fun otherFailures_singleOrCombine_includingAFailedHeaderCheck_showTheGenericMessage() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }

        vm.onImagesPicked(listOf(unreadablePhoto("generic-unreadable")))
        assertEquals(HomeMessage.ImportFailed, vm.awaitMessage())

        // A PNG signature whose header cannot be read: unreadable, not an unsupported format.
        vm.onImagesPicked(listOf(photo("generic-jpeg"), photo("generic-bad-header", pngSignatureWithGarbage())))
        vm.onCombineChosen()
        assertEquals(HomeMessage.ImportFailed, vm.awaitMessage())

        assertTrue(receiptsInCreationOrder().isEmpty())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
    }

    @Test
    fun secondImportTapDuringLaunch_isIgnored_untilThePickerReturns() {
        val vm = viewModel()

        assertTrue(vm.onImportClick())
        assertFalse(vm.onImportClick())
        assertFalse(vm.onImportClick())

        // Cancelling the picker: nothing happens and no message is shown, but Photos works again.
        vm.onImagesPicked(emptyList())
        vm.assertNoMessage()
        assertNull(vm.currentState().importChoiceCount)
        assertFalse(vm.currentState().isSaving)
        assertTrue(vm.onImportClick())
        // Scan and Photos have separate guards.
        preferences.scanHintShown = true
        assertTrue(vm.onScanClick())
    }

    @Test
    fun pickerLaunchFailure_resetsTheGuard_andShowsTheNoPhotoPickerDialog() {
        val handle = SavedStateHandle()
        val vm = viewModel(handle = handle)

        assertTrue(vm.onImportClick())
        vm.onPickerUnavailable()

        assertEquals(HomeBlockingProblem.PICKER_UNAVAILABLE, vm.awaitState { it.blockingProblem != null }.blockingProblem)
        vm.assertNoMessage()
        assertEquals(
            HomeBlockingProblem.PICKER_UNAVAILABLE,
            viewModel(handle = handle).awaitState { it.receipts != null }.blockingProblem,
        )
        assertTrue(vm.onImportClick())
        vm.onBlockingProblemAcknowledged()
        assertNull(vm.awaitState { it.blockingProblem == null }.blockingProblem)
    }

    @Test
    fun databaseFailed_nothingIsSaved_andTheRestOfABatchIsSkipped() {
        val failed = AtomicBoolean(false)
        val vm = viewModel(repository(isDatabaseFailed = failed::get))
        vm.awaitState { it.receipts != null }
        // Corruption is reported while the first photo is being read.
        val firstBytes = jpegBytes()
        val first = photo("failed-first", firstBytes) {
            failed.set(true)
            ByteArrayInputStream(firstBytes)
        }
        vm.onImagesPicked(listOf(first, photo("failed-second"), photo("failed-third")))
        vm.onImportSeparatelyChosen()

        vm.awaitState { !it.isSaving }
        assertEquals(1, opens.getValue("failed-first").get())
        assertEquals("The rest of the batch is not attempted", 0, opens.getValue("failed-second").get())
        assertEquals(0, opens.getValue("failed-third").get())
        assertTrue(runBlocking { database.receiptDao().observeReceiptList().first() }.isEmpty())
        assertTrue(filesBelow(files.receiptsRoot).isEmpty())
        // No message: the database-error screen is showing.
        vm.assertNoMessage()

        // While Failed, a picked photo is not read at all.
        vm.onImagesPicked(listOf(photo("failed-later")))
        vm.onImagesPicked(listOf(photo("failed-later-0"), photo("failed-later-1")))
        assertFalse(vm.currentState().isSaving)
        assertNull(vm.currentState().importChoiceCount)
        assertEquals(0, opens.getValue("failed-later").get())
    }

    @Test
    fun scrollTarget_isSetBySaves_survivesListUpdates_andIsClearedOnlyByItsOwnCallback() {
        preferences.scanHintShown = true
        val repo = repository()
        val vm = viewModel(repo)
        vm.awaitState { it.receipts != null }

        vm.onImagesPicked(listOf(photo("target-a")))
        val a = vm.awaitState { it.scrollToReceiptUuid != null && it.receipts?.size == 1 }.scrollToReceiptUuid!!

        // A list update (another receipt saved elsewhere, and a note change) does not clear it.
        val other = runBlocking { repo.createReceipt(listOf(page("elsewhere.jpg")), ReceiptSource.SCAN) }
        runBlocking { repo.updateNote(database.findReceiptByUuid(a)!!.id, "note") }
        assertEquals(a, vm.awaitState { it.receipts?.size == 2 && it.receipts.orEmpty().any { r -> r.note != null } }.scrollToReceiptUuid)
        assertFalse(other == a)

        // A newer save (a scan) replaces it.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(page("target-b.jpg")))
        val b = vm.awaitState { it.receipts?.size == 3 && it.scrollToReceiptUuid != a }.scrollToReceiptUuid
        assertNotNull(b)
        assertEquals(receiptsInCreationOrder().last(), b)

        // The callback for an older target leaves the current one unchanged ...
        vm.onScrolledToReceipt(a)
        assertEquals(b, vm.awaitState { it.receipts?.size == 3 }.scrollToReceiptUuid)
        // ... and the callback for the current one clears it.
        vm.onScrolledToReceipt(b!!)
        assertNull(vm.awaitState { it.scrollToReceiptUuid == null }.scrollToReceiptUuid)
    }

    // --- "New" marks ---

    private fun HomeUiState.marked(): List<String> = receipts.orEmpty().filter { it.isNew }.map { it.uuid }

    /** The uuids marked "New" once [predicate] holds, read from the rows the screen shows. */
    private fun HomeViewModel.awaitMarked(predicate: (List<String>) -> Boolean): List<String> =
        awaitState { predicate(it.marked()) }.marked()

    private fun HomeViewModel.scan(name: String): String {
        assertTrue(onScanClick())
        val before = receiptsInCreationOrder().size
        onScanFinished(listOf(page("$name.jpg")))
        awaitState { !it.isSaving && it.receipts?.size == before + 1 }
        return receiptsInCreationOrder().last()
    }

    @Test
    fun aScan_marksItsReceipt_andItsListItemShowsTheMark() {
        preferences.scanHintShown = true
        val repo = repository()
        val older = runBlocking { repo.createReceipt(listOf(page("older.jpg")), ReceiptSource.SCAN) }
        val vm = viewModel(repo)
        vm.awaitState { it.receipts?.size == 1 }

        val uuid = vm.scan("marked")

        assertEquals(listOf(uuid), vm.awaitMarked { it.isNotEmpty() })
        val state = vm.currentState()
        assertFalse(state.receipts!!.single { it.uuid == older }.isNew)
        val items = state.listItems!!.filterIsInstance<HomeListItem.Receipt>()
        assertTrue(items.single { it.row.uuid == uuid }.row.isNew)
        assertEquals(state.receipts, items.map { it.row })
        // The scan stands under "Last added", above the older one's month.
        assertEquals(HomeListItem.LastAddedHeader, state.listItems.first())
        assertEquals(uuid, items.first().row.uuid)
    }

    @Test
    fun importSeparately_withAFailure_marksExactlyTheCreatedReceipts() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("mark-a"), photo("mark-gif", gifBytes()), photo("mark-b")))
        vm.awaitState { it.importChoiceCount == 3 }

        vm.onImportSeparatelyChosen()

        assertEquals(HomeMessage.ImportedSome(imported = 2, total = 3), vm.awaitMessage())
        val created = receiptsInCreationOrder()
        assertEquals(2, created.size)
        assertEquals(created.toSet(), vm.awaitMarked { it.size == 2 }.toSet())
    }

    @Test
    fun aSecondSave_replacesTheBatch() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("batch-1"), photo("batch-2")))
        vm.awaitState { it.importChoiceCount == 2 }
        vm.onImportSeparatelyChosen()
        assertEquals(2, vm.awaitMarked { it.size == 2 }.size)

        val scanned = vm.scan("replaces")

        assertEquals(listOf(scanned), vm.awaitMarked { it == listOf(scanned) })
    }

    @Test
    fun aSaveThatFailsOrCreatesNothing_leavesTheBatch() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val marked = vm.scan("kept")
        assertEquals(listOf(marked), vm.awaitMarked { it.isNotEmpty() })

        // A failed scan.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(Uri.fromFile(File(context.cacheDir, "mlkit_docscan_ui_client/missing.jpg"))))
        assertEquals(HomeMessage.SaveFailed, vm.awaitMessage())
        // A cancelled scan.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())
        // "2 receipts" where every photo fails.
        vm.onImagesPicked(listOf(photo("none-gif", gifBytes()), unreadablePhoto("none-unreadable")))
        vm.awaitState { it.importChoiceCount == 2 }
        vm.onImportSeparatelyChosen()
        assertEquals(HomeMessage.ImportedSome(imported = 0, total = 2), vm.awaitMessage())

        assertEquals(listOf(marked), vm.awaitState { !it.isSaving }.marked())
    }

    @Test
    fun openingAReceipt_removesOnlyItsMark() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("open-a"), photo("open-b")))
        vm.awaitState { it.importChoiceCount == 2 }
        vm.onImportSeparatelyChosen()
        vm.awaitMarked { it.size == 2 }
        val (a, b) = receiptsInCreationOrder()

        vm.onReceiptOpened(a)

        assertEquals(listOf(b), vm.awaitMarked { it.size == 1 })
        // Opening a receipt that is not marked changes nothing.
        vm.onReceiptOpened(a)
        assertEquals(listOf(b), vm.currentState().marked())
    }

    @Test
    fun aReceiptRestoredFromTheTrash_replacesTheBatch_withoutScrolling() {
        preferences.scanHintShown = true
        val repo = repository()
        val vm = viewModel(repo)
        vm.awaitState { it.receipts != null }
        val scanned = vm.scan("before-restore")
        vm.onScrolledToReceipt(scanned)
        val restored = runBlocking { repo.createReceipt(listOf(page("restored.jpg")), ReceiptSource.SCAN) }
        val restoredId = database.findReceiptByUuid(restored)!!.id
        runBlocking {
            check(repo.moveToTrash(restoredId))
            repo.restoreFromTrash(restoredId)
        }

        vm.onRestoredFromTrash(restored)

        assertEquals(listOf(restored), vm.awaitMarked { it == listOf(restored) })
        assertNull(vm.currentState().scrollToReceiptUuid)
    }

    @Test
    fun receiptsAddedOutsideASave_asByABackupImport_leaveTheBatch() {
        preferences.scanHintShown = true
        val repo = repository()
        val vm = viewModel(repo)
        vm.awaitState { it.receipts != null }
        val marked = vm.scan("before-backup-import")

        // A backup import writes through the repository and the database, never through this view model.
        runBlocking { repo.createReceipt(listOf(page("from-backup.jpg")), ReceiptSource.SCAN) }

        assertEquals(listOf(marked), vm.awaitState { it.receipts?.size == 2 }.marked())
    }

    @Test
    fun aNewViewModelOnTheSameSavedState_keepsTheBatch() {
        preferences.scanHintShown = true
        val handle = SavedStateHandle()
        val vm = viewModel(handle = handle)
        vm.awaitState { it.receipts != null }
        val marked = vm.scan("saved")
        vm.awaitMarked { it.isNotEmpty() }

        val restored = viewModel(handle = handle)

        assertEquals(listOf(marked), restored.awaitMarked { it.isNotEmpty() })
        assertEquals(listOf(marked), handle.get<ArrayList<String>>(HomeViewModel.KEY_NEW_MARKS))
    }

    @Test
    fun theListIsGroupedInTheGivenZone() {
        val repo = repository()
        // 23:30 UTC on 31 October: 1 November in Berlin.
        runBlocking {
            ReceiptRepository(
                dao = database.receiptDao(),
                files = files,
                stager = ReceiptStager(files, context.contentResolver),
                clock = Clock.fixed(Instant.parse("2026-10-31T23:30:00Z"), ZoneOffset.UTC),
            ).createReceipt(listOf(page("zone.jpg")), ReceiptSource.SCAN)
        }
        val vm = observe(
            HomeViewModel(repo, files, preferences, saveScope, onListLoadFailed = {}, zone = { ZoneId.of("Europe/Berlin") }),
        )

        val items = vm.awaitState { it.receipts?.size == 1 }.listItems!!

        assertEquals(java.time.YearMonth.of(2026, 11), (items.first() as HomeListItem.MonthHeader).yearMonth)
        assertEquals(java.time.LocalDate.of(2026, 11, 1), (items[1] as HomeListItem.Receipt).addedOn)
    }

    // --- "Last added" ---

    /** The uuids under "Last added", as the screen shows them. */
    private fun HomeUiState.lastAdded(): List<String> {
        val items = listItems.orEmpty()
        if (items.firstOrNull() != HomeListItem.LastAddedHeader) return emptyList()
        return items.drop(1).takeWhile { it is HomeListItem.Receipt }.map { (it as HomeListItem.Receipt).row.uuid }
    }

    @Test
    fun lastAdded_holdsTheLatestSaveInItsOrder_untilTheNextSave() {
        preferences.scanHintShown = true
        val repo = repository()
        val handle = SavedStateHandle()
        val vm = viewModel(repo, handle)
        vm.awaitState { it.receipts != null }
        vm.onImagesPicked(listOf(photo("last-a"), photo("last-b")))
        vm.awaitState { it.importChoiceCount == 2 }
        vm.onImportSeparatelyChosen()
        vm.awaitState { it.lastAdded().size == 2 }
        val (a, b) = receiptsInCreationOrder()
        assertEquals(listOf(a, b), vm.currentState().lastAdded())

        // Opening one, correcting its date and restoring another receipt change nothing.
        vm.onReceiptOpened(a)
        runBlocking { repo.saveEdit(database.findReceiptByUuid(a)!!.id, ReceiptEdit(date = "2020-02-02")) }
        vm.onDateCorrected(a, java.time.LocalDate.of(2020, 2, 2))
        val restored = runBlocking { repo.createReceipt(listOf(page("restored-later.jpg")), ReceiptSource.SCAN) }
        vm.onRestoredFromTrash(restored)
        val state = vm.awaitState { it.receipts?.size == 3 && it.receipts.orEmpty().any { r -> r.values.date != null } }
        assertEquals(listOf(a, b), state.lastAdded())
        assertEquals("The save's own target; correcting set none", a, state.scrollToReceiptUuid)
        vm.onScrolledToReceipt(a)

        // Killed in the background: it is still there.
        assertEquals(listOf(a, b), viewModel(repo, handle).awaitState { it.receipts?.size == 3 }.lastAdded())

        // In the trash it leaves; restored, it stands there again.
        val bId = database.findReceiptByUuid(b)!!.id
        runBlocking { check(repo.moveToTrash(bId)) }
        assertEquals(listOf(a), vm.awaitState { it.receipts?.size == 2 }.lastAdded())
        runBlocking { repo.restoreFromTrash(bId) }
        assertEquals(listOf(a, b), vm.awaitState { it.receipts?.size == 3 }.lastAdded())

        val scanned = vm.scan("last-c")
        assertEquals(listOf(scanned), vm.awaitState { it.lastAdded() != listOf(a, b) }.lastAdded())
    }

    @Test
    fun aCorrectedDate_scrollsToTheReceipt_onceItsRowHasTheNewDate() {
        val repo = repository()
        val uuid = runBlocking { repo.createReceipt(listOf(page("corrected.jpg")), ReceiptSource.SCAN) }
        val vm = viewModel(repo)
        vm.awaitState { it.receipts?.size == 1 }
        val date = java.time.LocalDate.of(2026, 3, 4)

        vm.onDateCorrected(uuid, date)
        assertNull("The row still has its old date", vm.currentState().scrollToReceiptUuid)
        runBlocking { repo.saveEdit(database.findReceiptByUuid(uuid)!!.id, ReceiptEdit(date = "2026-03-04")) }

        val state = vm.awaitState { it.scrollToReceiptUuid != null }
        assertEquals(uuid, state.scrollToReceiptUuid)
        assertEquals(date, state.receipts!!.single().values.date)
        assertEquals(java.time.YearMonth.of(2026, 3), (state.listItems!!.first() as HomeListItem.MonthHeader).yearMonth)
    }

    // --- The search ---

    /** Makes [text] what was read from the only page of [uuid]; the values are [merchant] and [date]. */
    private fun read(uuid: String, merchant: String, date: String? = null, text: String = "", version: Int = ReceiptRules.VERSION) = runBlocking {
        val id = database.findReceiptByUuid(uuid)!!.id
        database.receiptDao().finishOcr(database.pagesOfReceipt(id).single().id, "done", text)
        database.receiptDao().storeExtraction(id, merchant, date, null, null, false, false, null, version)
    }

    /** Collects the results, too, as the screen does. */
    private fun searching(vm: HomeViewModel, words: String, date: DateFilter? = null): HomeViewModel {
        vm.viewModelScope.launch { vm.search.results.collect {} }
        vm.awaitState { it.receipts != null }
        vm.onSearchClick()
        vm.search.change { it.copy(words = words, date = date) }
        return vm
    }

    private fun HomeViewModel.awaitFound(what: String, predicate: (List<HomeListItem>) -> Boolean): List<HomeListItem> =
        runMainUntil(what) { search.results.value?.takeIf { it.criteria == search.current?.criteria }?.items?.takeIf(predicate) }

    private fun List<HomeListItem>.uuids() = filterIsInstance<HomeListItem.Receipt>().map { it.row.uuid }

    private val nothing: (List<HomeListItem>) -> Boolean = { it.firstOrNull() is HomeListItem.NothingFound }

    @Test
    fun aSearch_followsTheReceipts_andNeverFindsOneInTheTrash() {
        val repo = repository()
        val (market, bakery, trashed) = listOf("m.jpg", "b.jpg", "t.jpg").map { runBlocking { repo.createReceipt(listOf(page(it)), ReceiptSource.SCAN) } }
        read(market, "FRESH MARKET", "2026-10-03")
        read(bakery, "Harbour Bakery", "2026-11-03", "BREAD\nMARKET BUN")
        read(trashed, "NIGHT MARKET", "2026-11-04", "MARKET")
        runBlocking { check(repo.moveToTrash(database.findReceiptByUuid(trashed)!!.id)) }
        val vm = searching(viewModel(repo), "market")

        val found = vm.awaitFound("both groups") { it.size == 3 }
        assertEquals(listOf(market, bakery), found.uuids())
        assertEquals(HomeListItem.InTextHeader, found[1])

        // Corrected, it is no longer a result; restored, the other one is.
        runBlocking { repo.saveEdit(database.findReceiptByUuid(market)!!.id, ReceiptEdit(merchant = "CORNER SHOP")) }
        assertEquals(listOf(bakery), vm.awaitFound("the correction") { it.uuids().size == 1 }.uuids())
        runBlocking { repo.restoreFromTrash(database.findReceiptByUuid(trashed)!!.id) }
        assertEquals(listOf(trashed, bakery), vm.awaitFound("the restored one") { it.uuids().size == 2 }.uuids())

        // Moved to the trash or deleted, a result leaves.
        runBlocking { check(repo.moveToTrash(database.findReceiptByUuid(bakery)!!.id)) }
        assertEquals(listOf(trashed), vm.awaitFound("one less") { it.uuids().size == 1 }.uuids())
        val inTrash = database.findReceiptByUuid(bakery)!!
        runBlocking { repo.deletePermanently(listOf(TrashedRef(inTrash.id, inTrash.deletedAt!!))) }
        runBlocking { check(repo.moveToTrash(database.findReceiptByUuid(trashed)!!.id)) }
        assertEquals(1, vm.awaitFound("nothing", nothing).size)
    }

    @Test
    fun aSearch_writesNothing_andLoadsTheTextsOnlyWhileItIsOpen() {
        val subscriptions = AtomicInteger(0)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override fun observePageTexts() = real.observePageTexts()
                .onStart { subscriptions.incrementAndGet() }
                .onCompletion { subscriptions.decrementAndGet() }
        }
        val repo = ReceiptRepository(dao, files, ReceiptStager(files, context.contentResolver), Clock.systemUTC())
        read(runBlocking { repo.createReceipt(listOf(page("quiet.jpg")), ReceiptSource.SCAN) }, "FRESH MARKET", "2026-10-03", "EGGS")
        runBlocking { repo.createReceipt(listOf(page("unread.jpg")), ReceiptSource.SCAN) }
        val before = Triple(database.allReceipts(), database.allPages(), filesBelow(context.filesDir))
        val vm = viewModel(repo)
        vm.awaitState { it.receipts?.size == 2 }
        assertEquals(0, subscriptions.get())

        searching(vm, "eggs", DateFilter(2026, 10))
        assertEquals(1, vm.awaitFound("the text") { HomeListItem.InTextHeader in it }.uuids().size)
        assertEquals(1, subscriptions.get())
        vm.search.change { Search(from = "1", to = "2") }
        vm.awaitFound("the total", nothing)
        vm.search.close()

        runMainUntil("the texts to be let go") { Unit.takeIf { subscriptions.get() == 0 && vm.search.results.value == null } }
        assertEquals(before, Triple(database.allReceipts(), database.allPages(), filesBelow(context.filesDir)))
    }

    @Test
    fun aReadReceipt_doesNotCountAsUnread_whileTheRulesHaveToRunAgain() {
        val repo = repository()
        val (outdated, _) = listOf("o.jpg", "u.jpg").map { runBlocking { repo.createReceipt(listOf(page(it)), ReceiptSource.SCAN) } }
        read(outdated, "FRESH MARKET", version = ReceiptRules.VERSION - 1)
        val vm = searching(viewModel(repo), "zebra")
        assertFalse(vm.currentState().receipts!!.single { it.uuid == outdated }.isRead)
        assertEquals(1, (vm.awaitFound("nothing", nothing).single() as HomeListItem.NothingFound).unreadCount)
    }

    @Test
    fun whileTheTextsLoad_onlyMatchesAreShown() {
        val gate = CompletableDeferred<Unit>()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override fun observePageTexts() = real.observePageTexts().onStart { gate.await() }
        }
        val repo = ReceiptRepository(dao, files, ReceiptStager(files, context.contentResolver), Clock.systemUTC())
        val uuid = runBlocking { repo.createReceipt(listOf(page("slow.jpg")), ReceiptSource.SCAN) }
        read(uuid, "FRESH MARKET", text = "EGGS")
        val vm = searching(viewModel(repo), "fresh")
        assertEquals(listOf(uuid), vm.awaitFound("the name") { it.isNotEmpty() }.uuids())
        vm.search.change { it.copy(words = "eggs") }
        assertEquals(emptyList<HomeListItem>(), vm.awaitFound("an answer") { true })
        gate.complete(Unit)
        assertEquals(listOf(uuid), vm.awaitFound("the text") { it.isNotEmpty() }.uuids())
    }

    @Test
    fun aFailingTextQuery_failsTheDatabase_likeTheList() {
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override fun observePageTexts(): Flow<List<PageText>> = flow { throw IOException("forced") }
        }
        val repo = ReceiptRepository(dao, files, ReceiptStager(files, context.contentResolver), Clock.systemUTC())
        val failures = AtomicInteger(0)
        val vm = observe(HomeViewModel(repo, files, preferences, saveScope, onListLoadFailed = { failures.incrementAndGet() }))
        searching(vm, "market")
        runMainUntil("the failure") { Unit.takeIf { failures.get() == 1 } }
    }

    @Test
    fun awayForLongerThanTheTimeout_theListAndTheResultsAreNeverGone() {
        val repo = repository()
        val uuid = runBlocking { repo.createReceipt(listOf(page("back.jpg")), ReceiptSource.SCAN) }
        read(uuid, "FRESH MARKET")
        val vm = HomeViewModel(repo, files, preferences, saveScope, onListLoadFailed = {}).also { shownMessages[it] = ArrayDeque() }
        val screen = vm.viewModelScope.launch {
            launch { vm.uiState.collect {} }
            launch { vm.search.results.collect {} }
        }
        vm.onSearchClick()
        vm.search.change { it.copy(words = "market") }
        vm.awaitFound("the receipt") { it.uuids() == listOf(uuid) }
        screen.cancel()
        // The search's query runs on for one timeout, and the list's, which it reads, for another.
        mainLooper.idleFor(3 * STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        read(uuid, "NIGHT MARKET")

        val lists = mutableListOf<String?>()
        val found = mutableListOf<Int?>()
        vm.viewModelScope.launch { vm.uiState.collect { lists += it.receipts?.single()?.values?.merchant } }
        vm.viewModelScope.launch { vm.search.results.collect { found += it?.items?.size } }
        runMainUntil("the new name") { Unit.takeIf { lists.lastOrNull() == "NIGHT MARKET" } }
        assertEquals(setOf<String?>("FRESH MARKET", "NIGHT MARKET"), lists.toSet())
        assertEquals(setOf<Int?>(1), found.toSet())
    }

    @Test
    fun aSearch_survivesAKilledProcess_untilItEnds() {
        val repo = repository()
        val handle = SavedStateHandle()
        val vm = searching(viewModel(repo, handle), "market", DateFilter(2026, 10))
        vm.search.change { it.copy(from = "4", panel = SearchPanel.TOTAL, shownYear = 2025) }
        val search = vm.search.current
        assertEquals(search, viewModel(repo, SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) })).search.current)
        // Removed from Recents: Android keeps no saved state.
        assertNull(viewModel(repo).search.current)
        vm.search.close()
        assertNull(viewModel(repo, handle).search.current)
    }

    @Test
    fun aSaveStartedDuringASearch_endsIt_onlyOnceItSucceeded() {
        preferences.scanHintShown = true
        val vm = searching(viewModel(), "market")

        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())
        assertNotNull(vm.search.current)
        vm.onImagesPicked(listOf(unreadablePhoto("search-unreadable")))
        assertEquals(HomeMessage.ImportFailed, vm.awaitMessage())
        assertNotNull(vm.search.current)
        vm.onImagesPicked(listOf(photo("search-gif", gifBytes()), unreadablePhoto("search-unreadable-2")))
        vm.onImportSeparatelyChosen()
        assertEquals(HomeMessage.ImportedSome(0, 2), vm.awaitMessage())
        assertNotNull(vm.search.current)

        saveGate = CountDownLatch(1)
        vm.onScanFinished(listOf(page("during-search.jpg")))
        vm.awaitState { it.isSaving }
        assertNotNull("Not before it is saved", vm.search.current)
        saveGate!!.countDown()
        val uuid = vm.awaitState { it.scrollToReceiptUuid != null }.scrollToReceiptUuid
        assertNull(vm.search.current)
        assertEquals(receiptsInCreationOrder().single(), uuid)

        searching(vm, "market")
        vm.onImagesPicked(listOf(photo("search-ok"), unreadablePhoto("search-unreadable-3")))
        vm.onImportSeparatelyChosen()
        assertEquals(HomeMessage.ImportedSome(1, 2), vm.awaitMessage())
        assertNull(vm.search.current)
    }

    @Test
    fun aSaveStartedBeforeASearch_leavesItOpen() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        saveGate = CountDownLatch(1)
        vm.onScanFinished(listOf(page("before-search.jpg")))
        vm.awaitState { it.isSaving }
        searching(vm, "market")
        saveGate!!.countDown()
        vm.awaitState { !it.isSaving && it.scrollToReceiptUuid != null }
        assertEquals("market", vm.search.current?.words)
    }

    @Test
    fun aDateCorrectedDuringASearch_neverScrollsTheList_alsoNotLater() {
        val repo = repository()
        val uuid = runBlocking { repo.createReceipt(listOf(page("trap.jpg")), ReceiptSource.SCAN) }
        val vm = searching(viewModel(repo), "market")
        fun correct(date: String) {
            vm.onDateCorrected(uuid, java.time.LocalDate.parse(date))
            runBlocking { repo.saveEdit(database.findReceiptByUuid(uuid)!!.id, ReceiptEdit(date = date)) }
            vm.awaitState { it.receipts?.single()?.values?.date.toString() == date }
        }
        correct("2026-03-04")
        vm.search.close()
        assertNull(vm.currentState().scrollToReceiptUuid)

        // One the list had not scrolled to when the search opened is given up, too.
        correct("2026-03-05")
        assertEquals(uuid, vm.currentState().scrollToReceiptUuid)
        vm.onSearchClick()
        vm.search.close()
        assertNull(vm.currentState().scrollToReceiptUuid)
    }

    // --- What the rows and the notice say while nothing can be read ---

    @Test
    fun unreadReceipts_sayWhatTheyWaitFor() {
        val reading = MutableStateFlow(ReadingState.READING)
        val repo = repository()
        val uuid = runBlocking { repo.createReceipt(listOf(page("unread.jpg")), ReceiptSource.SCAN) }
        val vm = observe(HomeViewModel(repo, files, preferences, saveScope, onListLoadFailed = {}, reading = reading))

        fun statusIn(state: ReadingState): Pair<ReadStatus?, ReadingState?> {
            reading.value = state
            mainLooper.idle()
            val expected = when (state) {
                ReadingState.READING -> ReadStatus.READING
                ReadingState.PLAY_SERVICES_MISSING -> ReadStatus.NEEDS_PLAY_SERVICES
                else -> ReadStatus.WAITING
            }
            val shown = vm.awaitState { s -> s.receipts?.singleOrNull()?.status == expected && (s.readingNotice == null || s.readingNotice == state) }
            return shown.receipts!!.single().status to shown.readingNotice
        }
        assertEquals(ReadStatus.READING to null, statusIn(ReadingState.READING))
        assertEquals(ReadStatus.NEEDS_PLAY_SERVICES to null, statusIn(ReadingState.PLAY_SERVICES_MISSING))
        assertEquals(ReadStatus.WAITING to null, statusIn(ReadingState.STOPPED))
        reading.value = ReadingState.NEEDS_INTERNET
        assertEquals(ReadingState.NEEDS_INTERNET, vm.awaitState { it.readingNotice != null }.readingNotice)
        reading.value = ReadingState.PLAY_SERVICES_OUTDATED
        assertEquals(ReadingState.PLAY_SERVICES_OUTDATED, vm.awaitState { it.readingNotice == ReadingState.PLAY_SERVICES_OUTDATED }.readingNotice)

        // Nothing left to read: no notice.
        runBlocking {
            database.pagesOfReceipt(database.findReceiptByUuid(uuid)!!.id).forEach { database.receiptDao().finishOcr(it.id, "failed", null) }
        }
        assertNull(vm.awaitState { it.receipts?.single()?.status == ReadStatus.READING }.readingNotice)
    }
}
