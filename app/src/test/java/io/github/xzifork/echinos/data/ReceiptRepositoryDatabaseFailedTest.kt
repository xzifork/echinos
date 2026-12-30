package io.github.xzifork.echinos.data

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.DelegatingReceiptDao
import io.github.xzifork.echinos.testutil.HookedReceiptFiles
import io.github.xzifork.echinos.testutil.filesBelow
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.scannerOutputFile
import io.github.xzifork.echinos.testutil.walHasContent
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Once the database status is Failed (open failure or corruption), no save reaches the database, and files already
 * moved into receipts/ are kept ("leak rather than lose").
 */
@RunWith(AndroidJUnit4::class)
class ReceiptRepositoryDatabaseFailedTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "database_failed_test.db"
    private val databaseFile: File get() = context.getDatabasePath(databaseName)
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)

    /** Stands in for AppContainer's "status is Failed" check. */
    private val failed = AtomicBoolean(false)
    private val opened = mutableListOf<ReceiptDatabase>()

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
    }

    private fun openDatabase(): ReceiptDatabase = ReceiptDatabase.build(context, databaseName).also { opened += it }

    private fun repository(dao: ReceiptDao, files: ReceiptFiles = this.files) = ReceiptRepository(
        dao = dao,
        files = files,
        stager = ReceiptStager(files, context.contentResolver),
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        isDatabaseFailed = failed::get,
    )

    private suspend fun assertSaveRefused(repo: ReceiptRepository, uris: List<Uri>) {
        try {
            repo.createReceipt(uris, ReceiptSource.SCAN)
            fail("The save must be refused while the database is Failed")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }
    }

    /** A real, closed database file holding one receipt, fully checkpointed (no write-ahead log content). */
    private suspend fun databaseWithOneReceipt(): String {
        val db = openDatabase()
        val uuid = repository(db.receiptDao())
            .createReceipt(listOf(scannerOutputFile(context, "existing.jpg", jpegBytes())), ReceiptSource.SCAN)
        db.close()
        assertFalse(walHasContent(databaseFile))
        return uuid
    }

    @Test
    fun statusFailedBeforeTheTransaction_writesNoRow_andLeavesDatabaseFileUnchanged() = runTest {
        val existingUuid = databaseWithOneReceipt()
        val originalBytes = databaseFile.readBytes()

        // The database opened normally (status Ready) and a save started ...
        val db = openDatabase()
        db.openHelper.writableDatabase
        val scan = scannerOutputFile(context, "late.jpg", jpegBytes())
        var committedDir: File? = null
        // ... then corruption was reported while the files were being copied and moved.
        val repo = repository(
            db.receiptDao(),
            HookedReceiptFiles(
                context,
                afterCommit = { dir ->
                    committedDir = dir
                    failed.set(true)
                },
            ),
        )

        assertSaveRefused(repo, listOf(scan))

        // No row was written: only the receipt that existed before.
        assertEquals(listOf(existingUuid), db.receiptDao().observeReceiptList().first().map { it.uuid })
        db.close()
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
        // Leak rather than lose: the files already moved into receipts/ stay where they are, and so does the
        // scanner's output (it is only deleted after a commit).
        assertTrue(committedDir!!.isDirectory)
        assertEquals(1, filesBelow(committedDir).size)
        assertTrue(File(scan.path!!).isFile)
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
    }

    @Test
    fun statusFailedBeforeTheSaveStarts_movesNoFiles_andWritesNothing() = runTest {
        databaseWithOneReceipt()
        val originalBytes = databaseFile.readBytes()
        val receiptDirsBefore = files.receiptsRoot.list().orEmpty().toSet()
        failed.set(true)
        val db = openDatabase()
        val scan = scannerOutputFile(context, "after_failed.jpg", jpegBytes())

        assertSaveRefused(repository(db.receiptDao()), listOf(scan))

        db.close()
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertEquals(receiptDirsBefore, files.receiptsRoot.list().orEmpty().toSet())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        assertTrue("The scanner's output stays in cacheDir", File(scan.path!!).isFile)
    }

    @Test
    fun insertFailsBecauseStatusBecameFailed_keepsCommittedFiles_andRunsNoCleanupQuery() = runTest {
        val db = openDatabase()
        // Corruption reported by the insert itself: the status becomes Failed and the insert throws.
        val dao = CorruptionOnInsertDao(db.receiptDao(), failed)
        var committedDir: File? = null
        val repo = repository(dao, HookedReceiptFiles(context, afterCommit = { committedDir = it }))

        try {
            repo.createReceipt(listOf(scannerOutputFile(context, "a.jpg", jpegBytes())), ReceiptSource.SCAN)
            fail("Save should have failed")
        } catch (expected: SQLiteException) {
            // Expected.
        }

        assertFalse("No query may reach a Failed database", dao.countCalled)
        assertTrue("Files already in receipts/ are kept", committedDir!!.isDirectory)
        assertEquals(1, filesBelow(committedDir).size)
    }

    /** Delegates to the real DAO; the insert reports corruption (sets Failed) and throws without writing. */
    private class CorruptionOnInsertDao(
        real: ReceiptDao,
        private val failed: AtomicBoolean,
    ) : DelegatingReceiptDao(real) {
        var countCalled = false

        override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
            failed.set(true)
            throw SQLiteException("forced corruption during insert")
        }

        override suspend fun countByUuid(uuid: String): Int {
            countCalled = true
            return real.countByUuid(uuid)
        }
    }
}
