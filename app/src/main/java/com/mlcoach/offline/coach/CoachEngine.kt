package com.mlcoach.offline.coach

import com.mlcoach.offline.vision.MapPoint
import kotlin.math.abs

/**
 * Waktu objektif (detik pertandingan). Angka ini perkiraan dan bisa berubah tiap patch;
 * cukup ubah di sini bila Moonton menggantinya.
 */
data class ObjectiveTimings(
    val turtleFirst: Int = 2 * 60,
    val turtleRespawn: Int = 2 * 60,
    val lordFirst: Int = 8 * 60,
    val lordRespawn: Int = 3 * 60,
    val lordLateFrom: Int = 18 * 60,
    val lordLateRespawn: Int = 150,
)

/**
 * Mesin saran berbasis aturan. Tidak menyentuh Android sama sekali, sehingga bisa diuji di JVM.
 * Tidak thread-safe: panggil dari satu coroutine.
 */
class CoachEngine(private val timings: ObjectiveTimings = ObjectiveTimings()) {

    /** Pilihan pengguna: role, jenis damage, dan ancaman tim musuh. */
    var profile = Profile()

    private data class Kill(val atMs: Long, val ally: Int, val enemy: Int)

    // Jam pertandingan: nilai terakhir yang terbaca + waktu nyata yang berlalu sejak itu.
    private var clockBase: Int? = null
    private var clockAtMs = 0L
    private var suspectOffsetMs: Long? = null

    private var allyKills: Int? = null
    private var enemyKills: Int? = null
    private var suspectScore: Pair<Int, Int>? = null
    private val scoreKills = ArrayDeque<Kill>()
    private val textKills = ArrayDeque<Kill>()

    /** Kapan kejadian mulai terlihat, dan kapan terakhir masih terlihat (banner bisa tampil beberapa frame). */
    private val eventStart = mutableMapOf<GameEvent, Long>()
    private val eventSeen = mutableMapOf<GameEvent, Long>()

    private var turtleNext: Int? = timings.turtleFirst
    private var lordNext: Int = timings.lordFirst

    /** Jam kemunculan yang dibaca dari minimap, dan letak pit-nya. */
    private var confirmedAt: Int? = null
    private var pit: MapPoint? = null
    private var suspectPit: Int? = null

    fun reset() {
        clockBase = null
        suspectOffsetMs = null
        allyKills = null
        enemyKills = null
        suspectScore = null
        scoreKills.clear()
        textKills.clear()
        eventStart.clear()
        eventSeen.clear()
        turtleNext = timings.turtleFirst
        lordNext = timings.lordFirst
        confirmedAt = null
        pit = null
        suspectPit = null
    }

    fun clockAt(nowMs: Long): Int? = currentClock(nowMs)

    fun adviceAt(nowMs: Long): Advice? = currentClock(nowMs)?.let { decide(it, nowMs) }

    fun labelAt(clock: Int): String = objectiveLabel(clock)

    fun nextObjective(clock: Int): Objective? {
        val turtle = turtleNext
        val (name, at) = if (turtle != null && clock < timings.lordFirst) "Turtle" to turtle else "Lord" to lordNext
        val confirmed = confirmedAt == at
        return Objective(name, at - clock, confirmed, pit.takeIf { confirmed })
    }

    /** Hitung mundur di minimap lebih akurat dari jadwal. Diterima bila dua bacaan sepakat. */
    private fun syncPit(seconds: Int, right: Boolean, clock: Int) {
        val at = clock + seconds
        val previous = suspectPit
        suspectPit = at
        if (previous == null || abs(previous - at) > 4) return
        if (at < timings.lordFirst - 5) turtleNext = at else { lordNext = at; if (clock >= timings.lordFirst - 120) turtleNext = null }
        confirmedAt = at
        pit = if (right) MapPoint(0.70f, 0.69f) else MapPoint(0.31f, 0.31f)
    }

