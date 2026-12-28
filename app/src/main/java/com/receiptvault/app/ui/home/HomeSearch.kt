package com.receiptvault.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.savedstate.SavedState
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import com.receiptvault.app.data.PageText
import com.receiptvault.app.ui.ReceiptRow
import com.receiptvault.app.ui.STOP_TIMEOUT_MS
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/**
 * The search of the list ([HomeViewModel.search]). It only reads, and only while it is open: [receipts] are the list's
 * rows, and [pageTexts] loads what was read from them. A failure calls [onLoadFailed]. All functions are called on the main
 * thread.
 */
class HomeSearch(
    private val savedStateHandle: SavedStateHandle,
    private val receipts: Flow<List<ReceiptRow>>,
    private val pageTexts: () -> Flow<List<PageText>>,
    scope: CoroutineScope,
    private val onLoadFailed: (Throwable) -> Unit,
    private val zone: () -> ZoneId,
) {
    private val searches = MutableStateFlow(
        savedStateHandle.get<SavedState>(KEY_SEARCH)?.let { decodeFromSavedState(Search.serializer(), it) },
    )
    private var state by mutableStateOf(searches.value)

    /** What is searched for, or null while no search is open. Saved state. */
    var current: Search?
        get() = state
        private set(value) {
            state = value
            searches.value = value
            savedStateHandle[KEY_SEARCH] = value?.let { encodeToSavedState(Search.serializer(), it) }
        }

    /** The texts of the open search, so it shows its results at once when its screen comes back. */
    @Volatile
    private var texts: Map<Long, ReceiptText>? = null

    /** What the open search found; null while none is open, and until its first results are there. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<SearchResults?> = searches
        .map { it != null }
        .distinctUntilChanged()
        .flatMapLatest { isOpen ->
            if (isOpen) {
                search()
            } else {
                texts = null
                flowOf(null)
            }
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private fun search(): Flow<SearchResults?> {
        val loaded = pageTexts()
            .conflate()
            .map<_, Map<Long, ReceiptText>?> { pages -> ReceiptText.byReceipt(pages, texts).also { texts = it } }
            .onStart { emit(texts) }
        val index = combine(receipts, loaded) { rows, texts -> SearchIndex(rows, texts, zone(), LocalDate.now(zone()).year) }
        return combine(index, searches.filterNotNull(), ::Pair)
            // While a search runs, only the newest letter waits.
            .conflate()
            .map<_, SearchResults?> { (index, search) -> index.search(search) }
            .flowOn(Dispatchers.Default)
            .catch { e ->
                onLoadFailed(e)
                emit(null)
            }
    }

    fun open() {
        if (current == null) current = Search()
    }

    /** Ends the search and its filters. */
    fun close() {
        current = null
    }

    /** Changes the open search; does nothing once it ended. */
    fun change(edit: (Search) -> Search) {
        current = current?.let(edit)
    }

    companion object {
        /** Saved-state key of the open search. */
        private const val KEY_SEARCH = "search"
    }
}
