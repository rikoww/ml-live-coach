package com.mlcoach.offline.coach

import com.mlcoach.offline.vision.MapPoint
import com.mlcoach.offline.vision.VisionReading
import kotlin.math.roundToInt

data class MatchReport(val score: Int?, val lines: List<String>, val training: List<String>)

/**
 * Mengambil keputusan dari dua sumber: teks (jam, skor, papan skor) dan gambar (HP, minimap).
 * Urutan prioritas: hindari mati, objektif, farming, bantu teman, war, turret.
 * Setiap aturan hanya berjalan bila data yang dibutuhkannya terdeteksi.
 */
class LiveCoach(private val engine: CoachEngine = CoachEngine()) {

    private class Candidate(val priority: Int, val advice: Advice)

    private val log = MatchLog()
    private var vision: VisionReading? = null
    private var visionAtMs = 0L
    private var enemySeenAtMs = 0L
    private var lastText: CoachResult? = null
    private var clockSeenAtMs = 0L
    private var latestMs = 0L

    private var shown: Candidate? = null
    private var shownAtMs = 0L
    private val lastShown = mutableMapOf<String, Long>()

    var scoreboard: Scoreboard? = null
        private set
    var ownHero: String? = null
        private set

    /** Laporan pertandingan terakhir; tersedia setelah match selesai atau pemantauan dihentikan. */
    var report: MatchReport? = null
        private set

    var profile: Profile = Profile()

    val detectedThreats: Set<Threat> get() = Heroes.threats(scoreboard?.enemies.orEmpty())

    fun onText(reading: HudReading, board: Scoreboard?, hero: String?, nowMs: Long): CoachResult {
        if (board != null) {
            scoreboard = board
            if (hero != null) ownHero = hero
        }
        engine.profile = profile.copy(threats = profile.threats + Heroes.threats(scoreboard?.enemies.orEmpty()))
        val ended = GameEvent.MATCH_END in reading.events
        val before = lastText?.clockSeconds
        val result = engine.update(reading, nowMs)
        val after = result.clockSeconds
        if (reading.clockSeconds != null) clockSeenAtMs = nowMs
        // Jam mundur jauh = pertandingan baru; jam hilang lama = pertandingan sudah selesai.
        if (ended || (before != null && after != null && after < before - 60)) finishMatch()
        lastText = result
        if (after != null) log.text(after, reading, result, board, ownHero, nowMs)
        // OCR selesai lebih lambat dari pembacaan gambar, jadi saran dipilih untuk waktu terbaru.
        return choose(nowMs)
    }

    fun onVision(reading: VisionReading?, nowMs: Long): CoachResult {
        if (reading != null && reading.mapVisible) {
            vision = reading
            visionAtMs = nowMs
            if (enemySeenAtMs == 0L || reading.enemies.isNotEmpty()) enemySeenAtMs = nowMs
            engine.clockAt(nowMs)?.let { clock ->
                log.vision(reading, nowMs)
                log.objective(clock, engine.nextObjective(clock), reading.self)
            }
        }
        return choose(nowMs)
    }

    fun finishMatch() {
        log.finish(profile.role)?.let { report = it }
        log.clear()
        scoreboard = null
        ownHero = null
        vision = null
        enemySeenAtMs = 0L
    }

    // ---------------------------------------------------------------- pemilihan saran

    private fun choose(atMs: Long): CoachResult {
        val nowMs = maxOf(atMs, latestMs)
        latestMs = nowMs
        val clock = engine.clockAt(nowMs)
        val base = lastText?.copy(clockSeconds = clock, nextObjective = clock?.let(engine::labelAt)) ?: CoachResult(
            Advice(AdviceType.WAITING, "Menunggu pertandingan", "Jam pertandingan belum terbaca"), null, null, null, null,
        )
        if (clock == null) {
            if (log.active && nowMs - clockSeenAtMs > 60_000) finishMatch()
            shown = null
            val lost = clockSeenAtMs > 0 && nowMs - clockSeenAtMs in 45_000..180_000
            return base.copy(
                nextObjective = null,
                advice = if (lost) {
                    Advice(AdviceType.WAITING, "Layar tidak terbaca", "Bila masih bermain, tekan STOP lalu START lagi")
                } else {
                    Advice(AdviceType.WAITING, "Menunggu pertandingan", "Jam pertandingan belum terbaca")
                },
            )
        }
        val best = candidates(base, clock, nowMs)
            .filter { !onCooldown(it, nowMs) }
            .maxByOrNull { it.priority }
        val current = shown
        val keep = current != null && nowMs - shownAtMs < HOLD_MS && (best == null || best.priority <= current.priority + 5)
        if (!keep && best != null && best.advice.headline != current?.advice?.headline) {
            shown = best
            shownAtMs = nowMs
        } else if (!keep && best != null) {
            shown = best
        }
        val chosen = shown ?: return base
        lastShown[chosen.advice.headline] = nowMs
        if (chosen.priority >= DANGER) log.warned(nowMs)
        return base.copy(advice = chosen.advice)
    }

