import io.github.xzifork.echinos.data.LineReconstruction
import io.github.xzifork.echinos.data.extraction.PaperRow
import io.github.xzifork.echinos.data.extraction.Reading
import io.github.xzifork.echinos.data.extraction.ReceiptRules
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * OUT DIR...: rebuilds the rows of every DIR/<photo>.words, or of every text file a user sent with "Report mistake"
 * (.txt), and reads them with the app's rules.
 * Writes one line per file, its fields separated by \u0001 (score.py reads them).
 *
 * A page starts with "#V <variant> <width> <height> <ms>"; then one word per line: text, its four corners, and its
 * confidence, separated by \u0001. A page that could not be read has "#E" instead. A report has all pages of its receipt,
 * and before them the versions and the receipt's data as JSON, from which the day of the scan is taken.
 */
fun main(args: Array<String>) {
    val files = args.drop(1).flatMap { File(it).listFiles()!!.filter { file -> file.extension in setOf("words", "txt") } }
    val lines = files.sorted().parallelStream().map(::read).toList()
    File(args[0]).writeText(lines.joinToString("\n"))
}

private fun read(file: File): String {
    val lines = file.readLines()
    val starts = lines.indices.filter { lines[it].startsWith("#V ") }
    val rows = starts.zip(starts.drop(1) + lines.size).flatMap { (start, end) -> rows(lines.subList(start, end)) }
    val data = lines.take(starts.first()).joinToString("\n")
    val reading: Reading = ReceiptRules.read(rows, "\"ocr_status\": \"failed\"" !in data, capturedOn(data))
    return listOf(
        file.nameWithoutExtension, reading.merchant.orEmpty(), reading.date.orEmpty(), reading.isDateUnsure,
        reading.total.orEmpty(), reading.isTotalUnsure, rows.joinToString("\u0002") { it.text },
    ).joinToString("\u0001")
}

private fun rows(page: List<String>): List<PaperRow> {
    if (page.any { it.startsWith("#E ") }) return emptyList()
    val (width, height) = page.first().split(' ').drop(2).take(2).map { it.toInt() }
    val words = page.drop(1).map { it.split('\u0001') }.filter { it.size > 1 }.map { (text, corners, confidence) ->
        LineReconstruction.Word(text, corners.split(' ').map(String::toFloat).toFloatArray(), confidence.substringBefore(' ').toFloat())
    }
    val rebuilt = LineReconstruction.rebuild(words, width, height)
    return ReceiptRules.rows(rebuilt.text, rebuilt.confidences)
}

/** As in ReceiptExtraction.kt; the photos of the lab have no day of their own. */
private fun capturedOn(data: String): LocalDate {
    fun number(name: String) = Regex("\"$name\": (-?[0-9]+)").find(data)?.groupValues?.get(1)?.toLong()
    val millis = number("captured_at") ?: return LocalDate.of(2026, 12, 23)
    val offset = ZoneOffset.ofTotalSeconds(number("captured_utc_offset_min")!!.toInt() * 60)
    return Instant.ofEpochMilli(millis).atOffset(offset).toLocalDate()
}
