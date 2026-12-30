package io.github.xzifork.echinos.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

/**
 * Calls [onShown] with the ids of the receipts in view in a list, from top to bottom: when its screen comes to the top,
 * also again, and whenever they change while it is there. [receiptIdAt] is the receipt at an index of the list; null: none.
 */
@Composable
internal fun ReportShownReceipts(listState: LazyListState, onShown: (List<Long>) -> Unit, receiptIdAt: (index: Int) -> Long?) {
    val currentOnShown by rememberUpdatedState(onShown)
    val currentReceiptIdAt by rememberUpdatedState(receiptIdAt)
    val isCovered = LocalScreenInert.current
    LaunchedEffect(listState, isCovered) {
        if (isCovered) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { currentReceiptIdAt(it.index) } }
            .collect { currentOnShown(it) }
    }
}
