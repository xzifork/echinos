package com.receiptvault.app.ui

import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptListItem
import java.io.File

/** One row of the home list or the trash, ready to display. */
@Immutable
data class ReceiptRow(
    val id: Long,
    /** The receipt's permanent identity, so the list can scroll to a newly saved receipt. */
    val uuid: String,
    val addedAtMillis: Long,
    val pageCount: Int,
    /** First page's image file, decoded on the fly for the thumbnail; null if there is none. */
    val thumbnail: File?,
    val values: ShownValues = ShownValues(),
    /** Shown instead of [values] while they are all empty: why there are none; null: they are shown. */
    val status: ReadStatus? = null,
    /** Every page was read, so a missing date is "No date". */
    val isRead: Boolean = true,
    /** A page is not read yet; [isRead] is false also while only the rules have to run again. */
    val hasUnreadPages: Boolean = false,
    /** The user's note, or null when there is none. */
    val note: String? = null,
    /** The total in its stored form, for a search. */
    val amount: String? = null,
    /** The receipt came with the latest arrival and has not been opened since ("New"). */
    val isNew: Boolean = false,
)

/**
 * This receipt as a row whose thumbnail is in [files]; [reading] is what unread pages wait for, and [tag] is what a page
 * file that cannot be shown is logged under.
 */
internal fun ReceiptListItem.toRow(files: ReceiptFiles, reading: ReadingState, tag: String): ReceiptRow {
    val shown = values.shown()
    return ReceiptRow(
        id = id,
        uuid = uuid,
        addedAtMillis = addedAt,
        pageCount = pageCount,
        values = shown,
        status = if (shown.isEmpty) readStatus(values, pendingCount, hasFailedPages = false, reading) else null,
        isRead = pendingCount == 0 && values.isExtracted,
        hasUnreadPages = pendingCount > 0,
        note = note,
        amount = values.total,
        thumbnail = thumbnailFileName?.let { files.pageFileOrNull(uuid, it, tag, id) },
    )
}
