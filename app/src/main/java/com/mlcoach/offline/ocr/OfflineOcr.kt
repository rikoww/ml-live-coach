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

/** ML Kit Text Recognition dengan model Latin yang tertanam di APK; berjalan sepenuhnya di HP. */
class OfflineOcr {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun read(frame: Bitmap): List<OcrLine> {
        // Angka jam dan skor kecil di layar 720p, jadi strip atas dibaca lagi dengan perbesaran 2x.
        val hudLeft = (frame.width * 0.25f).toInt()
        val hudWidth = (frame.width * 0.55f).toInt()
        val hudHeight = (frame.height * 0.18f).toInt()
        val hud = Bitmap.createBitmap(frame, hudLeft, 0, hudWidth, hudHeight)
        val hudZoomed = Bitmap.createScaledBitmap(hud, hudWidth * HUD_ZOOM, hudHeight * HUD_ZOOM, true)
        try {
            val hudLines = recognize(hudZoomed) { box ->
                Rect(
                    hudLeft + box.left / HUD_ZOOM,
                    box.top / HUD_ZOOM,
                    hudLeft + box.right / HUD_ZOOM,
                    box.bottom / HUD_ZOOM,
                )
            }.toOcrLines(frame)
            val fullLines = recognize(frame) { it }.toOcrLines(frame)
            return hudLines + fullLines
        } finally {
            if (hudZoomed !== hud) hudZoomed.recycle()
            if (hud !== frame) hud.recycle()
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
        const val HUD_ZOOM = 2
    }
}
