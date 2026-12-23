package com.mlcoach.offline.coach

import kotlin.math.abs

/**
 * Mengubah teks OCR menjadi informasi pertandingan.
 *
 * Teks pengumuman bisa berbeda per bahasa dan patch. Jika sebuah pengumuman tidak dikenali,
 * lihat kartu "Teks terbaca terakhir" di aplikasi lalu tambahkan katanya ke daftar di bawah.
 */
object HudParser {

    private val turretWords = listOf("turret", "tower", "menara")
    private val baseWords = listOf("base", "markas")
    private val attackedWords = listOf("attack", "attacked", "diserang")
    private val destroyedWords = listOf("destroyed", "hancur", "dihancurkan")
    private val ownWords = listOf("your", "our", "ally", "allied", "kita", "kamu", "sekutu")
    private val allyWords = listOf("ally", "teammate", "teman", "sekutu", "rekan")
    private val enemyWords = listOf("enemy", "enemies", "musuh", "lawan")
    private val slainWords =
        listOf("slain", "killed", "defeated", "terbunuh", "dibunuh", "dikalahkan", "tewas", "gugur")
    private val spawnWords = listOf("spawn", "spawns", "soon", "appear", "appeared", "muncul", "segera")

    private val clockRegex = Regex("""(?<!\d)(?<!:)(\d{1,2})\s?(?::|;)\s?([0-5]\d)(?!\d)(?!:)""")
    private val scoreRegex = Regex("""^\d{1,2}$""")

    fun parse(lines: List<OcrLine>): HudReading {
        val hud = lines.filter { it.centerY < 0.20f && it.centerX in 0.25f..0.80f }

        // Jam pertandingan: format m:ss di bagian atas, yang paling dekat ke tengah.
        val clockHit = hud
            .mapNotNull { line -> clockRegex.find(fixDigits(line.text))?.let { line to it } }
            .minByOrNull { (line, _) -> abs(line.centerX - 0.5f) + line.centerY }

        var clock: Int? = null
        var ally: Int? = null
        var enemy: Int? = null
        if (clockHit != null) {
            val (clockLine, match) = clockHit
            clock = match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()

            // Skor kill: angka terdekat di kiri (tim sendiri) dan kanan (musuh) jam.
            val fixed = fixDigits(clockLine.text)
            ally = Regex("""(\d{1,2})\s*$""").find(fixed.substring(0, match.range.first))
                ?.groupValues?.get(1)?.toInt()
            enemy = Regex("""^\s*(\d{1,2})(?!\d)""").find(fixed.substring(match.range.last + 1))
                ?.groupValues?.get(1)?.toInt()

            val numbers = hud
                .filter { it !== clockLine && abs(it.centerX - clockLine.centerX) < 0.18f }
                .mapNotNull { line ->
                    fixDigits(line.text).trim().takeIf(scoreRegex::matches)?.let { line.centerX to it.toInt() }
                }
            ally = ally ?: numbers.filter { it.first < clockLine.centerX }.maxByOrNull { it.first }?.second
            enemy = enemy ?: numbers.filter { it.first > clockLine.centerX }.minByOrNull { it.first }?.second
        }
        // Hanya dipakai bila kedua sisi terbaca, supaya angka nyasar tidak dianggap skor.
        val scoreOk = ally != null && enemy != null
        return HudReading(
            clockSeconds = clock,
            allyKills = if (scoreOk) ally else null,
            enemyKills = if (scoreOk) enemy else null,
            events = lines.mapNotNull { eventOf(it.text) }.toSet(),
        )
    }

    internal fun eventOf(raw: String): GameEvent? {
        val words = raw.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 12) return null
        fun has(options: List<String>) = words.any { w -> options.any { similar(w, it) } }
        fun has(vararg options: String) = has(options.toList())

        if (words.size <= 2 && has("victory", "defeat", "kemenangan", "kekalahan")) return GameEvent.MATCH_END

        val turret = has(turretWords)
        if ((turret || has(baseWords)) && has(attackedWords) && !has(enemyWords)) {
            return GameEvent.BASE_UNDER_ATTACK
        }
        if (turret && has(destroyedWords)) {
            return when {
                has(ownWords) -> GameEvent.OWN_TURRET_LOST
                has(enemyWords) -> GameEvent.ENEMY_TURRET_DESTROYED
                else -> null
            }
        }

        val slain = has(slainWords)
        if (has("turtle")) return if (slain) GameEvent.TURTLE_SLAIN else if (has(spawnWords)) GameEvent.TURTLE_SOON else null
        if ("lord" in words) return if (slain) GameEvent.LORD_SLAIN else if (has(spawnWords)) GameEvent.LORD_SOON else null

        if (has("respawn", "respawning")) return GameEvent.PLAYER_DEAD
        if (slain) {
            val allyMentioned = has(allyWords)
            val enemyMentioned = has(enemyWords)
            val passive = "been" in words || "telah" in words
            return when {
                "you" in words && passive -> GameEvent.PLAYER_DEAD
                "kamu" in words && has("terbunuh", "dibunuh", "dikalahkan", "gugur") && !enemyMentioned ->
                    GameEvent.PLAYER_DEAD
                "you" in words && enemyMentioned -> GameEvent.ENEMY_SLAIN
                allyMentioned && !enemyMentioned -> GameEvent.ALLY_SLAIN
                enemyMentioned && !allyMentioned -> GameEvent.ENEMY_SLAIN
                else -> null
            }
        }

        // Quick chat tim. Dibatasi kalimat pendek supaya obrolan panjang tidak ikut terbaca.
        if (words.size <= 6) {
            if (has("retreat", "mundur")) return GameEvent.PING_RETREAT
            if (has("launch", "serang", "gather", "kumpul")) return GameEvent.PING_ATTACK
        }
        return null
    }

    /** OCR sering membaca 0 sebagai O dan 1 sebagai l/I; betulkan hanya bila teksnya memang angka. */
    private fun fixDigits(text: String): String {
        val fixed = text
            .replace('O', '0').replace('o', '0')
            .replace('I', '1').replace('l', '1').replace('|', '1')
        return if (fixed.any { it.isLetter() }) text else fixed
    }

    /** Toleransi satu huruf salah untuk kata panjang (mis. "turtie" untuk "turtle"). */
    private fun similar(word: String, target: String): Boolean {
        if (word == target) return true
        if (target.length < 6 || abs(word.length - target.length) > 1) return false
        return editDistance(word, target) <= 1
    }

    internal fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
