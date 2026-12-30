package io.github.xzifork.echinos.testutil

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue

/**
 * The committed schema-version-1 database made by the version-1 code (app/src/test/resources/databases/), copied to
 * [name] in the app's databases directory. Returns the database file.
 */
fun installV1Fixture(context: Context, name: String): File {
    val target = context.getDatabasePath(name)
    target.parentFile!!.mkdirs()
    listOf("", "-wal", "-shm", "-journal").forEach { File(target.path + it).delete() }
    val stream = checkNotNull(context.classLoader.getResourceAsStream(V1_FIXTURE)) {
        "Missing test resource $V1_FIXTURE"
    }
    stream.use { input -> target.outputStream().use { input.copyTo(it) } }
    return target
}

const val V1_FIXTURE = "databases/v1-from-main.db"

/** Room's identity hash of schema version 1, as pinned in SchemaIdentityHashTest. */
const val V1_IDENTITY_HASH = "dfe86b19d08ac0097f4527aa44e92018"

/** The main file's bytes and the write-ahead log's bytes (null when there is none) of a database. */
class DatabaseFileState(val main: ByteArray, val wal: ByteArray?)

fun databaseFileState(databaseFile: File): DatabaseFileState {
    val wal = File(databaseFile.path + "-wal")
    return DatabaseFileState(databaseFile.readBytes(), if (wal.isFile) wal.readBytes() else null)
}

/**
 * The database is "byte-identical" to [before]: the main file byte for byte, and the WAL's content unchanged (a WAL
 * that existed is byte-identical; one that did not is absent or empty). `-shm` is never compared: a read-only open
 * may create it, and an empty WAL, next to the file.
 */
fun assertDatabaseUnchanged(before: DatabaseFileState, databaseFile: File) {
    assertArrayEquals("The main database file must not change", before.main, databaseFile.readBytes())
    val wal = File(databaseFile.path + "-wal")
    if (before.wal != null) {
        assertArrayEquals("The write-ahead log must not change", before.wal, wal.readBytes())
    } else {
        assertTrue("No write-ahead log content may appear", !wal.exists() || wal.length() == 0L)
    }
}

/** Runs [block] on a read-only connection that never deletes a corrupt file. */
private fun <T> readOnly(databaseFile: File, block: (SQLiteDatabase) -> T): T =
    SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY) {}.use(block)

fun readOnlyUserVersion(databaseFile: File): Int = readOnly(databaseFile) { it.version }

/** The first value of [sql]'s first row, a number. */
fun readOnlyLong(databaseFile: File, sql: String): Long = readOnlyRows(databaseFile, sql).first().first() as Long

/** The first value of [sql]'s first row, a text. */
fun readOnlyString(databaseFile: File, sql: String): String = readOnlyRows(databaseFile, sql).first().first() as String

/** Runs [block] on a read-write connection to [databaseFile] without Room (and without its pre-open check). */
fun <T> withRawDatabase(databaseFile: File, block: (SQLiteDatabase) -> T): T =
    SQLiteDatabase.openDatabase(
        databaseFile.path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
    ) {}.use(block)

/** Whether anything is left in the write-ahead log of [databaseFile]. */
fun walHasContent(databaseFile: File): Boolean = File(databaseFile.path + "-wal").length() > 0

/** Overwrites the SQLite file header, including the "SQLite format 3" magic string, with a garbage pattern. */
fun corruptTheHeader(databaseFile: File) = overwrite(databaseFile, offset = 0, length = 100)

/** Overwrites [length] bytes of [file] at [offset] with a garbage pattern. */
fun overwrite(file: File, offset: Long, length: Int) = RandomAccessFile(file, "rw").use { raf ->
    raf.seek(offset)
    raf.write(ByteArray(length) { 0xA5.toByte() })
}

/** Every row of [sql] as a list of column values (Long, String or null). */
fun readOnlyRows(databaseFile: File, sql: String): List<List<Any?>> =
    readOnly(databaseFile) { db ->
        db.rawQuery(sql, null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        (0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> null
                                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                else -> c.getString(i)
                            }
                        },
                    )
                }
            }
        }
    }

/** The column names of [table], in order. */
fun readOnlyColumns(databaseFile: File, table: String): List<String> =
    readOnlyRows(databaseFile, "PRAGMA table_info($table)").map { it[1] as String }

/**
 * The version-1 fixture at [name] plus one receipt (note "WAL only") that exists only in the write-ahead log, as a
 * killed process leaves it: made by copying a still-open database's main file and WAL with automatic checkpoints
 * off. Returns the database file; its WAL has content.
 */
fun installV1FixtureWithWalOnlyReceipt(context: Context, name: String): File {
    val target = installV1Fixture(context, name)
    val source = installV1Fixture(context, "wal_source_$name")
    withRawDatabase(source) { db ->
        db.rawQuery("PRAGMA wal_autocheckpoint = 0", null).use { it.moveToFirst() }
        db.execSQL(
            "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, note) " +
                "VALUES ('0b0b0b0b-0b0b-4b0b-8b0b-0b0b0b0b0b0b', 1795800000000, 60, 1795800000000, 'scan', 'WAL only')",
        )
        source.copyTo(target, overwrite = true)
        File(source.path + "-wal").copyTo(File(target.path + "-wal"), overwrite = true)
    }
    check(walHasContent(target)) { "The WAL must hold the receipt" }
    return target
}
