package io.github.xzifork.echinos.data.archive

import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.ReceiptEntity
import io.github.xzifork.echinos.data.ReceiptValues
import io.github.xzifork.echinos.testutil.ArchiveTestVault
import io.github.xzifork.echinos.testutil.MutableClock
import java.time.Instant
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Moving the receipts from Receipt Vault, the app's earlier name and to Android another app: a backup written by the code
 * of release 0.3.0 (app/src/test/resources/archives/receipt-vault-0.3.0.zip, synthetic content) is imported with every
 * image and everything the user typed. This test stays forever; never regenerate the file.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptVaultBackupTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-12-30T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    private val backup: Uri by lazy {
        val name = "receipt-vault-0.3.0.zip"
        val bytes = checkNotNull(javaClass.classLoader!!.getResourceAsStream("archives/$name")) { "Missing $name" }
            .use { it.readBytes() }
        vault.document(name, bytes)
    }

    private fun expected(
        uuid: String,
        addedAt: String,
        values: ReceiptValues,
        vararg pages: Pair<String, String>,
        source: String = "scan",
        capturedAt: String = addedAt,
        offsetMinutes: Int = 0,
        note: String? = null,
        updatedAt: String = addedAt,
        deletedAt: String? = null,
    ) = ArchiveTestVault.Snapshot(
        entity = ReceiptEntity(
            uuid = uuid,
            capturedAt = Instant.parse(capturedAt).toEpochMilli(),
            capturedUtcOffsetMin = offsetMinutes,
            addedAt = Instant.parse(addedAt).toEpochMilli(),
            source = source,
            note = note,
            updatedAt = Instant.parse(updatedAt).toEpochMilli(),
            deletedAt = deletedAt?.let { Instant.parse(it).toEpochMilli() },
            values = values,
        ),
        pageFileNames = pages.map { it.first },
        pageSha256 = pages.map { it.second },
    )

    private val expected = listOf(
        // Everything typed.
        expected(
            "379d88b1-c31f-4fba-a1f2-b8b37612203b",
            "2026-12-20T09:00:00.123Z",
            ReceiptValues(
                manualMerchant = "City Hardware · Café Ünïcode 🧾",
                manualDate = "2026-11-28",
                manualTotal = "42.85",
                manualSign = "$",
            ),
            "8a14d69d-dbe5-4c29-9646-ba6f01576178.jpg" to "36fcaa1aab72dbbab7220f0fff7fb5ec3df76a40b10b344e85483bbaa9057b8c",
            "69d5d10e-a6c1-483c-b222-cce5275b6970.jpg" to "76f61e4593b634553146bceeb9b60820bbba4e9379ffdd302e95d39aa0e3a179",
            note = "Paint for the fence\nCafé 🧾",
            updatedAt = "2026-12-20T09:05:00.456Z",
        ),
        // Every image format Robolectric can write, and a photo's own time.
        expected(
            "670264d5-3d1d-49d1-bb05-4c27fbbda530",
            "2026-12-20T10:00:00Z",
            ReceiptValues(manualDate = "2031-01-05", manualTotal = "-1200", manualCurrency = "EUR"),
            "3073cc3f-79fa-4bfd-8abf-86c09b474e43.jpg" to "dbf65b411bacc7e00285910bbcb39a4bd2c8a70b6784816de503fd1bdfad8abf",
            "a0f5e28a-05cf-4d98-9261-11b306559196.png" to "879c92dc8f4a40050931521e3db3d255af6a478b331087f78971056bc7ac1b7e",
            "c4932804-dce9-40d5-ab4d-6e9b21329558.webp" to "dac58c3bb945ffde8a8766e4ac81c41108f28b729157738913ab8c373da0c192",
            source = "import",
            capturedAt = "2026-11-03T09:22:05Z",
            offsetMinutes = 9 * 60,
        ),
        // Everything emptied: it stays empty, never unknown.
        expected(
            "3f1accb4-04aa-485c-ab56-c707ad3a6f4f",
            "2026-12-20T11:00:00Z",
            ReceiptValues(manualMerchant = "", manualDate = "", manualTotal = ""),
            "eebdc903-bc69-4b3f-bf44-be4203a455b5.jpg" to "8285a54b3776dad4947a4e3dc5e6a4d6b32a4ecd0a8d2f46ad7085c7c1c19ea2",
        ),
        // Only a note and a currency.
        expected(
            "1c38df75-9ec0-40e3-a335-df1075150b62",
            "2026-12-20T12:00:00Z",
            ReceiptValues(manualCurrency = "GBP"),
            "49e6e85d-8e60-4850-8a75-dcd92cf3484a.jpg" to "5ecb2d53ebd9533210bfeea8826a6ed08027a7be8b08ab34204b3528749ace9a",
            note = "Only a note",
        ),
        // Nothing typed.
        expected(
            "eea29f51-3b41-4101-992f-d83264542b86",
            "2026-12-20T13:00:00Z",
            ReceiptValues(assumedCurrency = "CAD"),
            "add9624b-e41c-44e4-9b75-7d6e0e7a9036.jpg" to "3b39d00b1884f37b9b6188d2a1759bad80c993d28c64bedf2c488f2688749f88",
        ),
        // In the trash.
        expected(
            "28a572cb-29ec-4cbd-a455-e56d27f3617a",
            "2026-12-20T14:00:00Z",
            ReceiptValues(manualMerchant = "99 Books"),
            "3493aebe-5c4a-4872-a4f7-cc47846c6499.jpg" to "26c8bfc18ff90019f6045321299c890b6428478c5a7aa9ae06407495e57e6c95",
            note = "In the trash",
            deletedAt = "2026-12-20T15:00:00.789Z",
        ),
    )

    private fun manifestOf(backup: Uri): String = ZipFile(vault.docs.file(backup)).use { zip ->
        zip.getInputStream(zip.getEntry(ArchiveFormat.MANIFEST_ENTRY)).readBytes().decodeToString()
    }

    @Test
    fun everyImageAndEverythingTyped_arrives() {
        assertTrue(manifestOf(backup).contains("\"format\": \"receipt-vault-archive\""))

        val summary = vault.importBackup(backup)

        assertEquals(ImportSummary(added = 6, addedToTrash = 1), summary)
        assertEquals(expected, vault.snapshot())
        for (page in expected.flatMap { vault.pageFiles(it.entity.uuid) }) {
            assertNotNull("${page.name} opens", BitmapFactory.decodeFile(page.path))
        }
    }

    @Test
    fun aNewBackupOfThem_hasTheNewMarker_andBringsBackTheSame() {
        vault.importBackup(backup)

        vault.export("new.zip")

        val newBackup = vault.docs.uri("new.zip")
        assertTrue(manifestOf(newBackup).contains("\"format\": \"echinos-archive\""))
        vault.wipe()
        vault.importBackup(newBackup)
        assertEquals(expected, vault.snapshot())
    }
}
