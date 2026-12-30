package io.github.xzifork.echinos.ui.detail

import androidx.compose.runtime.Immutable
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.TrashRetention
import io.github.xzifork.echinos.ui.ReadStatus
import io.github.xzifork.echinos.ui.ShownValues
import java.io.File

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

/** A receipt, ready to display. */
@Immutable
data class ReceiptDetail(
    val id: Long,
    /** The receipt's permanent identity (UI model only; for the list's "New" mark). */
    val uuid: String,
    val capturedAtMillis: Long,
    val addedAtMillis: Long,
    val values: ShownValues,
    /** Why a value is missing or marked, or null. */
    val status: DetailStatus?,
    val note: String?,
    /** The pages in page order; never empty (one placeholder page when the receipt has no stored pages). */
    val pages: List<DetailPage>,
    /** The number of stored pages (0 when the receipt has none), for the delete question. */
    val storedPageCount: Int,
    /** Whether "Report mistake" is offered: the app got a value wrong and it was not reported yet. */
    val canReport: Boolean = false,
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

/** How the receipt screen was opened: from the list, or from the trash. */
enum class DetailMode {
    /** Opened from the list ([io.github.xzifork.echinos.ui.ReceiptDetailKey]): it is expected outside the trash. */
    ACTIVE,

    /** Opened from the trash ([io.github.xzifork.echinos.ui.TrashedReceiptKey]): it is expected in the trash. */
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
