package io.github.xzifork.echinos

import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.util.Log
import io.github.xzifork.echinos.data.AppPreferences
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.data.DatabaseStatus
import io.github.xzifork.echinos.data.GallerySaver
import io.github.xzifork.echinos.data.LineReconstruction
import io.github.xzifork.echinos.data.MistakeReports
import io.github.xzifork.echinos.data.MlKitTextReader
import io.github.xzifork.echinos.data.PageRecognition
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.ReceiptDao
import io.github.xzifork.echinos.data.ReceiptDatabase
import io.github.xzifork.echinos.data.ReceiptExtraction
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptRepository
import io.github.xzifork.echinos.data.ReceiptStager
import io.github.xzifork.echinos.data.RecognitionWorker
import io.github.xzifork.echinos.data.RecognizerModel
import io.github.xzifork.echinos.data.archive.ArchiveDocuments
import io.github.xzifork.echinos.data.archive.ArchiveExporter
import io.github.xzifork.echinos.data.archive.ArchiveFormat
import io.github.xzifork.echinos.data.archive.ArchiveImporter
import io.github.xzifork.echinos.data.archive.ArchiveJobState
import io.github.xzifork.echinos.data.archive.ArchiveJobs
import io.github.xzifork.echinos.data.regionCurrency
import io.github.xzifork.echinos.data.systemVersions
import io.github.xzifork.echinos.data.update.AppUpdater
import io.github.xzifork.echinos.data.update.GitHubReleases
import io.github.xzifork.echinos.data.update.ReleaseAnswer
import io.github.xzifork.echinos.data.update.UpdateDownloads
import io.github.xzifork.echinos.data.update.UpdateMemory
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Manual dependency injection container: the long-lived objects (database, repository, file storage).
 * ViewModels get their dependencies from it through ViewModelProvider.Factory.
 *
 * Creating the container wipes filesDir/staging/ synchronously, before any save can start. Nothing else is wiped at
 * startup: not receipts/ and not the scanner's output in cacheDir, which may hold a scan whose result is delivered
 * after a process restart. Creating it opens nothing: [MainActivity] starts [openDatabase] when it is first created in
 * the process, and once the database is Ready, deletes that were confirmed but interrupted are finished, the trash's
 * 30-day rule is applied and text recognition of the pending pages starts. A process another app starts in the
 * background to read a shared image, or that Android starts for leftover recognition work, runs none of it.
 *
 * @param buildDatabase builds the database with the container's hooks; replaceable only so tests can use test
 *   migrations or a failing safety copy.
 * @param wrapDao replaceable only so tests can watch or fail single DAO calls of the whole app.
 */