    fun update(reading: HudReading, nowMs: Long): CoachResult {
        if (GameEvent.MATCH_END in reading.events) {
            reset()
            return CoachResult(
                Advice(AdviceType.WAITING, "Pertandingan selesai", "Menunggu pertandingan berikutnya"),
                null, null, null, null,
            )
        }
        reading.clockSeconds?.let { syncClock(it, nowMs) }
        val clock = currentClock(nowMs)

        if (clock != null) {
            updateScore(reading, nowMs)
            reading.events.forEach { registerEvent(it, nowMs, clock) }
            reading.pitSeconds?.let { syncPit(it, reading.pitIsRight, clock) }
        }
        trimKills(nowMs)

        return CoachResult(
            advice = if (clock == null) waiting() else decide(clock, nowMs),
            clockSeconds = clock,
            allyKills = allyKills,
            enemyKills = enemyKills,
            nextObjective = clock?.let(::objectiveLabel),
            objective = clock?.let(::nextObjective),
        )
    }

    // ---------------------------------------------------------------- pembacaan

    private fun currentClock(nowMs: Long): Int? {
        val base = clockBase ?: return null
        val elapsed = nowMs - clockAtMs
        if (elapsed > CLOCK_STALE_MS) return null
        return base + (elapsed / 1000).toInt()
    }

    private fun syncClock(seconds: Int, nowMs: Long) {
        if (seconds > MAX_MATCH_SECONDS) return
        val base = clockBase
        if (base == null) {
            acceptClock(seconds, nowMs)
            return
        }
        val predicted = base + ((nowMs - clockAtMs) / 1000).toInt()
        if (abs(seconds - predicted) <= CLOCK_TOLERANCE_S) {
            acceptClock(seconds, nowMs)
            return
        }
        // Lompatan jam: bisa salah baca, bisa pertandingan baru. Terima bila dua bacaan sepakat.
        val offset = nowMs - seconds * 1000L
        val previous = suspectOffsetMs
        if (previous != null && abs(previous - offset) <= CLOCK_TOLERANCE_S * 1000L) {
            if (seconds < predicted - 30) reset()
            acceptClock(seconds, nowMs)
        } else {
            suspectOffsetMs = offset
        }
    }

    private fun acceptClock(seconds: Int, nowMs: Long) {
        clockBase = seconds
        clockAtMs = nowMs
        suspectOffsetMs = null
    }

    private fun updateScore(reading: HudReading, nowMs: Long) {
        val ally = reading.allyKills ?: return
        val enemy = reading.enemyKills ?: return
        val oldAlly = allyKills
        val oldEnemy = enemyKills
        if (oldAlly == null || oldEnemy == null) {
            // Skor awal harus terbaca sama dua kali.
            if (suspectScore == ally to enemy) {
                allyKills = ally
                enemyKills = enemy
                suspectScore = null
            } else {
                suspectScore = ally to enemy
            }
            return
        }
        val dAlly = ally - oldAlly
        val dEnemy = enemy - oldEnemy
        if (dAlly in 0..5 && dEnemy in 0..5) {
            if (dAlly + dEnemy > 0) scoreKills.addLast(Kill(nowMs, dAlly, dEnemy))
            allyKills = ally
            enemyKills = enemy
            suspectScore = null
        } else if (suspectScore == ally to enemy) {
            allyKills = ally // koreksi dari salah baca sebelumnya, bukan kill baru
            enemyKills = enemy
            suspectScore = null
        } else {
            suspectScore = ally to enemy
        }
    }

    private fun registerEvent(event: GameEvent, nowMs: Long, clock: Int) {
        val last = eventSeen[event]
        eventSeen[event] = nowMs
        if (last != null && nowMs - last < SAME_BANNER_MS) return // banner yang sama masih tampil
        eventStart[event] = nowMs
        when (event) {
            GameEvent.ALLY_SLAIN, GameEvent.PLAYER_DEAD -> textKills.addLast(Kill(nowMs, 0, 1))
            GameEvent.ENEMY_SLAIN -> textKills.addLast(Kill(nowMs, 1, 0))
            GameEvent.TURTLE_SLAIN ->
                turtleNext = (clock + timings.turtleRespawn).takeIf { it < timings.lordFirst }
            GameEvent.LORD_SLAIN ->
                lordNext = clock + if (clock >= timings.lordLateFrom) timings.lordLateRespawn else timings.lordRespawn
            else -> Unit
        }
    }

    private fun trimKills(nowMs: Long) {
        for (queue in listOf(scoreKills, textKills)) {
            while (queue.isNotEmpty() && nowMs - queue.first().atMs > FIGHT_WINDOW_MS) queue.removeFirst()
        }
    }

