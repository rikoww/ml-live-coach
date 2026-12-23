package com.mlcoach.offline.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mlcoach.offline.coach.OcrLine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** @param pitRight angka di pit kanan bawah minimap; @param pitLeft di pit kiri atas. */
data class ScreenText(val lines: List<OcrLine>, val pitRight: List<String>, val pitLeft: List<String>)

/** ML Kit Text Recognition dengan model Latin yang tertanam di APK; berjalan sepenuhnya di HP. */
class OfflineOcr {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** @param boardLikely minimap tidak terlihat, jadi papan skor mungkin sedang dibuka. */
    suspend fun read(frame: Bitmap, boardLikely: Boolean): ScreenText {
        val lines = readLines(frame)
        if (frame.width < frame.height) return ScreenText(lines, emptyList(), emptyList())
        if (boardLikely) return ScreenText(readBoard(frame) + lines, emptyList(), emptyList())
        return ScreenText(lines, readPit(frame, 200, 135), readPit(frame, 113, 49))
    }

    /** Nama hero dan gold di papan skor kecil, jadi kolomnya dibaca dengan perbesaran. */
    private suspend fun readBoard(frame: Bitmap): List<OcrLine> =
        readZoomed(frame, 0.10f, 0.08f, 0.32f, 0.90f) +
            readZoomed(frame, 0.36f, 0.13f, 0.66f, 0.90f) +
            readZoomed(frame, 0.66f, 0.25f, 0.84f, 0.90f)

    /** Angka hitung mundur hanya setinggi belasan piksel, jadi dipotong dan diperbesar 4x. */
    private suspend fun readPit(frame: Bitmap, left: Int, top: Int): List<String> {
        val scale = frame.height / 720f
        val width = (56 * scale).toInt()
        val height = (47 * scale).toInt()
        val crop = Bitmap.createBitmap(frame, (left * scale).toInt(), (top * scale).toInt(), width, height)
        val zoomed = Bitmap.createScaledBitmap(crop, width * 4, height * 4, true)
        try {
            return recognize(zoomed) { it }.map { it.first }
        } finally {
            if (zoomed !== crop) zoomed.recycle()
            crop.recycle()
        }
    }

    private suspend fun readLines(frame: Bitmap): List<OcrLine> {
        // Angka jam dan skor kecil di layar 720p, jadi strip atas dibaca lagi dengan perbesaran 2x.
        return readZoomed(frame, 0.25f, 0f, 0.91f, 0.18f) + recognize(frame) { it }.toOcrLines(frame)
    }

    /** Membaca satu area (pecahan 0..1 dari layar) dengan perbesaran; posisi hasilnya tetap mengacu ke layar penuh. */
    private suspend fun readZoomed(frame: Bitmap, left: Float, top: Float, right: Float, bottom: Float): List<OcrLine> {
        val x = (frame.width * left).toInt()
        val y = (frame.height * top).toInt()
        val width = (frame.width * (right - left)).toInt()
        val height = (frame.height * (bottom - top)).toInt()
        val crop = Bitmap.createBitmap(frame, x, y, width, height)
        val zoomed = Bitmap.createScaledBitmap(crop, width * ZOOM, height * ZOOM, true)
        try {
            return recognize(zoomed) { box ->
                Rect(x + box.left / ZOOM, y + box.top / ZOOM, x + box.right / ZOOM, y + box.bottom / ZOOM)
            }.toOcrLines(frame)
        } finally {
            if (zoomed !== crop) zoomed.recycle()
            if (crop !== frame) crop.recycle()
        }
    }

    fun close() = recognizer.close()

    private suspend fun recognize(bitmap: Bitmap, mapBox: (Rect) -> Rect): List<Pair<String, Rect>> {
        // Sengaja tidak bisa dibatalkan: bitmap tidak boleh di-recycle selagi ML Kit masih membacanya.
        val result = suspendCoroutine<Text> { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { text -> cont.resume(text) }
                .addOnFailureListener { error -> cont.resumeWithException(error) }
        }
        return result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { line.text to mapBox(it) }
        }
    }

    private fun List<Pair<String, Rect>>.toOcrLines(frame: Bitmap): List<OcrLine> {
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        return map { (text, box) -> OcrLine(text, box.left / w, box.top / h, box.right / w, box.bottom / h) }
    }

    private companion object {
        const val ZOOM = 2
    }
}
