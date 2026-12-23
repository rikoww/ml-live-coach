package com.mlcoach.offline

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mlcoach.offline.coach.Damage
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.Role
import com.mlcoach.offline.coach.Threat
import com.mlcoach.offline.service.CoachService
import com.mlcoach.offline.ui.CoachTheme
import com.mlcoach.offline.ui.HomeScreen
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {

    private var overlayAllowed by mutableStateOf(false)

    private val captureRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                CoachService.start(this, result.resultCode, data)
            } else {
                CoachStore.state.update { it.copy(message = "Izin tangkap layar dibatalkan.") }
            }
        }

    // Notifikasi bersifat opsional; pemantauan tetap jalan walau ditolak.
    private val notificationRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(transparent), SystemBarStyle.dark(transparent))

        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val names = prefs.getStringSet("threats", null).orEmpty()
        val profile = Profile(
            role = Role.entries.find { it.name == prefs.getString("role", null) },
            damage = Damage.entries.find { it.name == prefs.getString("damage", null) } ?: Damage.PHYSICAL,
            threats = Threat.entries.filter { it.name in names }.toSet(),
        )
        val saved = getSharedPreferences("report", Context.MODE_PRIVATE)
        val report = saved.getString("lines", null)?.let { lines ->
            MatchReport(
                saved.getInt("score", -1).takeIf { it >= 0 }, lines.lines(), saved.getString("training", "").orEmpty().lines(),
            )
        }
        CoachStore.state.update {
            it.copy(
                intervalSeconds = prefs.getInt("interval", 4).coerceIn(3, 5), profile = profile, report = it.report ?: report,
            )
        }

        setContent {
            val state by CoachStore.state.collectAsStateWithLifecycle()
            CoachTheme {
                HomeScreen(
                    state = state,
                    overlayAllowed = overlayAllowed,
                    onAllowOverlay = ::openOverlaySettings,
                    onStart = ::startMonitoring,
                    onStop = { CoachService.stop(this) },
                    onMinimize = {
                        CoachStore.state.update { it.copy(minimized = true) }
                        moveTaskToBack(true)
                    },
                    onOpenGame = ::openGame,
                    onInterval = { seconds ->
                        CoachStore.state.update { it.copy(intervalSeconds = seconds) }
                        prefs.edit().putInt("interval", seconds).apply()
                    },
                    onProfile = { picked ->
                        CoachStore.state.update { it.copy(profile = picked) }
                        prefs.edit()
                            .putString("role", picked.role?.name)
                            .putString("damage", picked.damage.name)
                            .putStringSet("threats", picked.threats.map { it.name }.toSet())
                            .apply()
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CoachStore.appVisible = true
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed = Settings.canDrawOverlays(this)
    }

    override fun onStop() {
        CoachStore.appVisible = false
        super.onStop()
    }

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun startMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Bila sudah pernah dijawab, sistem langsung memanggil balik tanpa dialog.
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestCapture()
        }
    }

    private fun requestCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Minta seluruh layar, bukan satu aplikasi, supaya perpindahan ke game tetap terbaca.
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        captureRequest.launch(intent)
    }

    private fun openGame() {
        val launch = packageManager.getLaunchIntentForPackage("com.mobile.legends")
        if (launch != null) {
            startActivity(launch)
        } else {
            Toast.makeText(this, "Mobile Legends tidak ditemukan di HP ini", Toast.LENGTH_LONG).show()
        }
    }
}
