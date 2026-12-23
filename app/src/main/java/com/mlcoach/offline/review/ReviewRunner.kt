package com.mlcoach.offline.review

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.mlcoach.offline.coach.HudParser
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.ScoreboardParser
import com.mlcoach.offline.net.CoachClient
import com.mlcoach.offline.ocr.OfflineOcr
import com.mlcoach.offline.vision.Frame
import com.mlcoach.offline.vision.GameVision
import com.mlcoach.offline.vision.VisionReading
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class Progress(val done: Float, val label: String, val connection: Connection)

enum class Connection(val label: String) { OFFLINE("Tanpa server"), CONNECTED("Server tersambung"), LOST("Server terputus") }

class ReviewError(message: String) : Exception(message)

/** Membaca rekaman dari awal sampai akhir. Tidak menyentuh game; sumbernya hanya file video. */
class ReviewRunner(private val context: Context) {

    private var pixels = IntArray(0)

    /** @param textEveryMs jarak pembacaan teks (OCR), dalam waktu video. */
    suspend fun run(uri: Uri, profile: Profile, textEveryMs: Long, client: CoachClient?, onProgress: (Progress) -> Unit): Review {
        val video = MediaMetadataRetriever()
        val ocr = OfflineOcr()
        var server = client
        var connection = Connection.OFFLINE
        var serverNote: String? = null
        try {
            try {
                video.setDataSource(context, uri)
            } catch (e: Exception) {
                throw ReviewError("Video tidak bisa dibuka. Pilih rekaman lain.")
            }
            val duration = video.number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val (width, height) = video.size()
            if (duration < 5_000) throw ReviewError("Rekaman terlalu pendek.")
            if (width < height * 1.5f) throw ReviewError("Rekaman harus posisi mendatar, seperti saat bermain.")

            if (server != null) {
                onProgress(Progress(0f, "Menyambung ke server", connection))
                try {
                    server.connect()
                    connection = Connection.CONNECTED
                } catch (e: CoachClient.Failure) {
                    serverNote = "${e.message}. Analisis dilanjutkan di HP."
                    server = null
                }
            }

            /** Gangguan server tidak boleh menggagalkan analisis di HP. */
            suspend fun online(block: suspend (CoachClient) -> Unit) {
                val active = server ?: return
                try {
                    block(active)
                } catch (e: CoachClient.Failure) {
                    serverNote = "${e.message}. Sisa rekaman dianalisis di HP."
                    connection = Connection.LOST
                    server = null
                }
            }

            val engine = ReviewEngine(profile)
            val change = FrameChange()
            var lastTextAt = -textEveryMs
            var lastSentAt = -FRAME_GAP_MS
            var frames = 0
            var texts = 0
            val started = SystemClock.elapsedRealtime()
            for (t in 0 until duration step VISION_STEP_MS) {
                coroutineContext.ensureActive()
                val image = video.frame(t, width, height) ?: continue
                frames++
                try {
                    val frame = image.toFrame()
                    val changed = change.update(frame)
                    val vision = GameVision.read(frame)
                    var moment = engine.onVision(vision, t)
                    val detections = Detections.ofVision(vision, t).toMutableList()
                    // Gambar yang sama persis (video dijeda) tidak perlu dibaca ulang.
                    if (t - lastTextAt >= textEveryMs && changed > STILL) {
                        lastTextAt = t
                        texts++
                        val (found, more) = readText(ocr, image, engine, vision, t)
                        moment = found ?: moment
                        detections += more
                    }
                    online { it.observe(detections) }
                    // Hanya momen penting atau perubahan besar yang dikirim sebagai gambar.
                    val worthSending = moment != null || (changed > BIG_CHANGE && t - lastSentAt >= 3 * FRAME_GAP_MS)
                    if (server?.aiEnabled == true && worthSending && t - lastSentAt >= FRAME_GAP_MS && vision?.mapVisible == true) {
                        lastSentAt = t
                        online { it.analyze(image, t) }
                    }
                } finally {
                    image.recycle()
                }
                onProgress(Progress(t / duration.toFloat(), "Menganalisis ${time(t)} dari ${time(duration)}", connection))
            }
            var summary: String? = null
            online { summary = it.finish() }
            Log.i(
                TAG,
                "selesai: video ${duration / 1000}s, $frames gambar, $texts OCR, ${SystemClock.elapsedRealtime() - started} ms, " +
                    "RAM ${Debug.getPss() / 1024} MB",
            )
            val note = listOfNotNull(summary, serverNote, client?.aiNote?.let { "Catatan AI: $it" }).joinToString("\n")
            val report = engine.finish()
            return Review(mergeMoments(engine.moments, client?.moments.orEmpty()), report, engine.roster, note.ifEmpty { null })
        } catch (e: CancellationException) {
            throw e
        } finally {
            client?.close()
            ocr.close()
            video.release()
        }
    }

    private suspend fun readText(
        ocr: OfflineOcr, image: Bitmap, engine: ReviewEngine, vision: VisionReading?, t: Long,
    ): Pair<Moment?, List<Detection>> {
        val text = ocr.read(image, boardLikely = vision?.mapVisible == false)
        val board = ScoreboardParser.parse(text.lines)
        val right = ScoreboardParser.parsePit(text.pitRight)
        val left = ScoreboardParser.parsePit(text.pitLeft)
        val reading = HudParser.parse(text.lines).copy(
            kda = if (board == null) ScoreboardParser.parseKda(text.lines) else null,
            pitSeconds = if (board == null) right ?: left else null,
            pitIsRight = right != null,
        )
        val hero = board?.let { GameVision.highlightedRow(image.toFrame(), it.allyRows) }
        return engine.onText(reading, board, hero, t)
    }

    private fun MediaMetadataRetriever.number(key: Int): Long = extractMetadata(key)?.toLongOrNull() ?: 0L

    private fun MediaMetadataRetriever.size(): Pair<Int, Int> {
        val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
        return if (turned) h to w else w to h
    }

    private fun MediaMetadataRetriever.frame(t: Long, width: Int, height: Int): Bitmap? {
        val scale = (MAX_WIDTH / width).coerceAtMost(1f)
        val found = getScaledFrameAtTime(
            t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, (width * scale).roundToInt(), (height * scale).roundToInt(),
        ) ?: return null
        if (found.config == Bitmap.Config.ARGB_8888) return found
        return found.copy(Bitmap.Config.ARGB_8888, false).also { found.recycle() }
    }

    /** Buffer dipakai ulang supaya RAM tidak naik selama analisis. */
    private fun Bitmap.toFrame(): Frame {
        if (pixels.size != width * height) pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return Frame(width, height, pixels)
    }

    companion object {
        private const val TAG = "MLCoach"
        private const val VISION_STEP_MS = 1_500L
        private const val FRAME_GAP_MS = 5_000L
        private const val MAX_WIDTH = 1600f
        private const val STILL = 0.0005f
        private const val BIG_CHANGE = 0.12f

        fun time(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
    }
}