    /** Kalimat yang sudah tampil cukup lama tidak diulang dulu, kecuali bahaya nyata. */
    private fun onCooldown(candidate: Candidate, nowMs: Long): Boolean {
        if (candidate.priority >= DANGER || candidate.priority <= CALM) return false
        val headline = candidate.advice.headline
        if (headline == shown?.advice?.headline) return nowMs - shownAtMs > MAX_SHOW_MS
        return lastShown[headline]?.let { nowMs - it < REPEAT_MS } == true
    }

    private fun candidates(base: CoachResult, clock: Int, nowMs: Long): List<Candidate> {
        val list = mutableListOf<Candidate>()
        fun add(priority: Int, type: AdviceType, headline: String, reason: String) {
            list += Candidate(priority, Advice(type, headline, reason))
        }
        engine.adviceAt(nowMs)?.let { advice ->
            val priority = when (advice.type) {
                AdviceType.DEFEND, AdviceType.RETREAT -> 85
                AdviceType.OBJECTIVE -> 70
                AdviceType.WAR -> 50
                else -> CALM
            }
            list += Candidate(priority, advice)
        }

        val v = vision?.takeIf { nowMs - visionAtMs < 5_000 } ?: return list
        val hp = v.hp
        val self = v.self
        val near = self?.let { me -> v.enemies.count { it.distanceTo(me) < NEAR } } ?: 0
        val friends = self?.let { me -> v.allies.count { it.distanceTo(me) < NEAR } } ?: 0
        val percent = hp?.let { (it * 100).roundToInt() }
        val objective = engine.nextObjective(clock)

        // 1. Hindari kematian yang tidak perlu
        if (hp != null && hp in 0.01f..0.30f) {
            if (near > 0) add(100, AdviceType.RETREAT, "Mundur sekarang!", "HP $percent% dan $near musuh dekat")
            else add(92, AdviceType.RETREAT, "Isi HP dulu, jangan maju", "HP tinggal $percent%")
        }
        if (self != null) {
            if (near >= 2 && near > friends + 1) {
                add(96, AdviceType.RETREAT, "Mundur, kalah jumlah", "$near musuh dekat, temanmu $friends")
            }
            val hiddenS = (nowMs - enemySeenAtMs) / 1000
            if (self.depth > 0.10f && v.enemies.isEmpty() && hiddenS >= 12 && clock > 60) {
                add(88, AdviceType.RETREAT, "Musuh tidak terlihat, main aman", "Kamu di area musuh, $hiddenS detik tanpa info")
            }
            val closest = v.allies.minOfOrNull { it.distanceTo(self) }
            if (self.depth > 0.20f && v.allies.size >= 3 && closest != null && closest > 0.45f) {
                add(86, AdviceType.RETREAT, "Terlalu jauh dari tim", "Teman terdekat tidak bisa membantu")
            }
        }

        // 2. Amankan objektif
        if (objective != null && objective.confirmed && objective.inSeconds in 1..40) {
            val pit = objective.pit
            if (hp != null && hp < 0.55f) {
                add(76, AdviceType.OBJECTIVE, "Recall dulu sebelum ${objective.name}", "HP $percent%, muncul ${objective.inSeconds} detik lagi")
            } else if (self != null && pit != null && self.distanceTo(pit) > 0.40f && !(profile.role == Role.GOLD && objective.name == "Turtle")) {
                add(74, AdviceType.OBJECTIVE, "Rotasi ke ${objective.name} sekarang", "Muncul ${objective.inSeconds} detik lagi, posisimu masih jauh")
            }
        }

        if (self != null && (hp == null || hp > 0.55f)) {
            // 4. Bantu rekan satu tim
            v.allies.filter { it.distanceTo(self) in 0.18f..0.42f }.firstOrNull { ally ->
                val foes = v.enemies.count { it.distanceTo(ally) < 0.13f }
                foes >= 1 && foes >= v.allies.count { it.distanceTo(ally) < 0.13f }
            }?.let { add(58, AdviceType.WAR, "Bantu teman di ${areaName(it)}", "Temanmu sedang didatangi musuh") }
            // 5. Cari peluang team fight
            if (near >= 1 && friends + 1 > near && friends >= 1) {
                add(52, AdviceType.WAR, "Unggul jumlah, boleh war", "${friends + 1} lawan $near yang terlihat")
            }
        }

        // 3 dan 6. Penyesuaian unggul atau tertinggal
        goldLead()?.let { lead ->
            if ((clock / 30) % 4 == 3) when {
                lead <= -0.12f -> add(45, AdviceType.FARMING, "Tertinggal: farm aman dulu", "Hindari war, tunggu item jadi")
                lead >= 0.12f -> add(45, AdviceType.OBJECTIVE, "Unggul: dorong turret bersama", "Jangan beri musuh waktu mengejar")
            }
        }
        return list
    }

