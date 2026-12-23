package com.mlcoach.offline

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mlcoach.offline.ui.CoachTheme
import com.mlcoach.offline.ui.HomeScreen
import com.mlcoach.offline.ui.WatchScreen

class MainActivity : ComponentActivity() {

    private val model: ReviewModel by viewModels()

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) model.analyze(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(transparent), SystemBarStyle.dark(transparent))
        if (savedInstanceState == null) openShared(intent)

        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            // Analisis berhenti bila sistem mematikan aplikasi, jadi layar dijaga tetap menyala.
            LaunchedEffect(state.progress != null) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (state.progress != null) window.addFlags(flag) else window.clearFlags(flag)
            }
            CoachTheme {
                val video = state.video
                val review = state.review
                if (state.watching && video != null && review != null) {
                    WatchScreen(video, review, state.settings, model::change) { model.watch(false) }
                } else {
                    HomeScreen(
                        state = state,
                        onPick = { picker.launch(arrayOf("video/*")) },
                        onCancel = model::cancel,
                        onWatch = { model.watch(true) },
                        onSettings = model::change,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShared(intent)
    }

    private fun openShared(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let(model::analyze)
    }
}
