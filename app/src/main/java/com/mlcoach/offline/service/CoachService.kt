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
import com.mlcoach.offline.coach.CoachEngine
import com.mlcoach.offline.coach.HudParser
import com.mlcoach.offline.coach.formatClock
import com.mlcoach.offline.ocr.OfflineOcr
import com.mlcoach.offline.ui.FloatingCoach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service yang memegang izin MediaProjection:
 * screenshot tiap 3-5 detik -> OCR lokal -> mesin saran -> panel melayang.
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

    private suspend fun monitor(granted: MediaProjection) {
        val grabber = ScreenGrabber(this, granted)
        val ocr = OfflineOcr()
        val engine = CoachEngine()
        var failures = 0
        try {
            while (scope.isActive) {
                val started = SystemClock.elapsedRealtime()
                if (!CoachStore.appVisible) {
                    try {
                        analyzeOnce(grabber, ocr, engine, started)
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
                val elapsed = SystemClock.elapsedRealtime() - started
                delay((CoachStore.state.value.intervalSeconds * 1000L - elapsed).coerceAtLeast(500L))
            }
        } finally {
            grabber.release()
            ocr.close()
        }
    }

    private suspend fun analyzeOnce(grabber: ScreenGrabber, ocr: OfflineOcr, engine: CoachEngine, now: Long) {
        val hidden = withContext(Dispatchers.Main) { panel.bounds() }
        val frame = grabber.grab(hidden) ?: return
        val lines = try {
            ocr.read(frame)
        } finally {
            frame.recycle()
        }
        engine.profile = CoachStore.state.value.profile
        val result = engine.update(HudParser.parse(lines), now)
        CoachStore.state.update {
            if (!it.running) return@update it
            it.copy(
                advice = result.advice,
                clock = result.clockSeconds?.let(::formatClock),
                score = if (result.allyKills != null) "${result.allyKills} - ${result.enemyKills}" else null,
                nextObjective = result.nextObjective,
                lastTexts = lines.map { line -> line.text }.distinct(),
                framesAnalyzed = it.framesAnalyzed + 1,
                lastDurationMs = SystemClock.elapsedRealtime() - now,
                message = null,
            )
        }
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
            .setContentTitle("ML Live Coach aktif")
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
