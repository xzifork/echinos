package io.github.xzifork.echinos.ui.home

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.data.DatabaseFailedException
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.ReceiptDao
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptListItem
import io.github.xzifork.echinos.data.ReceiptRepository
import io.github.xzifork.echinos.data.ReceiptSource
import io.github.xzifork.echinos.data.ReceiptStager
import io.github.xzifork.echinos.testutil.DelegatingReceiptDao
import io.github.xzifork.echinos.testutil.filesBelow
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.scannerOutputFile
import io.github.xzifork.echinos.testutil.walHasContent
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The home list query failing after the database opened (an error that is not corruption) sets the database status to
 * Failed in AppContainer, the same single source of truth every write path checks. From then on a scan result is not
 * saved and the database file stays byte-for-byte unchanged.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HomeListLoadFailureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "home_list_load_failure_test.db"
    private val databaseFile: File get() = context.getDatabasePath(databaseName)
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context.deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        if (::container.isInitialized) {
            container.appScope.cancel()
            container.database.close()
        }
        Dispatchers.resetMain()
    }

    @Test
    fun listQueryFails_setsStatusFailed_andAScanResultIsNotSaved_andTheDatabaseFileIsUnchanged() {
        val existingUuid = writeDatabaseWithOneReceipt()
        val originalBytes = databaseFile.readBytes()

        // Real start-up: the container opens the file and the status becomes Ready.
        container = AppContainer(context, databaseName)
        container.openDatabase()
        runBlocking { withTimeout(10_000) { container.databaseStatus.first { it != DatabaseStatus.Opening } } }
        assertEquals(DatabaseStatus.Ready, container.databaseStatus.value)

        // The home screen, wired exactly as HomeViewModel.factory and AppContainer wire it, except that the list
        // query fails (writes would still work).
        val files = container.receiptFiles
        val repository = ReceiptRepository(
            dao = FailingListDao(container.database.receiptDao()),
            files = files,
            stager = ReceiptStager(files, context.contentResolver),
            clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
            isDatabaseFailed = container::isDatabaseFailed,
        )
        container.preferences.scanHintShown = true
        val vm = HomeViewModel(
            repository = repository,
            receiptFiles = files,
            preferences = container.preferences,
            saveScope = container.appScope,
            onListLoadFailed = container::markDatabaseFailed,
        )

        val state = runBlocking { withTimeout(10_000) { vm.uiState.first { it.loadFailed } } }
        assertNull(state.receipts)

        // The failure reached the single source of truth, so every write path is blocked.
        assertEquals(DatabaseStatus.Failed, container.databaseStatus.value)
        assertTrue(container.isDatabaseFailed())
        assertTrue(container.receiptRepository.isDatabaseFailed())

        // A scan result arriving now (for example after a process restart) is not saved.
        val receiptDirsBefore = files.receiptsRoot.list().orEmpty().toSet()
        val scan = scannerOutputFile(context, "after_list_failure.jpg", jpegBytes())
        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(scan))

        assertFalse(vm.uiState.value.isSaving)
        // No "could not save" message either: the database-error screen is showing.
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
        // The container's own repository refuses a save as well.
        try {
            runBlocking { container.receiptRepository.createReceipt(listOf(scan), ReceiptSource.SCAN) }
            fail("The save must be refused while the database is Failed")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }
        assertEquals("Nothing may be moved into receipts/", receiptDirsBefore, files.receiptsRoot.list().orEmpty().toSet())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        assertTrue("The scanner's output stays in cacheDir", File(scan.path!!).isFile)

        // Still only the receipt that existed before (read without the failing list query).
        runBlocking {
            assertEquals(1, container.database.receiptDao().countByUuid(existingUuid))
            assertEquals(listOf(existingUuid), container.database.receiptDao().observeReceiptList().first().map { it.uuid })
        }
        container.database.close()
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
    }

    /** A real, closed database file holding one receipt, fully checkpointed (no write-ahead log content). */
    private fun writeDatabaseWithOneReceipt(): String {
        val db = ReceiptDatabase.build(context, databaseName)
        val uuid = runBlocking {
            ReceiptRepository(
                dao = db.receiptDao(),
                files = ReceiptFiles(context.filesDir, context.cacheDir),
                stager = ReceiptStager(ReceiptFiles(context.filesDir, context.cacheDir), context.contentResolver),
                clock = Clock.fixed(Instant.parse("2026-11-20T09:00:00Z"), ZoneOffset.UTC),
            ).createReceipt(listOf(scannerOutputFile(context, "existing.jpg", jpegBytes())), ReceiptSource.SCAN)
        }
        db.close()
        check(!walHasContent(databaseFile)) { "The test database must be fully checkpointed" }
        return uuid
    }

    /** Delegates to the real DAO, except that the list query fails with an error that is not corruption. */
    private class FailingListDao(real: ReceiptDao) : DelegatingReceiptDao(real) {
        override fun observeReceiptList(): Flow<List<ReceiptListItem>> =
            flow { throw SQLiteException("forced list query failure (not corruption)") }
    }
}
