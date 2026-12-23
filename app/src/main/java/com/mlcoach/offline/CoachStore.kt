package com.mlcoach.offline

import com.mlcoach.offline.coach.Advice
import com.mlcoach.offline.coach.AdviceType
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Profile
import kotlinx.coroutines.flow.MutableStateFlow

data class CoachUiState(
    val running: Boolean = false,
    val minimized: Boolean = false,
    val intervalSeconds: Int = 4,
    val profile: Profile = Profile(),
    val advice: Advice = IDLE_ADVICE,
    val clock: String? = null,
    val score: String? = null,
    val nextObjective: String? = null,
    /** Baris teks dari screenshot terakhir; hanya di RAM, untuk memeriksa hasil OCR. */
    val lastTexts: List<String> = emptyList(),
    val framesAnalyzed: Int = 0,
    val lastDurationMs: Long = 0,
    val message: String? = null,
    /** Yang terdeteksi saat ini, untuk ditampilkan apa adanya. */
    val detected: String? = null,
    val roster: String? = null,
    val report: MatchReport? = null,
) {
    companion object {
        val IDLE_ADVICE = Advice(AdviceType.WAITING, "Siap memantau", "Tekan START lalu buka Mobile Legends")
    }
}

/** Status bersama antara Activity, service, dan panel melayang (satu proses). */
object CoachStore {
    val state = MutableStateFlow(CoachUiState())

    /** True saat layar aplikasi ini sendiri sedang tampil: tidak ada game untuk dianalisis. */
    @Volatile
    var appVisible = false
}
