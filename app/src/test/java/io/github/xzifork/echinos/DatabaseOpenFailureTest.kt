package io.github.xzifork.echinos

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.xzifork.echinos.data.DatabaseBackup
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.testutil.TestApp
import io.github.xzifork.echinos.testutil.corruptTheHeader
import io.github.xzifork.echinos.testutil.overwrite
import io.github.xzifork.echinos.testutil.readOnlyLong
import io.github.xzifork.echinos.testutil.walHasContent
import io.github.xzifork.echinos.testutil.withRawDatabase
import io.github.xzifork.echinos.ui.error.DatabaseErrorTestTags
import io.github.xzifork.echinos.ui.home.HomeTestTags
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A database that cannot be used shows the database-error screen instead of crashing, and the database file stays
 * byte-for-byte unchanged: never deleted, recreated or modified (owner decision for corruption). Each case prepares the
 * file in its own Application class, before the app creates its container and opens the database through the real
 * start-up path.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DatabaseOpenFailureTest.NewerDatabaseApp::class)
class DatabaseOpenFailureTest {

    /** A database left by a newer build: newer user_version, and Room has no downgrade path. */
    class NewerDatabaseApp : TestApp() {
        override fun onCreate() {
            writeNewerDatabase(this)
            super.onCreate()
        }
    }

    /** A database whose header was overwritten with garbage: opening it already reports corruption. */
    class CorruptHeaderApp : TestApp() {
        override fun onCreate() {
            writeCorruptHeaderDatabase(this)
            super.onCreate()
        }
    }

    /**
     * A database that opens normally, but whose receipts table page is garbage, so the corruption is found only
     * later, by the home screen's list query.
     */
    class CorruptTableApp : TestApp() {
        override fun onCreate() {
            writeCorruptTableDatabase(this)
            super.onCreate()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val databaseFile: File
        get() = composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)

    private val backupsRoot: File
        get() = File(composeRule.activity.filesDir, DatabaseBackup.BACKUPS_DIR)

    @Test
    fun newerSchemaVersion_showsErrorScreen_andLeavesFileUntouched() {
        assertDatabaseErrorScreenShown()
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
        assertFalse("A newer file needs no safety copy", backupsRoot.exists())
    }

    @Test
    @Config(application = CorruptHeaderApp::class)
    fun corruptDatabaseFile_showsErrorScreen_andIsNeverDeletedOrRecreated() {
        assertDatabaseErrorScreenShown()
        // SQLite's default corruption handling deletes the file and Room then creates an empty database in its
        // place, which would show "No receipts yet". The corrupt file must instead stay exactly as it was.
        assertTrue("The database file must still exist", databaseFile.isFile)
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
        // Its version cannot be read, so a byte copy was made before Room tried to open it.
        assertArrayEquals(
            originalBytes,
            File(backupsRoot, "0001-unknown-to-v${ReceiptDatabase.VERSION}/${ReceiptDatabase.FILE_NAME}").readBytes(),
        )
    }

    @Test
    @Config(application = CorruptTableApp::class)
    fun corruptionFoundAfterOpening_showsErrorScreen_andLeavesFileUntouched() {
        assertDatabaseErrorScreenShown()
        val container = (composeRule.activity.application as EchinosApp).container
        // The database opened, so the corruption was found later (by the list query), and the connection was not
        // closed by a delete-on-corruption handler.
        assertTrue(container.database.openHelper.writableDatabase.isOpen)
        assertTrue("The database file must still exist", databaseFile.isFile)
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
    }

    private fun assertDatabaseErrorScreenShown() {
        val container = (composeRule.activity.application as EchinosApp).container
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 15_000)

        assertEquals(DatabaseStatus.Failed, container.databaseStatus.value)
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.database_error_title)).assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.do_not_uninstall), substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertIsDisplayed()
        // No "Close app": only a failed safety copy has it.
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.CLOSE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    companion object {
        /** One above the current version. */
        private const val NEWER_VERSION = ReceiptDatabase.VERSION + 1

        /** The database file's bytes as the app found them at start. */
        private lateinit var originalBytes: ByteArray

        fun writeNewerDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            // ... that a newer build has since upgraded to a newer version.
            withRawDatabase(file) { it.version = NEWER_VERSION }
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            originalBytes = file.readBytes()
        }

        fun writeCorruptHeaderDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            corruptTheHeader(file)
            originalBytes = file.readBytes()
        }

        fun writeCorruptTableDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            val rootPage = readOnlyLong(file, "SELECT rootpage FROM sqlite_master WHERE type = 'table' AND name = 'receipts'")
            val pageSize = readOnlyLong(file, "PRAGMA page_size").toInt()
            check(rootPage > 1) { "The receipts table must not share the schema page" }
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            overwrite(file, offset = (rootPage - 1) * pageSize, length = pageSize)
            originalBytes = file.readBytes()
        }

        /** A real database at the current version with one receipt, as Room creates it (WAL on), closed. */
        private fun writeCurrentDatabase(context: Context): File {
            ReceiptDatabase.build(context).apply {
                openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                        "VALUES ('3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69', 1795767000000, 0, 1795767000000, 'scan')",
                )
                close()
            }
            val file = context.getDatabasePath(ReceiptDatabase.FILE_NAME)
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            return file
        }
    }
}
