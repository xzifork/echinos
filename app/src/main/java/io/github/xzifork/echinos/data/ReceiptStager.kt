package io.github.xzifork.echinos.data

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A new receipt, ready to be committed: its pages [pageFileNames] (in page order) are complete in staging/<uuid>/. */
class StagedReceipt(val entity: ReceiptEntity, val pageFileNames: List<String>)

/**
 * The first phase of a save ([ReceiptRepository.createReceipt]), without the storage lock: the pages of a scan or an
 * import become checked files in staging/<uuid>/.
 */
class ReceiptStager(
    private val files: ReceiptFiles,
    private val contentResolver: ContentResolver,
    /**
     * The header check every page must pass: this phone can read the image's dimensions from its header. Replaceable
     * only so tests can accept HEIC, whose headers Robolectric cannot read.
     */
    private val hasReadableImageHeader: (File) -> Boolean = Companion::hasImageBounds,
) {
    /**
     * Copies every page of [sources] into staging/<uuid>/, detects its format from the staged bytes, renames it to its
     * final name, checks its header and, for imports, reads its photo time. When it fails, the caller deletes what is in
     * staging/<uuid>/.
     */
    suspend fun prepare(
        uuid: String,
        sources: List<Uri>,
        source: String,
        now: Instant,
        zone: ZoneId,
    ): StagedReceipt {
        val stagingDir = files.stagingDir(uuid)
        if (!stagingDir.mkdirs()) throw IOException("Could not create $stagingDir")
        val pageFileNames = mutableListOf<String>()
        val photoTimes = mutableListOf<CaptureTime?>()
        sources.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            val page = index + 1
            val pageUuid = files.newPageUuid()
            val part = files.stagingPartFile(uuid, pageUuid)
            stageSource(uri, part)
            if (part.length() <= 0L) throw IOException("Page $page is empty")

            // The format comes from the staged file's own bytes, never from the source's MIME type.
            val format = ImageFormats.detect(ImageFormats.readHeader(part))
                ?: throw UnsupportedImageException("Page $page is not JPEG, PNG, WebP or HEIC")
            if (source == ReceiptSource.SCAN && format != ImageFormat.JPEG) {
                throw UnsupportedImageException("Scanned page $page is $format, not JPEG")
            }
            val fileName = files.renameStagedPart(uuid, pageUuid, format.extension)
            val staged = files.stagingPageFile(uuid, fileName)

            // A supported signature whose header this phone cannot read is unreadable, not an unsupported format.
            if (!hasReadableImageHeader(staged)) throw IOException("Page $page has no readable image header")

            if (source == ReceiptSource.IMPORT) photoTimes += readPhotoTime(staged, page, now, zone)
            pageFileNames += fileName
        }
        FileTrees.syncDirectory(stagingDir)

        // Only an import has photo times; a scan was captured when it is saved.
        val capturedAt = PhotoCaptureTime.forReceipt(photoTimes, now, zone)
        val entity = ReceiptEntity(
            uuid = uuid,
            capturedAt = capturedAt.instant.toEpochMilli(),
            capturedUtcOffsetMin = capturedAt.utcOffsetMinutes,
            addedAt = now.toEpochMilli(),
            source = source,
            updatedAt = now.toEpochMilli(),
        )
        return StagedReceipt(entity, pageFileNames)
    }

    /** Copies [uri] as it is (streamed, nothing decoded or peeked) into [target], then syncs it to storage. */
    private fun stageSource(uri: Uri, target: File) {
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("Could not open $uri")
            FileTrees.copyAndSync(input, target)
        } catch (e: SecurityException) {
            // A picked photo's read grant ends with MainActivity's task; it can end while the photo is opened or while
            // it is being read.
            Log.w(TAG, "Read permission for the picked photo is gone: $uri", e)
            throw e
        }
    }

    /**
     * The photo time of one imported page, read from its staged copy (so the source is opened only once), or null.
     * Never fails the import: corrupt or hostile metadata can make the parser throw anything (for example an
     * OutOfMemoryError for a huge declared chunk length), and that only means "no photo time".
     * The file is opened read-only and saveAttributes() is never called, so it cannot change.
     */
    private fun readPhotoTime(file: File, page: Int, importTime: Instant, zone: ZoneId): CaptureTime? =
        try {
            FileInputStream(file).use { input ->
                val exif = ExifInterface(input)
                PhotoCaptureTime.parse(
                    dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    offsetTimeOriginal = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                    zone = zone,
                    importTime = importTime,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Could not read the photo time of page $page; using the import time", e)
            null
        }

    companion object {
        private const val TAG = "ReceiptStager"

        /**
         * The default header check: BitmapFactory reads the image's dimensions from its header (no pixel data is
         * decoded, so it is cheap even for large photos). It proves that this phone recognizes the format and can
         * read the header, not that the whole image decodes.
         */
        fun hasImageBounds(file: File): Boolean {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            return options.outWidth > 0 && options.outHeight > 0
        }
    }
}

/**
 * A page is not one of the supported formats (JPEG, PNG, WebP, HEIC; a scanned page must be JPEG), detected from
 * its own bytes. Nothing of the receipt was saved.
 */
class UnsupportedImageException(message: String) : IOException(message)
