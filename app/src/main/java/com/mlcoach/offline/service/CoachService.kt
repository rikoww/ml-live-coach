package com.mlcoach.offline.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.mlcoach.offline.CoachStore
import com.mlcoach.offline.CoachUiState
import com.mlcoach.offline.MainActivity
import com.mlcoach.offline.R
import com.mlcoach.offline.coach.CoachResult
import com.mlcoach.offline.coach.HudParser
import com.mlcoach.offline.coach.LiveCoach
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.ScoreboardParser
import com.mlcoach.offline.coach.formatClock
import com.mlcoach.offline.ocr.OfflineOcr
import com.mlcoach.offline.ui.FloatingCoach
import com.mlcoach.offline.vision.Frame
import com.mlcoach.offline.vision.GameVision
import com.mlcoach.offline.vision.VisionReading
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service yang memegang izin MediaProjection:
 * minimap dan HP dibaca tiap 1,5 detik, teks tiap 3-5 detik, lalu disimpulkan oleh LiveCoach.
 */
class CoachService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var panel: FloatingPanel
    private var projection: MediaProjection? = null
    private var job: Job? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // Izin dicabut sistem: layar dikunci, indikator berbagi layar ditekan, dll.
            shutdown("Pemantauan dihentikan oleh sistem. Tekan START untuk mulai lagi.")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        panel = FloatingPanel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent)
            else -> shutdown(null)
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panel.keepOnScreen()
    }

    override fun onDestroy() {
        stopCapture()
        scope.cancel()
        super.onDestroy()
    }

    private fun start(intent: Intent) {
        try {
            // Urutan wajib sejak Android 14: foreground service dulu, baru getMediaProjection().
            startForeground(
                NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
            stopCapture()
            val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)
            val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
            val granted = data?.let {
                getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, it)
            }
            if (granted == null) {
                shutdown("Izin tangkap layar tidak diberikan.")
                return
            }
            granted.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            projection = granted

            CoachStore.state.update {
                CoachUiState(
                    running = true,
                    minimized = it.minimized,
                    intervalSeconds = it.intervalSeconds,
                    profile = it.profile,
                    report = it.report,
                    advice = CoachUiState.IDLE_ADVICE.copy(reason = "Buka Mobile Legends"),
                )
            }
            panel.show { FloatingCoach(onStop = { shutdown(null) }) }
            job = scope.launch(Dispatchers.Default) { monitor(granted) }
        } catch (e: Exception) {
            Log.e(TAG, "Gagal memulai", e)
            shutdown("Gagal memulai: ${e.message}")
        }
    }

    private suspend fun monitor(granted: MediaProjection) = withContext(Dispatchers.Default.limitedParallelism(1)) {
        val grabber = ScreenGrabber(this@CoachService, granted)
        val ocr = OfflineOcr()
        val coach = LiveCoach()
        try {
            coroutineScope {
                var textJob: Job? = null
                var lastTextAt = 0L
                while (isActive) {
                    val started = SystemClock.elapsedRealtime()
                    if (!CoachStore.appVisible) guarded {
                        val hidden = withContext(Dispatchers.Main) { panel.bounds() }
                        val image = grabber.grab(hidden) ?: return@guarded
                        coach.profile = CoachStore.state.value.profile
                        val vision = GameVision.read(image.toFrame())
                        publish(coach, coach.onVision(vision, started), vision, null, started)
                        // OCR berjalan terpisah supaya peringatan HP dan minimap tidak menunggu teks selesai dibaca.
                        val interval = CoachStore.state.value.intervalSeconds * 1000L
                        if (textJob?.isActive != true && started - lastTextAt >= interval) {
                            lastTextAt = started
                            textJob = launch { guarded { readText(image, ocr, coach, vision, started) } }
                        } else {
                            image.recycle()
                        }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - started
                    delay((VISION_INTERVAL_MS - elapsed).coerceAtLeast(400L))
                }
            }
        } finally {
            grabber.release()
            ocr.close()
            // STOP di tengah match tetap menghasilkan evaluasi dari data yang sudah terekam.
            coach.finishMatch()
            saveReport(coach.report)
        }
    }

    private var failures = 0

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
            failures = 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Screenshot gagal dianalisis", e)
            if (++failures == 3) {
                CoachStore.state.update { it.copy(message = "Layar gagal dibaca: ${e.message}") }
            }
        }
    }

    private suspend fun readText(image: Bitmap, ocr: OfflineOcr, coach: LiveCoach, vision: VisionReading?, now: Long) {
        try {
            val text = ocr.read(image, boardLikely = vision?.mapVisible == false)
            val board = ScoreboardParser.parse(text.lines)
            if (System.getProperty("mlcoach.debug") != null) Log.d(TAG, "teks: " + text.lines.joinToString("|") { it.text })
            if (board != null) Log.i(TAG, "papan: ${board.allies} lawan ${board.enemies}, gold ${board.allyGold}")
            val right = ScoreboardParser.parsePit(text.pitRight)
            val left = ScoreboardParser.parsePit(text.pitLeft)
            val reading = HudParser.parse(text.lines).copy(
                kda = if (board == null) ScoreboardParser.parseKda(text.lines) else null,
                pitSeconds = if (board == null) right ?: left else null,
                pitIsRight = right != null,
            )
            val hero = board?.let { GameVision.highlightedRow(image.toFrame(), it.allyRows) }
            publish(coach, coach.onText(reading, board, hero, now), vision, text.lines.map { it.text }.distinct(), now)
        } finally {
            image.recycle()
        }
    }

    private fun publish(coach: LiveCoach, result: CoachResult, vision: VisionReading?, texts: List<String>?, now: Long) {
        val report = coach.report
        if (report != null && report !== CoachStore.state.value.report) saveReport(report)
        val board = coach.scoreboard
        if (result.advice.headline != CoachStore.state.value.advice.headline) {
            Log.i(TAG, "saran ${result.clockSeconds?.let(::formatClock)}: ${result.advice.headline} (${result.advice.reason})")
        }
        CoachStore.state.update {
            if (!it.running) return@update it
            it.copy(
                advice = result.advice,
                clock = result.clockSeconds?.let(::formatClock),
                score = if (result.allyKills != null) "${result.allyKills} - ${result.enemyKills}" else null,
                nextObjective = result.nextObjective,
                detected = if (texts == null) vision?.describe() else it.detected,
                roster = board?.let { b ->
                    listOfNotNull(
                        coach.ownHero?.let { hero -> "Hero kamu: $hero" },
                        "Tim: ${b.allies.joinToString()}",
                        "Musuh: ${b.enemies.joinToString()}",
                        coach.detectedThreats.takeIf { t -> t.isNotEmpty() }?.let { t -> "Ciri musuh: ${t.joinToString { x -> x.label }}" },
                    ).joinToString("\n")
                } ?: it.roster,
                lastTexts = texts ?: it.lastTexts,
                framesAnalyzed = it.framesAnalyzed + 1,
                lastDurationMs = if (texts != null) SystemClock.elapsedRealtime() - now else it.lastDurationMs,
                message = null,
            )
        }
    }

    private fun VisionReading.describe(): String = listOf(
        "HP ${hp?.let { "${(it * 100).toInt()}%" } ?: "tidak terbaca"}",
        "mana ${mana?.let { "${(it * 100).toInt()}%" } ?: "tidak terbaca"}",
        if (self != null) "posisimu terbaca" else "posisimu tidak terbaca",
        "${allies.size} teman",
        "${enemies.size} musuh di minimap",
    ).joinToString(", ")

    private fun saveReport(report: MatchReport?) {
        if (report == null) return
        CoachStore.state.update { it.copy(report = report) }
        getSharedPreferences("report", MODE_PRIVATE).edit()
            .putInt("score", report.score ?: -1)
            .putString("lines", report.lines.joinToString("\n"))
            .putString("training", report.training.joinToString("\n"))
            .apply()
    }

    private var pixels = IntArray(0)

    /** Buffer dipakai ulang supaya tidak ada alokasi besar tiap 1,5 detik. */
    private fun Bitmap.toFrame(): Frame {
        if (pixels.size != width * height) pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return Frame(width, height, pixels)
    }

    private fun stopCapture() {
        job?.cancel()
        job = null
        projection?.let {
            it.unregisterCallback(projectionCallback)
            it.stop()
        }
        projection = null
        panel.hide()
    }

    private fun shutdown(message: String?) {
        stopCapture()
        CoachStore.state.update {
            it.copy(
                running = false,
                advice = CoachUiState.IDLE_ADVICE,
                clock = null,
                score = null,
                nextObjective = null,
                message = message,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Pemantauan layar", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CoachService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("AI Coach ML aktif")
            .setContentText("Layar dibaca secara lokal, tidak dikirim ke internet")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "STOP", stop)
            .build()
    }

    companion object {
        private const val TAG = "CoachService"
        private const val CHANNEL_ID = "monitoring"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_START = "com.mlcoach.offline.START"
        private const val ACTION_STOP = "com.mlcoach.offline.STOP"
        private const val VISION_INTERVAL_MS = 1500L
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CoachService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CoachService::class.java))
            CoachStore.state.update {
                it.copy(
                    running = false, advice = CoachUiState.IDLE_ADVICE,
                    clock = null, score = null, nextObjective = null,
                )
            }
        }
    }
}