class AppContainer(
    context: Context,
    databaseName: String = ReceiptDatabase.FILE_NAME,
    /** The app's clock: UTC instants for every stored time, and the phone's current zone. */
    val clock: Clock = SystemClockInCurrentZone,
    buildDatabase: (context: Context, name: String, hooks: ReceiptDatabase.OpenHooks) -> ReceiptDatabase =
        { c, name, hooks -> ReceiptDatabase.build(c, name, hooks) },
    wrapDao: (ReceiptDao) -> ReceiptDao = { it },
    /** How export and import reach the picked document; replaceable only so tests can use files. */
    archiveDocuments: ArchiveDocuments? = null,
    /** Save to gallery's MediaStore access; replaceable only so tests can use a fake gallery. */
    gallerySaver: GallerySaver? = null,
    /** Text recognition of one decoded page; replaceable only so tests can use a fake recognizer. */
    recognize: (suspend (Bitmap, Int) -> List<LineReconstruction.Word>)? = null,
    /** What the recognizer's model is waiting for, if anything; replaceable only so tests can fake it. */
    ensureRecognizerModel: (suspend () -> ReadingState)? = null,
    /** Starts a text recognition run ([RecognitionWorker.enqueue]); replaceable only so tests can watch or fail it. */
    private val enqueueRecognition: (Context) -> Unit = RecognitionWorker::enqueue,
    /**
     * What GitHub answers about the newest version; null in the debug app, a separate app that no release can update
     * (BuildConfig.DEBUG is false there, too: it is built like the release). Replaceable only so tests never ask the real
     * one.
     */
    askGitHub: (() -> ReleaseAnswer)? =
        if (BuildConfig.BUILD_TYPE == "debug") null else GitHubReleases(isNoGooglePlay = BuildConfig.FLAVOR == "noGooglePlay")::newest,
    /** Android's download service for updates; replaceable only so tests can play it. */
    updateDownloads: UpdateDownloads? = null,
) {
    private val appContext: Context = context.applicationContext

    /** Application-scoped work that must outlive screens, such as saving or deleting a receipt or writing a note. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** How many saves of receipts run in [appScope]; they outlive the screen that started them. */
    val savesInProgress = MutableStateFlow(0)

    val receiptFiles: ReceiptFiles = ReceiptFiles(appContext.filesDir, appContext.cacheDir).also { it.wipeStaging() }

    private val openStarted = AtomicBoolean(false)
    private val _databaseStatus = MutableStateFlow<DatabaseStatus>(DatabaseStatus.Opening)

    /** Whether the database opened; the UI reads the database only once this is [DatabaseStatus.Ready]. */
    val databaseStatus: StateFlow<DatabaseStatus> = _databaseStatus.asStateFlow()

    /**
     * Whether this process's pre-open check required a safety copy (the file was not at the current version). Then
     * this start may have upgraded the database, and nothing is deleted automatically until the next start.
     */
    private val copyRequired = AtomicBoolean(false)

    /**
     * When SQLite reports corruption, while opening or in any later query, the status becomes
     * [DatabaseStatus.Failed] for the rest of the session, so the database-error screen is shown. The file is
     * never deleted, recreated or modified (see [ReceiptDatabase.build]). When a required safety copy fails, the
     * status becomes [DatabaseStatus.BackupFailed] before the failing access throws, whoever made it.
     */
    val database: ReceiptDatabase = buildDatabase(
        appContext,
        databaseName,
        ReceiptDatabase.OpenHooks(
            onCorruption = ::markDatabaseFailed,
            onBackupFailed = ::onBackupFailed,
            onCopyRequired = { copyRequired.set(true) },
        ),
    )

    private val dao: ReceiptDao = wrapDao(database.receiptDao())

    val receiptRepository: ReceiptRepository = ReceiptRepository(
        dao = dao,
        files = receiptFiles,
        stager = ReceiptStager(receiptFiles, appContext.contentResolver),
        clock = clock,
        isDatabaseFailed = ::isDatabaseFailed,
        onPagesAdded = ::requestRecognition,
    )

    val preferences: AppPreferences = AppPreferences(appContext)

    /**
     * Save to gallery: copies of one receipt's pages into the gallery, only on the user's tap. The receipt screen runs
     * each save while it shows its progress dialog.
     */
    val gallerySaver: GallerySaver = gallerySaver ?: GallerySaver(appContext)

    private val version: PackageInfo? = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0)
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the app version", e)
        null
    }

    /**
     * Backup export and import: one job at a time, in [appScope], so it keeps running when the activity is recreated.
     * No service, no wake lock: it runs while the app is open.
     */
    val archiveJobs: ArchiveJobs = run {
        val documents = archiveDocuments ?: ArchiveDocuments.of(appContext.contentResolver)
        ArchiveJobs(
            scope = appScope,
            exporter = ArchiveExporter(
                repository = receiptRepository,
                files = receiptFiles,
                documents = documents,
                clock = clock,
                appVersionName = version?.versionName.orEmpty(),
                appVersionCode = version?.longVersionCode ?: 0L,
                readme = { appContext.assets.open(ArchiveFormat.README_ASSET).use { it.readBytes() } },
                awaitRecognitionIdle = { pageRecognition.awaitNoPageInFlight() },
            ),
            importer = ArchiveImporter(
                repository = receiptRepository,
                files = receiptFiles,
                documents = documents,
                clock = clock,
                awaitRecognitionIdle = { pageRecognition.awaitNoPageInFlight() },
            ),
            onRecognitionStuck = { preferences.recognitionStuck = true },
        )
    }

    /**
     * The app's own updates. Created with the app's screen ([MainActivity]), never in a process without it, and independent
     * of the database: a phone whose receipts cannot be opened still finds its update. Null in an app that nothing updates;
     * the screens then offer no update.
     */
    val updater: AppUpdater? by lazy(LazyThreadSafetyMode.NONE) {
        askGitHub?.let {
            AppUpdater(
                installed = version?.versionName.orEmpty(),
                memory = UpdateMemory(appContext),
                downloads = updateDownloads ?: UpdateDownloads(appContext),
                askGitHub = it,
                mayInstall = appContext.packageManager::canRequestPackageInstalls,
                hasList = { !isDatabaseFailed() },
                clock = clock,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            )
        }
    }

    private val textReader = MlKitTextReader()

    /**
     * Background text recognition of every pending page ([RecognitionWorker] runs it). It reads only while the database
     * is Ready in this process and no export or import runs; an export or import waits for the page being read before
     * it writes.
     */
    val pageRecognition: PageRecognition = PageRecognition(
        dao = dao,
        files = receiptFiles,
        isDatabaseReady = { _databaseStatus.value == DatabaseStatus.Ready },
        isArchiveJobActive = { archiveJobs.state.value != ArchiveJobState.Idle },
        ensureModel = ensureRecognizerModel ?: RecognizerModel.create(
            appContext,
            api = { textReader.client },
            onInstalled = ::requestRecognition,
        )::ensureAvailable,
        recognize = recognize ?: textReader::read,
        awaitRecognizerIdle = textReader::awaitIdle,
        takeSkipFlag = { preferences.recognitionStuck.also { if (it) preferences.recognitionStuck = false } },
        extract = ReceiptExtraction(dao, currency = { regionCurrency() })::extractAll,
    )

    /** "Report mistake": the text file for the mail app. */
    val mistakeReports: MistakeReports = MistakeReports(
        files = receiptFiles,
        wordsOf = pageRecognition::wordsOf,
        versions = { systemVersions(appContext) },
    )

    /** The text file of the last report goes with the first opening of the app a day later. */
    fun deleteOldReport() {
        appScope.launch { receiptFiles.deleteOldReport(clock.millis()) }
    }

    /**
     * Starts a text recognition run (after the runs queued before it). Never fails: a page that is not read now stays
     * pending and is read by a later run (docs/CONSTRAINTS.md, rule 18).
     */
    fun requestRecognition() {
        try {
            enqueueRecognition(appContext)
        } catch (e: Exception) {
            Log.w(TAG, "Could not start text recognition; the pending pages are read later", e)
        }
    }

    /**
     * The start-up work, started by [MainActivity] when it is first created in the process (never when the process only
     * serves a shared image). Opens (and, on first start, creates or upgrades) the database in the background. The open
     * first runs the pre-upgrade safety copy when one is required; a save that reaches the database first runs it the
     * same way. A failure only sets [DatabaseStatus.Failed] (or [DatabaseStatus.BackupFailed]); the database file is
     * left exactly as it is.
     *
     * Once the status is [DatabaseStatus.Ready] (never while Opening or after a failure), deletes that were interrupted
     * are finished ([ReceiptRepository.finishPendingDeletes]; only receipts whose delete was confirmed are touched;
     * this is not a sweep), and then receipts that have been in the trash for 30 days are deleted permanently
     * ([ReceiptRepository.purgeExpiredTrash]). In a start whose open required a safety copy, neither runs: the copies
     * hold no image files, so a migration that went wrong must be seen before any file goes. Both run at the next start
     * (the next process whose screen opens). Text recognition ([pageRecognition]) is requested in every start once
     * Ready, again whenever an export or import ends, and whenever the app comes back to the screen; it writes only the
     * pages' OCR columns and what the rules found.
     *
     * @return the start-up work (open, finishing interrupted deletes, purge), or null when it was already started;
     *   calling this again does nothing.
     */
    fun openDatabase(): Job? {
        if (!openStarted.compareAndSet(false, true)) return null
        return appScope.launch {
            val opened = try {
                database.openHelper.writableDatabase
                true
            } catch (e: Exception) {
                Log.e(TAG, "Database open failed; showing the database-error screen", e)
                false
            }
            // Only from Opening: a corruption report or a failed safety copy during the open has already set the
            // status, which must stay.
            _databaseStatus.compareAndSet(
                DatabaseStatus.Opening,
                if (opened) DatabaseStatus.Ready else DatabaseStatus.Failed,
            )
            if (_databaseStatus.value != DatabaseStatus.Ready) return@launch
            // Text recognition reads the pages left from earlier starts now, and again whenever an export or import
            // ends (it pauses while one runs). It writes only the OCR columns and what the rules found, so it also runs in
            // a start that needed a safety copy.
            appScope.launch {
                archiveJobs.state.collect { state -> if (state == ArchiveJobState.Idle) requestRecognition() }
            }
            if (copyRequired.get()) {
                Log.i(TAG, "This start needed a safety copy before opening; nothing is deleted automatically now")
                return@launch
            }
            logFailure("Could not finish interrupted deletes; retrying at the next start") {
                receiptRepository.finishPendingDeletes()
            }
            logFailure("The trash purge stopped; the rest is purged at a later start") {
                receiptRepository.purgeExpiredTrash()
            }
        }
    }

    private suspend fun logFailure(message: String, work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, message, e)
        }
    }

    /**
     * The single source of truth for "the database is unusable": true once the status is [DatabaseStatus.Failed] or
     * [DatabaseStatus.BackupFailed]. Every write path checks it; nothing is written to the database for the rest of
     * the session.
     */
    fun isDatabaseFailed(): Boolean = _databaseStatus.value.let {
        it == DatabaseStatus.Failed || it is DatabaseStatus.BackupFailed
    }

    /**
     * Sets [DatabaseStatus.Failed] for the rest of the session (it is never cleared), so the database-error
     * screen is shown and every write is refused. Called on corruption, and when the home list or receipt query
     * fails after the database opened. The database file is left exactly as it is. Does nothing while the status is
     * [DatabaseStatus.BackupFailed], which is final.
     */
    fun markDatabaseFailed() {
        _databaseStatus.update { if (it is DatabaseStatus.BackupFailed) it else DatabaseStatus.Failed }
    }

    /** A required safety copy failed (only from [DatabaseStatus.Opening]). */
    private fun onBackupFailed(failure: DatabaseBackupFailure) {
        _databaseStatus.compareAndSet(DatabaseStatus.Opening, DatabaseStatus.BackupFailed(failure))
    }

    private companion object {
        const val TAG = "AppContainer"
    }
}

/**
 * The system clock in the phone's current time zone, read on every call, so a time-zone change while the app
 * runs is reflected in the stored UTC offset of the next capture.
 */
private object SystemClockInCurrentZone : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
}