    private fun recent(event: GameEvent, nowMs: Long, withinMs: Long): Boolean =
        eventStart[event]?.let { nowMs - it <= withinMs } == true

    // ---------------------------------------------------------------- keputusan

    private fun waiting() = Advice(
        AdviceType.WAITING,
        "Menunggu pertandingan",
        "Jam pertandingan belum terbaca",
    )

    /** Urutan = prioritas: bahaya dulu, lalu peluang, lalu objektif, terakhir farming. */
    private fun decide(clock: Int, nowMs: Long): Advice {
        // Skor dan teks melaporkan kill yang sama, jadi ambil yang terbesar, jangan dijumlah.
        val allyRecent = maxOf(scoreKills.sumOf { it.ally }, textKills.sumOf { it.ally })
        val enemyRecent = maxOf(scoreKills.sumOf { it.enemy }, textKills.sumOf { it.enemy })
        val momentum = allyRecent - enemyRecent
        // Lama setelah jadwal lewat, status objektif tidak diketahui; jangan diklaim masih ada.
        val lordUp = clock - lordNext in 0..UP_KNOWN_S
        val turtleUp = turtleNext?.let { clock - it in 0..UP_KNOWN_S && clock < timings.lordFirst } == true

        if (recent(GameEvent.BASE_UNDER_ATTACK, nowMs, 12_000)) {
            return Advice(AdviceType.DEFEND, "Pulang, pertahankan base!", "Base atau turret sedang diserang")
        }
        if (recent(GameEvent.PLAYER_DEAD, nowMs, 10_000)) {
            return Advice(AdviceType.RETREAT, "Jangan maju sendirian", "Kamu baru gugur, tunggu tim berkumpul")
        }
        if (recent(GameEvent.PLAYER_DEAD, nowMs, 22_000)) itemAdvice(clock)?.let { return it }
        if (recent(GameEvent.PING_RETREAT, nowMs, 8_000)) {
            return Advice(AdviceType.RETREAT, "Mundur sekarang", "Tim memberi tanda mundur")
        }
        if (momentum <= -2) {
            return if (clock >= LATE_GAME) {
                Advice(AdviceType.DEFEND, "Mundur, jaga turret!", "Kalah jumlah: $enemyRecent teman gugur")
            } else {
                Advice(AdviceType.RETREAT, "Mundur, jangan war!", "Kalah jumlah: $enemyRecent teman gugur")
            }
        }
        if (recent(GameEvent.OWN_TURRET_LOST, nowMs, 15_000)) {
            return Advice(AdviceType.DEFEND, "Jaga turret berikutnya", "Turret tim baru saja hancur")
        }
        if (momentum >= 2) {
            val reason = "Unggul jumlah: $allyRecent musuh gugur"
            return when {
                lordUp -> Advice(AdviceType.OBJECTIVE, "Ambil Lord sekarang!", reason)
                turtleUp -> Advice(AdviceType.OBJECTIVE, "Ambil Turtle sekarang!", reason)
                else -> Advice(AdviceType.WAR, profile.role?.let(Strategy::whenAhead) ?: "Gabung tim, tekan musuh!", reason)
            }
        }
        if (momentum == -1) {
            return Advice(AdviceType.RETREAT, "Main aman, tunggu tim", "Satu teman baru gugur")
        }
        if (recent(GameEvent.PING_ATTACK, nowMs, 8_000)) {
            return Advice(AdviceType.WAR, "Ikut war jika HP cukup", "Tim memberi tanda menyerang")
        }
        objectiveAdvice(clock, nowMs)?.let { return it }
        profile.role?.let { Strategy.timedAdvice(it, clock) }?.let { return it.copy(scheduled = true) }
        if (recent(GameEvent.ENEMY_TURRET_DESTROYED, nowMs, 12_000)) {
            return Advice(AdviceType.OBJECTIVE, "Lanjut tekan turret", "Turret musuh baru hancur")
        }
        if (momentum == 1) {
            return Advice(AdviceType.WAR, "Ikut war jika tim dekat", "Satu musuh baru gugur")
        }
        return farming(clock)
    }

