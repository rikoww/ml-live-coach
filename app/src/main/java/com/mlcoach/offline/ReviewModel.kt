package com.mlcoach.offline

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mlcoach.offline.net.CoachClient
import com.mlcoach.offline.net.ServerAddress
import com.mlcoach.offline.review.Progress
import com.mlcoach.offline.review.Review
import com.mlcoach.offline.review.ReviewError
import com.mlcoach.offline.review.ReviewRunner
import com.mlcoach.offline.review.Settings
import com.mlcoach.offline.review.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val settings: Settings = Settings(),
    val progress: Progress? = null,
    val video: Uri? = null,
    val review: Review? = null,
    val message: String? = null,
    val watching: Boolean = false,
)

class ReviewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    val state = MutableStateFlow(UiState(settings = store.load()))
    private var job: Job? = null

    init {
        store.loadReview()?.let { (uri, review) -> state.update { it.copy(video = Uri.parse(uri), review = review) } }
    }

    fun change(settings: Settings) {
        state.update { it.copy(settings = settings) }
        store.save(settings)
    }

    fun watch(on: Boolean) = state.update { it.copy(watching = on) }

    fun analyze(uri: Uri) {
        if (job?.isActive == true) return
        val settings = state.value.settings
        val address = ServerAddress.normalize(settings.server)
        if (settings.server.isNotBlank() && address == null) {
            state.update { it.copy(message = "Alamat server tidak sah. Pakai wss:// untuk internet, atau IP lokal seperti 192.168.1.5:8787.") }
            return
        }
        // Izin baca disimpan supaya rekaman masih bisa diputar setelah aplikasi dibuka ulang.
        runCatching { getApplication<Application>().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        state.update { it.copy(video = uri, review = null, message = null, watching = false) }
        val client = address?.let { CoachClient(it, settings.token, settings.role) }
        job = viewModelScope.launch(Dispatchers.Default) {
            try {
                val review = ReviewRunner(getApplication()).run(uri, settings.profile, settings.interval * 1000L, client) { progress ->
                    state.update { it.copy(progress = progress) }
                }
                review.moments.forEach { Log.i(TAG, "momen ${it.tMs / 1000}s ${it.origin}: ${it.instruction} (${it.reason}) ${it.confidence}") }
                review.report?.let { Log.i(TAG, "nilai ${it.score}: ${it.lines.joinToString(" | ")}") }
                store.saveReview(uri.toString(), review)
                state.update { it.copy(review = review) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ReviewError) {
                state.update { it.copy(message = e.message) }
            } catch (e: Throwable) {
                Log.e(TAG, "Analisis gagal", e)
                state.update { it.copy(message = "Analisis gagal: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                state.update { it.copy(progress = null) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private companion object {
        const val TAG = "MLCoach"
    }
}
