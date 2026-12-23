package com.mlcoach.offline.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.Display
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Mengambil satu screenshot setiap kali diminta. Di antara dua screenshot, surface dilepas
 * supaya layar tidak terus-menerus dicerminkan dan performa game tidak terbebani.
 * Gambar hanya ada di RAM dan dibuang setelah dibaca.
 */
class ScreenGrabber(context: Context, private val projection: MediaProjection) {

    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var scale = 1f

    /** @param hidden area panel kita sendiri (piksel layar), dihitamkan agar tidak ikut terbaca OCR. */
    suspend fun grab(hidden: Rect?): Bitmap? {
        val activeReader = prepare()
        val display = virtualDisplay ?: return null
        drain(activeReader)
        display.surface = activeReader.surface
        try {
            val image = withTimeoutOrNull(FRAME_TIMEOUT_MS) {
                var found = activeReader.acquireLatestImage()
                while (found == null) {
                    delay(30)
                    found = activeReader.acquireLatestImage()
                }
                found
            } ?: return null
            return image.use { toBitmap(it, hidden) }
        } finally {
            display.surface = null
        }
    }

    fun release() {
        virtualDisplay?.release()
        virtualDisplay = null
        reader?.close()
        reader = null
    }

    /** Menyesuaikan ukuran saat HP diputar (START ditekan saat potret, game berjalan lanskap). */
    private fun prepare(): ImageReader {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        checkNotNull(displayManager.getDisplay(Display.DEFAULT_DISPLAY)).getRealMetrics(metrics)
        scale = (MAX_LONG_SIDE.toFloat() / max(metrics.widthPixels, metrics.heightPixels)).coerceAtMost(1f)
        val width = (metrics.widthPixels * scale).roundToInt()
        val height = (metrics.heightPixels * scale).roundToInt()

        val current = reader
        if (current != null && current.width == width && current.height == height) return current

        val fresh = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        val display = virtualDisplay
        if (display == null) {
            // Android 14+ hanya mengizinkan createVirtualDisplay sekali per izin; sesudahnya pakai resize.
            virtualDisplay = projection.createVirtualDisplay(
                "MLCoachCapture", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, null,
            )
        } else {
            display.surface = null
            display.resize(width, height, metrics.densityDpi)
        }
        current?.close()
        reader = fresh
        return fresh
    }

    private fun drain(reader: ImageReader) {
        while (true) (reader.acquireNextImage() ?: return).close()
    }

    private fun toBitmap(image: Image, hidden: Rect?): Bitmap {
        val plane = image.planes[0]
        val paddedWidth = plane.rowStride / plane.pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        val needed = plane.rowStride * image.height
        val source = plane.buffer
        if (source.remaining() >= needed) {
            padded.copyPixelsFromBuffer(source)
        } else {
            // Sebagian perangkat tidak menyertakan padding pada baris terakhir.
            val full = ByteBuffer.allocateDirect(needed)
            full.put(source)
            full.rewind()
            padded.copyPixelsFromBuffer(full)
        }
        if (hidden != null && !hidden.isEmpty) {
            Canvas(padded).drawRect(
                hidden.left * scale, hidden.top * scale, hidden.right * scale, hidden.bottom * scale,
                Paint().apply { color = Color.BLACK },
            )
        }
        if (paddedWidth == image.width) return padded
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private companion object {
        const val MAX_LONG_SIDE = 1600
        const val FRAME_TIMEOUT_MS = 1500L
    }
}
