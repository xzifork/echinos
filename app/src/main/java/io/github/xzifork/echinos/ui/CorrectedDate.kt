package io.github.xzifork.echinos.ui

import java.time.LocalDate

/** The user changed the receipt's date to [date], or emptied it (null). */
data class CorrectedDate(val date: LocalDate?)
