package io.github.xzifork.echinos.data.archive

/** The stages of an export (the first three) and of an import, in order. */
enum class ArchivePhase(val isImport: Boolean) {
    READING(isImport = false),
    WRITING(isImport = false),
    VERIFYING(isImport = false),

    /** An import's phase A. */
    CHECKING(isImport = true),

    /** An import's phase B. */
    ADDING(isImport = true),
}

/**
 * How far the current [phase] of a job is: image bytes of the phase's total, or, for [ArchivePhase.ADDING], receipts of
 * those in the file. [total] is null before the job's first report.
 */
data class ArchiveProgress(val phase: ArchivePhase, val done: Long = 0, val total: Long? = null)

/** Passes a job's progress on to [report]: the start of every phase, and in between at most one report every 100 ms. */
internal class ProgressReports(private val report: (ArchiveProgress) -> Unit) {
    private var lastNanos = System.nanoTime()

    fun start(phase: ArchivePhase, total: Long) = send(ArchiveProgress(phase, 0, total))

    fun update(phase: ArchivePhase, done: Long, total: Long) {
        if (System.nanoTime() - lastNanos >= INTERVAL_NANOS) send(ArchiveProgress(phase, done, total))
    }

    private fun send(progress: ArchiveProgress) {
        lastNanos = System.nanoTime()
        report(progress)
    }

    private companion object {
        const val INTERVAL_NANOS = 100_000_000L
    }
}
