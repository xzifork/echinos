package io.github.xzifork.echinos.testutil

import android.content.Context
import io.github.xzifork.echinos.data.AppPreferences
import io.github.xzifork.echinos.data.MistakeReports
import io.github.xzifork.echinos.data.PageWords
import io.github.xzifork.echinos.data.ReceiptFiles
import io.github.xzifork.echinos.data.ReceiptWithPages

/** The reports of mistakes, with invented versions; the pages have no words unless a test gives them. */
internal fun mistakeReports(
    context: Context,
    preferences: AppPreferences = AppPreferences(context),
    wordsOf: suspend (ReceiptWithPages) -> Map<Int, PageWords> = { emptyMap() },
) = MistakeReports(ReceiptFiles(context.filesDir, context.cacheDir), preferences, wordsOf, versions = { "App: test" })
