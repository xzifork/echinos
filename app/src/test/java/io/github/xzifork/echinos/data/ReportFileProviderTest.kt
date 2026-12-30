package io.github.xzifork.echinos.data

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.testutil.clearFileProviderRootCache
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * [ReportFileProvider] lends the text file of the last report and nothing else, read only. What it shares with the pictures'
 * provider ([ReadOnlyFileProvider]) is tested in [ReceiptShareProviderTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReportFileProviderTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver get() = context.contentResolver
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val authority = "${context.packageName}.report"
    private val name = "receipt-2026-11-03-1910.txt"

    @Before
    fun setUp() = clearFileProviderRootCache()

    private fun report(text: String): Uri =
        FileProvider.getUriForFile(context, authority, files.newReportFile(name).apply { writeText(text) })

    private fun read(uri: Uri) = resolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }

    @Test
    fun theFile_canOnlyBeRead_andIsGoneWithTheNextReport() {
        val uri = report("first")

        assertEquals("first", read(uri))
        assertEquals("text/plain", resolver.getType(uri))
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
            it.moveToFirst()
            assertEquals(name, it.getString(0))
        }
        for (mode in listOf("w", "wt", "wa", "rw", "rwt")) {
            assertThrows(mode, SecurityException::class.java) { resolver.openFileDescriptor(uri, mode) }
        }
        assertEquals(0, resolver.delete(uri, null, null))
        assertThrows(UnsupportedOperationException::class.java) { resolver.insert(uri, ContentValues()) }
        assertEquals("first", read(uri))

        val next = report("second")
        assertThrows("An old mail never sends the new report", FileNotFoundException::class.java) { read(uri) }
        assertEquals("second", read(next))
    }

    @Test
    fun nothingElse_canBeRead() {
        val uri = report("text")
        val dir = uri.pathSegments[1]
        val folder = File(context.cacheDir, "report/$dir")
        File(folder, "other.txt").writeText("x")
        File(context.cacheDir, "secret.txt").writeText("x")
        Files.createSymbolicLink(File(folder, "receipt-2026-11-03-1911.txt").toPath(), File(context.cacheDir, "secret.txt").toPath())
        val page = "receipts/3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69/0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"
        val bad = listOf(
            "report/$dir/other.txt", "report/$dir", "report", "report/$dir/$name/", "report/../secret.txt",
            "report/$dir/..%2F..%2Fsecret.txt", "report/$dir/receipt-2026-11-03-1911.txt", "cache/$dir/$name", page,
        )
        for (path in bad) {
            assertThrows(path, FileNotFoundException::class.java) { read(Uri.parse("content://$authority/$path")) }
        }
        assertNull(resolver.getType(Uri.parse("content://$authority/$page")))
    }
}