    private fun goldLead(): Float? {
        val own = scoreboard?.allyTeamGold ?: return null
        val enemy = scoreboard?.enemyTeamGold ?: return null
        return (own - enemy) / enemy.coerceAtLeast(1).toFloat()
    }

    private companion object {
        const val DANGER = 85
        const val CALM = 30
        const val NEAR = 0.20f
        const val HOLD_MS = 5_000L
        const val MAX_SHOW_MS = 14_000L
        const val REPEAT_MS = 40_000L
    }
}

internal fun areaName(p: MapPoint): String = when {
    p.x < 0.15f || p.y < 0.13f -> "lane atas"
    p.y > 0.87f || p.x > 0.85f -> "lane bawah"
    kotlin.math.abs(p.x + p.y - 1f) < 0.14f -> "lane tengah"
    p.depth < 0f -> "jungle sendiri"
    else -> "jungle musuh"
}

/** Catatan selama match, dipakai untuk evaluasi. Hanya menilai hal yang benar-benar terekam. */
class MatchLog {
    private var firstClock: Int? = null
    private var lastClock = 0
    private var samples = 0
    private var hpSamples = 0
    private var lowHpExposed = 0
    private var aloneDeep = 0
    private var kda: Triple<Int, Int, Int>? = null
    private var pendingKda: Triple<Int, Int, Int>? = null
    private var textDeaths = 0
    private var teamKills = 0
    private var deathsAlone = 0
    private var deathsAfterWarning = 0
    private var lastWarning = 0L
    private var lastDanger: VisionReading? = null
    private var objectives = 0
    private var objectivesAttended = 0
    private var lastObjectiveClock = -100
    private var heroGold: Int? = null
    private var averageGold: Int? = null
    private var goldClock = 0

    val active: Boolean get() = firstClock != null

    fun clear() {
        firstClock = null; lastClock = 0; samples = 0; hpSamples = 0; lowHpExposed = 0; aloneDeep = 0
        kda = null; pendingKda = null; textDeaths = 0; teamKills = 0; deathsAlone = 0; deathsAfterWarning = 0
        lastWarning = 0; lastDanger = null; objectives = 0; objectivesAttended = 0; lastObjectiveClock = -100
        heroGold = null; averageGold = null; goldClock = 0
    }

    fun warned(nowMs: Long) { lastWarning = nowMs }

    fun vision(v: VisionReading, nowMs: Long) {
        val self = v.self ?: return
        samples++
        val near = v.enemies.count { it.distanceTo(self) < 0.20f }
        val closest = v.allies.minOfOrNull { it.distanceTo(self) }
        if (self.depth > 0.15f && (closest == null || closest > 0.35f)) aloneDeep++
        v.hp?.let { hpSamples++; if (it < 0.35f && near > 0) lowHpExposed++ }
        if (near > 0 || (v.hp ?: 1f) < 0.5f) lastDanger = v
    }

    fun text(clock: Int, reading: HudReading, result: CoachResult, board: Scoreboard?, hero: String?, nowMs: Long) {
        if (firstClock == null) firstClock = clock
        lastClock = clock
        result.allyKills?.let { teamKills = it }
        // KDA harus terbaca sama dua kali, dan tidak boleh berkurang.
        reading.kda?.let { read ->
            val old = kda
            val valid = old == null || (read.first >= old.first && read.second in old.second..old.second + 1 && read.third >= old.third)
            if (valid && read == pendingKda) {
                if (old != null && read.second > old.second) death(nowMs)
                kda = read
            }
            pendingKda = read
        }
        if (kda == null && GameEvent.PLAYER_DEAD in reading.events && nowMs - lastTextDeath > 20_000) {
            lastTextDeath = nowMs; textDeaths++; death(nowMs)
        }
        if (board != null && hero != null && board.allyGold.size >= 4) {
            heroGold = board.allyGold[hero]
            averageGold = board.allyGold.values.average().toInt()
            goldClock = clock
        }
    }

