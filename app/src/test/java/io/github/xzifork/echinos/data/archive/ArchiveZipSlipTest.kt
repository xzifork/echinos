package io.github.xzifork.echinos.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.ArchiveTestVault
import io.github.xzifork.echinos.testutil.MutableClock
import io.github.xzifork.echinos.testutil.ZipItem
import io.github.xzifork.echinos.testutil.archiveItems
import io.github.xzifork.echinos.testutil.entryName
import io.github.xzifork.echinos.testutil.filesBelow
import io.github.xzifork.echinos.testutil.jpegBytes
import io.github.xzifork.echinos.testutil.testArchiveReceipt
import io.github.xzifork.echinos.testutil.zipBytes
import java.io.File
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * No path ever comes from the archive: entries with `..`, absolute names, backslashes or NUL can never match an
 * expected name, so they are read through and never written anywhere. Robolectric runs the host JDK's java.util.zip,
 * which returns such entries (and the reader skips them); on the phone (Android 14+) the platform ends the stream
 * instead, which is safe too.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveZipSlipTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val vault = ArchiveTestVault(context, MutableClock(Instant.parse("2026-11-01T10:00:00Z")))

    @After
    fun tearDown() {
        vault.close()
    }

    @Test
    fun hostileNames_areSkipped_andNothingIsWrittenOutsideStagingsValidatedNames() {
        val receipt = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 91)))
        val uuid = receipt.receipt.uuid
        val evil = "EVIL-CONTENT".toByteArray()
        val hostile = listOf(
            "../x",
            "../../../../../../tmp/evil.jpg",
            "/abs",
            "/data/data/io.github.xzifork.echinos/files/receipts/$uuid/1.jpg",
            "receipts/$uuid/../../evil.jpg",
            "receipts/$uuid/../../../databases/echinos.db",
            "receipts\\$uuid\\1.jpg",
            "..\\..\\evil.jpg",
            "receipts/$uuid/1.jpg\u0000.txt",
            "receipts/$uuid/./1.jpg",
            "receipts//$uuid/1.jpg",
        ).map { ZipItem(it, evil) }
        // The hostile entries come right before the real image, so a reader that wrote them would do it first.
        val items = archiveItems(listOf(receipt))
        val image = items.indexOfFirst { it.name == entryName(receipt.receipt, 0) }
        items.addAll(image, hostile)
        val uri = vault.document("hostile.zip", zipBytes(items))
        val dataDir = context.dataDir.canonicalFile
        val before = filesBelow(dataDir).toSet()

        val summary = vault.importBackup(uri)

        assertEquals(1, summary.added)
        val created = filesBelow(dataDir).toSet() - before
        val pageName = vault.pageFiles(uuid).single().name
        assertEquals(setOf("files/receipts/$uuid/$pageName"), created)
        // The hostile bytes are nowhere: not in the app's data directory, not next to it.
        (filesBelow(dataDir).map { File(dataDir, it) } + dataDir.parentFile!!.listFiles().orEmpty().filter { it.isFile })
            .forEach { assertTrue(it.path, !it.readBytes().contentEquals(evil)) }
        assertTrue(vault.stagingIsEmpty())
    }
}