    private fun objectiveAdvice(clock: Int, nowMs: Long): Advice? {
        val role = profile.role
        fun before(name: String) = role?.let { Strategy.beforeObjective(it, name) } ?: "Siap ke $name"
        fun during(name: String) = role?.let { Strategy.duringObjective(it, name) } ?: "Rebut $name bersama tim"
        fun forObjective(name: String, next: Int): Advice? {
            val left = next - clock
            return when {
                left in 1..WARN_BEFORE_S ->
                    Advice(AdviceType.OBJECTIVE, before(name), "$name muncul sekitar $left detik lagi", confirmedAt != next)
                left in -REMIND_AFTER_S..0 ->
                    Advice(AdviceType.OBJECTIVE, during(name), "$name diperkirakan sudah muncul", confirmedAt != next)
                else -> null
            }
        }
        if (recent(GameEvent.LORD_SOON, nowMs, 12_000)) {
            return Advice(AdviceType.OBJECTIVE, before("Lord"), "Lord segera muncul")
        }
        if (recent(GameEvent.TURTLE_SOON, nowMs, 12_000)) {
            return Advice(AdviceType.OBJECTIVE, before("Turtle"), "Turtle segera muncul")
        }
        forObjective("Lord", lordNext)?.let { return it }
        return turtleNext?.takeIf { clock < timings.lordFirst }?.let { forObjective("Turtle", it) }
    }

    /** Item counter yang bergantian tiap menit; null bila pengguna belum menandai ancaman. */
    private fun itemAdvice(clock: Int): Advice? {
        val items = Strategy.counterItems(profile)
        if (items.isEmpty()) return null
        val item = items[(clock / 60) % items.size]
        return Advice(AdviceType.ITEM, "Siapkan ${item.name}", item.reason)
    }

    private fun farming(clock: Int): Advice {
        val slot = clock / ROLE_TIP_ROTATE_S
        profile.role?.let { role ->
            if (slot % 3 == 2) itemAdvice(clock)?.let { return it }
            val roleTips = Strategy.calmTips(role, clock >= LATE_GAME)
            return roleTips[slot % roleTips.size]
        }
        val tips = when {
            clock < timings.turtleFirst -> EARLY_TIPS
            clock < LATE_GAME -> MID_TIPS
            else -> LATE_TIPS
        }
        return tips[(clock / TIP_ROTATE_S) % tips.size]
    }

    private fun objectiveLabel(clock: Int): String {
        fun label(name: String, next: Int) =
            if (clock >= next) "$name: cek map" else "$name ${formatClock(next - clock)}"
        val turtle = turtleNext
        return if (turtle != null && clock < timings.lordFirst) label("Turtle", turtle) else label("Lord", lordNext)
    }

    private companion object {
        const val CLOCK_STALE_MS = 45_000L
        const val CLOCK_TOLERANCE_S = 5
        const val MAX_MATCH_SECONDS = 60 * 60
        const val SAME_BANNER_MS = 7_000L
        const val FIGHT_WINDOW_MS = 25_000L
        const val WARN_BEFORE_S = 35
        const val REMIND_AFTER_S = 20
        const val LATE_GAME = 12 * 60
        const val UP_KNOWN_S = 60
        const val TIP_ROTATE_S = 20
        const val ROLE_TIP_ROTATE_S = 30

        val EARLY_TIPS = listOf(
            Advice(AdviceType.FARMING, "Bersihkan minion", "Awal game: kejar gold dan level"),
            Advice(AdviceType.FARMING, "Ambil jungle terdekat", "Awal game: jangan lewatkan buff"),
        )
        val MID_TIPS = listOf(
            Advice(AdviceType.FARMING, "Bersihkan minion lane", "Situasi tenang, tambah gold"),
            Advice(AdviceType.FARMING, "Ambil jungle, lihat minimap", "Situasi tenang, tambah gold"),
            Advice(AdviceType.OBJECTIVE, "Cicil turret bila aman", "Dorong minion dulu ke turret musuh"),
        )
        val LATE_TIPS = listOf(
            Advice(AdviceType.FARMING, "Bersihkan minion bersama tim", "Akhir game: jangan jalan sendiri"),
            Advice(AdviceType.DEFEND, "Jaga lane dekat base", "Akhir game: satu lane jebol bisa kalah"),
            Advice(AdviceType.OBJECTIVE, "Dorong lane lalu cek Lord", "Akhir game: Lord menentukan"),
        )
    }
}
