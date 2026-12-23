package com.mlcoach.offline.review

import com.mlcoach.offline.coach.CoachResult
import com.mlcoach.offline.coach.HudReading
import com.mlcoach.offline.coach.Scoreboard
import com.mlcoach.offline.vision.MapPoint
import com.mlcoach.offline.vision.VisionReading

enum class Status(val wire: String) { DETECTED("terdeteksi"), ESTIMATED("perkiraan"), UNKNOWN("tidak_diketahui") }

/** Satu hasil pembacaan. [value] hanya berisi angka, teks, list, atau map supaya mudah dijadikan JSON. */
data class Detection(
    val kind: String,
    val value: Any?,
    val confidence: Float,
    val tMs: Long,
    val status: Status,
    val source: String,
)

object Detections {

    fun ofVision(v: VisionReading?, tMs: Long): List<Detection> {
        fun item(kind: String, value: Any?, confidence: Float) =
            if (value == null) Detection(kind, null, 0f, tMs, Status.UNKNOWN, "cv")
            else Detection(kind, value, confidence, tMs, Status.DETECTED, "cv")
        val map = v?.takeIf { it.mapVisible }
        return listOf(
            item("hp", v?.hp, v?.barConfidence ?: 0f),
            item("mana", v?.mana, v?.barConfidence ?: 0f),
            item("self", map?.self?.wire(), map?.mapConfidence ?: 0f),
            // Daftar kosong hanya berarti "tidak ada" bila minimap memang terbaca.
            item("allies", map?.allies?.map { it.wire() }, map?.mapConfidence ?: 0f),
            item("enemies", map?.enemies?.map { it.wire() }, map?.mapConfidence ?: 0f),
        )
    }

    fun ofText(reading: HudReading, result: CoachResult, board: Scoreboard?, hero: String?, tMs: Long): List<Detection> = buildList {
        fun put(kind: String, value: Any?, confidence: Float, status: Status = Status.DETECTED) {
            if (value != null) add(Detection(kind, value, confidence, tMs, status, "ocr"))
        }
        put("clock", reading.clockSeconds, 0.9f)
        val ally = reading.allyKills
        val enemy = reading.enemyKills
        if (ally != null && enemy != null) put("score", mapOf("ally" to ally, "enemy" to enemy), 0.8f)
        reading.kda?.let { (k, d, a) -> put("kda", mapOf("kills" to k, "deaths" to d, "assists" to a), 0.75f) }
        result.objective?.takeIf { it.inSeconds in -60..300 }?.let {
            val value = mapOf("name" to it.name, "inSeconds" to it.inSeconds)
            if (it.confirmed) put("objective", value, 0.9f) else put("objective", value, 0.5f, Status.ESTIMATED)
        }
        if (board != null) {
            put("own_hero", hero, 0.85f)
            put("ally_heroes", board.allies.takeIf { it.isNotEmpty() }, 0.85f)
            put("enemy_heroes", board.enemies.takeIf { it.isNotEmpty() }, 0.85f)
            val own = board.allyTeamGold
            val other = board.enemyTeamGold
            if (own != null && other != null) put("team_gold", mapOf("ally" to own, "enemy" to other), 0.8f)
            put("own_gold", hero?.let { board.allyGold[it] }, 0.8f)
        }
    }

    private fun MapPoint.wire() = mapOf("x" to x, "y" to y)
}
