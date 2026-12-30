package io.github.xzifork.echinos.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.ArchiveTestVault
import io.github.xzifork.echinos.testutil.MutableClock
import io.github.xzifork.echinos.testutil.archiveItems
import io.github.xzifork.echinos.testutil.filesBelow
import io.github.xzifork.echinos.testutil.findReceiptByUuid
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.pngBytes
import io.github.xzifork.echinos.testutil.testArchiveReceipt
import io.github.xzifork.echinos.testutil.zipBytes
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A receipt directory without a row, and delete markers: the leftover rule deletes such a directory only for the uuid
 * being committed and only when every file in it is byte-identical to a page committed in the same step; import never
 * writes or removes markers, and the start-up rule "row exists → remove the marker only" keeps an imported receipt in
 * either order.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveImportLeftoverTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val vault = ArchiveTestVault(context, MutableClock(Instant.parse("2026-11-01T10:00:00Z")))
    private val receipt = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 101), "png" to pngBytes(width = 102)))
    private val uuid = receipt.receipt.uuid
    private val backup by lazy { vault.document("backup.zip", zipBytes(archiveItems(listOf(receipt)))) }

    @After
    fun tearDown() {
        vault.close()
    }

    private fun pagePath(page: Int): File = vault.files.pageFile(uuid, receipt.receipt.pages[page].fileName)

    /** receipts/<uuid>/ with the backup's pages (as an interrupted commit or delete leaves it), and no row. */
    private fun leftover(): File {
        receipt.receipt.pages.indices.forEach { i ->
            pagePath(i).apply {
                parentFile!!.mkdirs()
                writeBytes(receipt.images[i])
            }
        }
        return vault.files.receiptDir(uuid)
    }

    private fun assertImportedWithEveryFile() {
        assertNotNull(vault.database.findReceiptByUuid(uuid))
        receipt.receipt.pages.indices.forEach { assertArrayEquals(receipt.images[it], pagePath(it).readBytes()) }
        assertEquals(receipt.receipt.pages.map { it.fileName }.sorted(), vault.files.receiptDir(uuid).list()!!.sorted())
    }

    private fun finishPendingDeletesAtTheNextStart() = runBlocking {
        vault.newRepository().finishPendingDeletes()
    }

    @Test
    fun aProcessDeathBetweenTheRenameAndTheInsert_leavesALeftover_thatTheNextImportReplaces() {
        // The commit's files are in receipts/ when the process "dies" (the database goes away, files are kept).
        vault.afterCommit = {
            vault.failed.set(true)
            throw IllegalStateException("process death")
        }
        val first = vault.importBackup(backup)
        assertEquals(ImportSummary(failed = 1), first)
        assertTrue(vault.files.receiptDir(uuid).isDirectory)
        assertNull(vault.database.findReceiptByUuid(uuid))

        // The next start: a new repository, a working database.
        vault.failed.set(false)
        vault.afterCommit = {}
        vault.newRepository()
        val second = vault.importBackup(backup)

        assertEquals(1, second.added)
        assertImportedWithEveryFile()
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aLeftoverWithAFileThatDoesNotMatch_isUntouched() {
        val dir = leftover()
        File(dir, "${io.github.xzifork.echinos.testutil.randomUuid()}.jpg").writeBytes(jpegBytes(width = 103))
        val listing = vault.fileListing()

        val summary = vault.importBackup(backup)

        assertEquals(ImportSummary(failed = 1), summary)
        assertEquals(listing, vault.fileListing())
        assertNull(vault.database.findReceiptByUuid(uuid))
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aLeftoverWithALink_isUntouched() {
        val dir = leftover()
        val outside = File(context.filesDir, "outside.jpg").apply { writeBytes(receipt.images[0]) }
        Files.createSymbolicLink(File(dir, "link.jpg").toPath(), outside.toPath())
        val listing = filesBelow(context.filesDir)

        assertEquals(1, vault.importBackup(backup).failed)

        assertEquals(listing, filesBelow(context.filesDir))
        assertTrue(Files.isSymbolicLink(File(dir, "link.jpg").toPath()))
        assertTrue(outside.isFile)
    }

    @Test
    fun aLeftoverWithASubdirectory_isUntouched() {
        val dir = leftover()
        File(dir, "sub").mkdirs()
        val listing = vault.fileListing()

        assertEquals(1, vault.importBackup(backup).failed)

        assertEquals(listing, vault.fileListing())
        assertTrue(File(dir, "sub").isDirectory)
    }

    @Test
    fun aLeftoverWithOnlyMatchingFiles_isReplaced() {
        val dir = leftover()
        // Only one of the two pages: still nothing unique.
        assertTrue(pagePath(1).delete())

        assertEquals(1, vault.importBackup(backup).added)

        assertImportedWithEveryFile()
        assertTrue(dir.isDirectory)
    }

    @Test
    fun aMarkerWithoutRowOrDirectory_theReceiptIsAdded_andTheNextStartRemovesOnlyTheMarker() {
        vault.files.writeDeleteMarker(uuid)

        assertEquals(1, vault.importBackup(backup).added)
        assertTrue("Import never removes a marker", vault.files.deleteMarker(uuid).isFile)

        finishPendingDeletesAtTheNextStart()

        assertFalse(vault.files.deleteMarker(uuid).exists())
        assertImportedWithEveryFile()
    }

    @Test
    fun aMarkerAndALeftover_areReplaced_theMarkerStays_andTheNextStartRemovesOnlyTheMarker() {
        vault.files.writeDeleteMarker(uuid)
        leftover()

        assertEquals(1, vault.importBackup(backup).added)
        assertTrue(vault.files.deleteMarker(uuid).isFile)
        assertImportedWithEveryFile()

        finishPendingDeletesAtTheNextStart()

        assertFalse(vault.files.deleteMarker(uuid).exists())
        assertImportedWithEveryFile()
    }

    @Test
    fun finishPendingDeletes_runningBeforeTheCommit_keepsTheImportedReceipt() {
        vault.files.writeDeleteMarker(uuid)
        leftover()
        // Before the commit it finds no row: it finishes that delete (the leftover and the marker go).
        vault.aroundCommit = { id, before -> if (id == uuid && before) vault.repository.finishPendingDeletes() }

        assertEquals(1, vault.importBackup(backup).added)

        assertFalse(vault.files.deleteMarker(uuid).exists())
        assertImportedWithEveryFile()
    }

    @Test
    fun finishPendingDeletes_runningAfterTheCommit_keepsTheImportedReceipt() {
        vault.files.writeDeleteMarker(uuid)
        // After the commit it finds the row: it removes the marker only.
        vault.aroundCommit = { id, before -> if (id == uuid && !before) vault.repository.finishPendingDeletes() }

        assertEquals(1, vault.importBackup(backup).added)

        assertFalse(vault.files.deleteMarker(uuid).exists())
        assertImportedWithEveryFile()
    }
}
