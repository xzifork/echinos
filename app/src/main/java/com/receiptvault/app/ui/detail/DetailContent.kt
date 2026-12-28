package com.receiptvault.app.ui.detail

import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import java.io.File
import java.time.LocalDate

/** One page of the receipt screen. */
@Immutable
data class DetailPage(
    /** Stable pager key. */
    val key: String,
    /** The page's image file, or null when it cannot be shown (missing file or invalid stored name). */
    val file: File?,
    /**
     * Where the page is stored (its validated path, whether or not the file exists), for Share, which checks the files
     * again when it is tapped; null when the stored name is invalid, or for the placeholder of a receipt without pages.
     */
    val storedFile: File? = file,
)

/** One time line in the receipt's expanded panel, for example "Photo taken" and "Tue, Nov 3, 2026, 6:22 PM". */
@Immutable
data class TimeLine(val kind: Kind, val millis: Long) {
    enum class Kind {
        /** "Scanned" with <captured_at>. */
        SCANNED,

        /** "Photo taken" with <captured_at>: an imported photo's own capture time. */
        PHOTO_TAKEN,

        /** "Added" with <added_at>. */
        ADDED,
    }
}

/**
 * The time lines a receipt shows. The only place that decides them (the screen never compares timestamps):
 * - a scan: "Scanned <captured_at>";
 * - an import whose `captured_at != added_at`: "Photo taken <captured_at>" and "Added <added_at>";
 * - an import whose `captured_at == added_at`: only "Added <added_at>", because that means no photo time was
 *   found (the import time was used).
 */
fun receiptTimeLines(source: String, capturedAtMillis: Long, addedAtMillis: Long): List<TimeLine> = when {
    source != ReceiptSource.IMPORT -> listOf(TimeLine(TimeLine.Kind.SCANNED, capturedAtMillis))
    capturedAtMillis != addedAtMillis -> listOf(
        TimeLine(TimeLine.Kind.PHOTO_TAKEN, capturedAtMillis),
        TimeLine(TimeLine.Kind.ADDED, addedAtMillis),
    )
    else -> listOf(TimeLine(TimeLine.Kind.ADDED, addedAtMillis))
}

/** A receipt, ready to display. */
@Immutable
data class ReceiptDetail(
    val id: Long,
    /** The receipt's permanent identity (UI model only; for the list's "New" mark). */
    val uuid: String,
    /** One of the [ReceiptSource] constants. */
    val source: String,
    val capturedAtMillis: Long,
    val addedAtMillis: Long,
    /** What the expanded panel shows, from [receiptTimeLines]. */
    val timeLines: List<TimeLine>,
    val values: ShownValues,
    /** Why a value is missing or marked, or null. */
    val status: DetailStatus?,
    val note: String?,
    /** The pages in page order; never empty (one placeholder page when the receipt has no stored pages). */
    val pages: List<DetailPage>,
    /** The number of stored pages (0 when the receipt has none), for the delete question. */
    val storedPageCount: Int,
) {
    /** Whether any page can be shown, and so shared or saved. */
    val hasImage: Boolean get() = pages.any { it.file != null }
}

/**
 * Why a value of the receipt is missing or marked.
 *
 * @param reading what unread pages wait for, while [status] is [ReadStatus.WAITING].
 * @param failedPages the numbers of the pages that could not be read, when only some could not; empty otherwise.
 * @param canReadAgain whether "Read again" is offered.
 */
@Immutable
data class DetailStatus(
    val status: ReadStatus,
    val reading: ReadingState = ReadingState.READING,
    val failedPages: List<Int> = emptyList(),
    val canReadAgain: Boolean = false,
)

/** The user changed the receipt's date to [date], or emptied it (null). */
data class CorrectedDate(val date: LocalDate?)

/** How the receipt screen was opened: from the list, or from the trash. */
enum class DetailMode {
    /** Opened from the list ([com.receiptvault.app.ui.ReceiptDetailKey]): the receipt is expected outside the trash. */
    ACTIVE,

    /** Opened from the trash ([com.receiptvault.app.ui.TrashedReceiptKey]): the receipt is expected in the trash. */
    TRASHED,
}

/** A receipt in the trash: when it was moved there, and how many days are left before it is deleted permanently. */
@Immutable
data class TrashedReceiptInfo(
    /** `deleted_at`: also the value a permanent delete from this screen must still find. */
    val movedAtMillis: Long,
    /** From [TrashRetention.daysLeft]; 0 means "deleted permanently soon". */
    val daysLeft: Int,
)

/** Why the receipt screen closes on its own. */
enum class CloseReason {
    /** The row does not exist (deleted permanently, or a stale id after process death). */
    GONE,

    /** Opened from the list, but the receipt is in the trash: the list shows "Moved to trash". */
    MOVED_TO_TRASH,

    /** Opened from the trash, but the receipt is out of it: the trash shows "Receipt restored". */
    RESTORED,
}

/** What the receipt screen shows. */
sealed interface DetailContent {
    /** Before Room's first answer: an empty background. Also kept after a failed query (the error screen shows). */
    data object Loading : DetailContent

    /** The receipt; [trash] is set exactly when the screen was opened from the trash. */
    data class Loaded(val receipt: ReceiptDetail, val trash: TrashedReceiptInfo? = null) : DetailContent

    /** Room reported a state this screen does not show: the screen closes (and says why, [reason]). */
    data class Closed(val reason: CloseReason) : DetailContent
}

/** A move to the trash, restore or permanent delete that failed; the screen shows a message once. */
enum class WriteFailure { MOVE_TO_TRASH, RESTORE, DELETE_PERMANENTLY }
