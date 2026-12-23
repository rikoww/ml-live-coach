package com.mlcoach.offline.review

import com.mlcoach.offline.coach.AdviceType
import com.mlcoach.offline.coach.CoachResult
import com.mlcoach.offline.coach.HudReading
import com.mlcoach.offline.coach.LiveCoach
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.Scoreboard
import com.mlcoach.offline.vision.Frame
import com.mlcoach.offline.vision.VisionReading
import kotlin.math.abs

enum class Origin(val label: String) { LOCAL("Analisis lokal"), RULE("Aturan server"), AI("AI") }

/** Catatan coach pada satu titik waktu rekaman. */
data class Moment(
    val tMs: Long,
    val clock: Int?,
    val type: AdviceType,
    val instruction: String,
    val reason: String,
    val confidence: Float,
    val origin: Origin,
)

data class Review(val moments: List<Moment>, val report: MatchReport?, val roster: String?, val summary: String?)

/** Menjalankan mesin coach memakai waktu video, lalu mencatat momen yang penting saja. */
class ReviewEngine(profile: Profile) {

    private val coach = LiveCoach().apply { this.profile = profile }
    private var lastVision: VisionReading? = null
    private var lastHeadline: String? = null
    private val found = mutableListOf<Moment>()

    val moments: List<Moment> get() = found
    var roster: String? = null
        private set

    /** @return momen baru bila ada. */
    fun onVision(reading: VisionReading?, tMs: Long): Moment? {
        // Saat papan skor menutup layar, bacaan terakhir tetap menjadi dasar saran yang tampil.
        if (reading != null && reading.mapVisible) lastVision = reading
        return record(coach.onVision(reading, tMs), tMs)
    }

    fun onText(reading: HudReading, board: Scoreboard?, hero: String?, tMs: Long): Pair<Moment?, List<Detection>> {
        val result = coach.onText(reading, board, hero, tMs)
        if (board != null) {
            roster = listOfNotNull(
                coach.ownHero?.let { "Hero kamu: $it" },
                board.allies.takeIf { it.isNotEmpty() }?.let { "Tim: ${it.joinToString()}" },
                board.enemies.takeIf { it.isNotEmpty() }?.let { "Musuh: ${it.joinToString()}" },
            ).joinToString("\n")
        }
        return record(result, tMs) to Detections.ofText(reading, result, board, hero, tMs)
    }

    fun finish(): MatchReport? {
        coach.finishMatch()
        return coach.report
    }

    private fun record(result: CoachResult, tMs: Long): Moment? {
        val advice = result.advice
        if (advice.headline == lastHeadline) return null
        lastHeadline = advice.headline
        // Tips umum dan saran item bukan momen: isinya tidak berasal dari kejadian di rekaman.
        val important = advice.type in setOf(AdviceType.RETREAT, AdviceType.WAR, AdviceType.OBJECTIVE, AdviceType.DEFEND) ||
            advice.headline.startsWith("Tertinggal")
        if (!important || advice.scheduled) return null
        val v = lastVision
        val confidence = when {
            advice.type == AdviceType.OBJECTIVE -> if (result.objective?.confirmed == true) 0.9f else 0.5f
            "HP" in advice.reason -> v?.barConfidence ?: 0.5f
            else -> v?.mapConfidence?.takeIf { it > 0f } ?: 0.5f
        }
        return Moment(tMs, result.clockSeconds, advice.type, advice.headline, advice.reason, confidence, Origin.LOCAL)
            .also { found += it }
    }
}

/** Seberapa besar gambar berubah dibanding gambar sebelumnya, 0..1, dari rata-rata kecerahan 32x18 kotak. */
class FrameChange {
    private var before: IntArray? = null

    fun update(frame: Frame): Float {
        val now = IntArray(COLUMNS * ROWS)
        for (row in 0 until ROWS) for (column in 0 until COLUMNS) {
            var sum = 0
            for (i in 0 until SAMPLES) for (j in 0 until SAMPLES) {
                val x = ((column + (i + 0.5f) / SAMPLES) * frame.width / COLUMNS).toInt()
                val y = ((row + (j + 0.5f) / SAMPLES) * frame.height / ROWS).toInt()
                val c = frame.pixels[y * frame.width + x]
                sum += (c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)
            }
            now[row * COLUMNS + column] = sum / (SAMPLES * SAMPLES * 10)
        }
        val old = before
        before = now
        if (old == null) return 1f
        return now.indices.sumOf { abs(now[it] - old[it]) } / (now.size * 255f)
    }

    private companion object {
        const val COLUMNS = 32
        const val ROWS = 18
        const val SAMPLES = 4
    }
}

/** AI selalu dipakai; saran aturan server hanya mengisi waktu yang belum punya catatan dari HP. */
fun mergeMoments(local: List<Moment>, server: List<Moment>): List<Moment> {
    val ai = server.filter { it.origin == Origin.AI }
    val rules = server.filter { s -> s.origin == Origin.RULE && local.none { abs(it.tMs - s.tMs) < 5_000 } }
    return (local + ai + rules).sortedBy { it.tMs }
}

/** Momen yang sedang berlaku saat video diputar. AI didahulukan bila ada beberapa. */
fun momentAt(moments: List<Moment>, positionMs: Long): Moment? = moments
    .filter { positionMs - it.tMs in 0..SHOW_MS }
    .maxWithOrNull(compareBy({ it.origin == Origin.AI }, { it.tMs }))

const val SHOW_MS = 7_000L
