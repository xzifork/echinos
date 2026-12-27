package com.receiptvault.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.receiptvault.app.data.LineReconstruction.Word
import com.receiptvault.app.data.MlKitTextReader
import com.receiptvault.app.data.readWords
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking

/**
 * Reads every photo in the app's "ocr" folder as the app does and writes its words (the format is in Bench.kt), and into
 * ".extra" what the recognizer finds on every page or piece squeezed to less height: the whole of it (W) and only its rows
 * that may be printed tall, cut out and put below each other (S). A word's text is followed by \u0002 and one character per
 * symbol: 33 + its confidence * 90.
 */
class OcrActivity : Activity() {
    private val client = MlKitTextReader().client

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = getExternalFilesDir("ocr")!!
        thread {
            dir.listFiles()!!.filter { it.extension.lowercase() in setOf("jpg", "png", "jpeg", "webp") }.sorted().forEach { photo ->
                val words = File(dir, photo.name + ".words")
                if (words.exists()) return@forEach
                extra.clear()
                val text = try { read(photo) } catch (e: Throwable) { "#V app 1 1 0\n#E $e\n" }
                File(dir, photo.name + ".extra").writeText(extra.toString())
                File(dir, photo.name + ".tmp").apply { writeText(text); renameTo(words) }
            }
            File(dir, "DONE").writeText("")
        }
    }

    private val extra = StringBuilder()

    private fun lines(words: List<Word>) =
        words.joinToString("") { "${it.text}\u0001${it.corners.joinToString(" ")}\u0001${it.confidence}\n" }

    private fun recognize(bitmap: Bitmap, rotation: Int): List<Word> =
        Tasks.await(client.process(InputImage.fromBitmap(bitmap, rotation))).textBlocks.flatMap { it.lines }.flatMap { it.elements }
            .mapNotNull { e ->
                val corners = e.cornerPoints?.takeIf { it.size == 4 }?.flatMap { listOf(it.x.toFloat(), it.y.toFloat()) } ?: return@mapNotNull null
                val symbols = e.symbols.joinToString("") { (33 + (it.confidence * 90).roundToInt().coerceIn(0, 90)).toChar().toString() }
                Word(e.text + "\u0002" + symbols, corners.toFloatArray(), e.confidence)
            }

    private fun read(photo: File): String {
        var spent = 0L
        val start = System.currentTimeMillis()
        val page = runBlocking {
            readWords(photo) { bitmap, rotation ->
                val t = System.currentTimeMillis()
                val words = recognize(bitmap, rotation)
                val end = System.currentTimeMillis()
                val sideways = rotation % 180 != 0
                val (w, h) = if (sideways) bitmap.height to bitmap.width else bitmap.width to bitmap.height
                extra.append("#N $w $h $rotation ${end - t}\n").append(lines(words))
                try { squeezed(bitmap, rotation, w, h, words) } catch (e: Throwable) { extra.append("#E $e\n") }
                spent += System.currentTimeMillis() - end
                words
            }
        } ?: error("cannot be decoded")
        return "#V app ${page.width} ${page.height} ${System.currentTimeMillis() - start - spent}\n" +
            lines(page.words.map { Word(it.text.substringBefore('\u0002'), it.corners, it.confidence) })
    }

    private fun squeezed(bitmap: Bitmap, rotation: Int, w: Int, h: Int, words: List<Word>) {
        for (s in listOf(.6f, .75f, .5f)) {
            val t = System.currentTimeMillis()
            val small = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { setRotate(rotation.toFloat()); postScale(1f, s) }, true)
            val found = recognize(small, 0)
            small.recycle()
            val ms = System.currentTimeMillis() - t
            extra.append("#W $s $ms\n").append(lines(found.map { x -> Word(x.text, FloatArray(8) { if (it % 2 == 0) x.corners[it] else x.corners[it] / s }, x.confidence) }))
        }
        val strips = strips(words, h)
        if (strips.isEmpty()) return
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { setRotate(rotation.toFloat()) }, true)
        for (s in listOf(.6f, .75f)) {
            val t = System.currentTimeMillis()
            var y = 24
            val places = strips.map { (from, to) -> y.also { y += ((to - from) * s).roundToInt() + 24 } }
            if (w.toLong() * y > 14_000_000) { extra.append("#S $s 0 toolarge\n"); continue }
            val sheet = Bitmap.createBitmap(w, max(y, (w * .8f).toInt()), Bitmap.Config.ARGB_8888)
            sheet.eraseColor(Color.WHITE)
            strips.forEachIndexed { i, (from, to) ->
                val part = Bitmap.createBitmap(upright, 0, from, w, to - from, Matrix().apply { setScale(1f, s) }, true)
                Canvas(sheet).drawBitmap(part, 0f, places[i].toFloat(), null)
                if (part !== upright) part.recycle()
            }
            val found = recognize(sheet, 0)
            sheet.recycle()
            val ms = System.currentTimeMillis() - t
            extra.append("#S $s $ms\n").append(
                lines(
                    found.mapNotNull { x ->
                        val i = places.indexOfLast { it - 12 <= (x.corners[1] + x.corners[5]) / 2 }
                        if (i < 0) null else Word(x.text, FloatArray(8) { if (it % 2 == 0) x.corners[it] else (x.corners[it] - places[i]) / s + strips[i].first }, x.confidence)
                    },
                ),
            )
        }
        if (upright !== bitmap) upright.recycle()
    }

    private class Row(val words: MutableList<Word>)

    private fun Word.high() = hypot(corners[6] - corners[0], corners[7] - corners[1])
    private fun Word.wide() = hypot(corners[2] - corners[0], corners[3] - corners[1])
    private fun Word.length() = text.indexOf('\u0002')
    private fun Word.middle() = (corners[1] + corners[3] + corners[5] + corners[7]) / 4
    private fun List<Float>.median() = sorted()[size / 2]

    /** The bands, from top to bottom, of the rows that are higher and narrower than the others, by deliberately loose limits. */
    private fun strips(words: List<Word>, height: Int): List<Pair<Int, Int>> {
        val usual = words.filter { it.length() >= 3 && it.wide() > 0 }
        if (usual.size < 8) return emptyList()
        val high = usual.map { it.high() }.median()
        val narrow = usual.map { it.high() / (it.wide() / it.length()) }.median()
        val rows = mutableListOf<Row>()
        for (word in words.sortedByDescending { it.high() }) {
            val row = rows.firstOrNull { r -> r.words[0].let { abs(it.middle() - word.middle()) < .5f * it.high() && word.high() > it.high() / 1.4f } }
            if (row == null) rows += Row(mutableListOf(word)) else row.words += word
        }
        val picked = rows.filter { r ->
            val h = r.words.map { it.high() }.median()
            val perLetter = r.words.sumOf { it.wide().toDouble() } / r.words.sumOf { it.length() }
            r.words.sumOf { it.length() } >= 2 && h >= 1.2f * high && h / perLetter >= 1.2f * narrow
        }
        return picked.map { r ->
            val h = r.words.map { it.high() }.median()
            val top = r.words.minOf { w -> (1..7 step 2).minOf { w.corners[it] } } - .6f * h
            val bottom = r.words.maxOf { w -> (1..7 step 2).maxOf { w.corners[it] } } + .6f * h
            top.toInt().coerceIn(0, height - 1) to bottom.toInt().coerceIn(1, height)
        }.filter { it.second - it.first > 10 }.sortedBy { it.first }
    }
}