    /** Dicatat sekali per kemunculan, saat hitung mundur dari minimap hampir habis. */
    fun objective(clock: Int, objective: Objective?, self: MapPoint?) {
        val pit = objective?.pit ?: return
        if (self == null || objective.inSeconds !in 0..6 || clock - lastObjectiveClock <= 60) return
        lastObjectiveClock = clock
        objectives++
        if (self.distanceTo(pit) < 0.32f) objectivesAttended++
    }

    private var lastTextDeath = 0L

    private fun death(nowMs: Long) {
        lastDanger?.let { v ->
            val self = v.self
            if (self != null && v.allies.none { it.distanceTo(self) < 0.22f }) deathsAlone++
        }
        if (nowMs - lastWarning < 25_000) deathsAfterWarning++
    }

    fun finish(role: Role?): MatchReport? {
        val start = firstClock ?: return null
        val minutes = (lastClock - start) / 60f
        if (minutes < 2f) return null
        val deaths = kda?.second ?: textDeaths.takeIf { it > 0 }
        val lines = mutableListOf<String>()
        val training = mutableListOf<String>()
        val scores = mutableListOf<Float>()
        fun grade(value: Float) { scores += value.coerceIn(0f, 100f) }

        if (deaths != null) {
            grade(100 - deaths / minutes * 10 * 22)
            lines += "Keputusan: mati $deaths kali" + if (deathsAfterWarning > 0) ", $deathsAfterWarning di antaranya sesaat setelah tanda bahaya terlihat." else "."
            if (deathsAfterWarning > 0) training += "Mundur begitu HP rendah atau kalah jumlah, jangan tunggu satu skill lagi."
        } else lines += "Keputusan: jumlah kematian tidak terbaca."

        if (samples >= 40) {
            val alone = aloneDeep * 100f / samples
            val exposed = if (hpSamples > 0) lowHpExposed * 100f / hpSamples else 0f
            grade(100 - alone * 1.5f - exposed * 4)
            lines += "Positioning: ${alone.roundToInt()}% waktu sendirian di area musuh, ${exposed.roundToInt()}% waktu HP rendah di dekat musuh" +
                if (deathsAlone > 0) ", $deathsAlone kematian tanpa teman di dekatmu." else "."
            if (alone > 15) training += "Sebelum melewati sungai, pastikan ada teman dalam satu layar."
            if (exposed > 5) training += "Recall saat HP di bawah 35%, apalagi bila musuh terlihat di minimap."
        } else lines += "Positioning: data minimap terlalu sedikit."

        if (objectives > 0) {
            grade(objectivesAttended * 100f / objectives)
            lines += "Rotasi: hadir di $objectivesAttended dari $objectives kemunculan Turtle atau Lord yang terbaca."
            if (objectivesAttended < objectives && role != Role.GOLD) training += "Mulai jalan ke Turtle atau Lord 30 detik sebelum muncul."
        } else lines += "Rotasi: waktu Turtle dan Lord tidak terbaca."

        val own = kda
        if (own != null && teamKills >= 5) {
            val share = (own.first + own.third) * 100f / teamKills
            grade(share / 65 * 100)
            lines += "Macro: terlibat di ${share.roundToInt().coerceAtMost(100)}% kill tim (${own.first}/${own.second}/${own.third})."
            if (share < 45) training += "Lihat minimap setiap selesai satu wave, lalu bantu lane terdekat."
        } else lines += "Macro: keterlibatan kill belum cukup data."

        val gold = heroGold
        val average = averageGold
        if (gold != null && average != null) {
            val ratio = gold * 100f / average
            if (role != Role.ROAM) grade(ratio - 10)
            lines += "Farming: gold $gold di menit ${goldClock / 60}, ${ratio.roundToInt()}% dari rata-rata tim."
            if (ratio < 95 && role != Role.ROAM) training += "Jangan lewatkan wave: habiskan minion dulu sebelum rotasi."
        } else lines += "Farming: buka papan skor sesekali supaya gold bisa dinilai."

        if (training.isEmpty()) training += "Pertahankan. Naikkan target: kurangi satu kematian di match berikutnya."
        val score = if (scores.size >= 3) scores.average().roundToInt() else null
        return MatchReport(score, lines, training.take(3))
    }
}
