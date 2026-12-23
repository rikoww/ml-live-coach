package com.mlcoach.offline.coach

/** Satu baris teks hasil OCR. Koordinat dinormalisasi 0..1 terhadap ukuran layar. */
data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

enum class AdviceType(val label: String) {
    WAITING("SIAGA"),
    FARMING("FARMING"),
    WAR("WAR"),
    RETREAT("RETREAT"),
    OBJECTIVE("OBJECTIVE"),
    DEFEND("DEFEND"),
    ITEM("ITEM"),
}

data class Advice(
    val type: AdviceType,
    /** Kalimat perintah singkat, dibaca sekilas saat bermain. */
    val headline: String,
    /** Alasan saran muncul, dari informasi yang terbaca. */
    val reason: String,
    /** True bila hanya berasal dari jadwal umum, bukan dari sesuatu yang terlihat. */
    val scheduled: Boolean = false,
)

/** Kejadian yang dikenali dari teks pengumuman di layar. */
enum class GameEvent {
    BASE_UNDER_ATTACK,
    OWN_TURRET_LOST,
    ENEMY_TURRET_DESTROYED,
    PLAYER_DEAD,
    ALLY_SLAIN,
    ENEMY_SLAIN,
    TURTLE_SLAIN,
    LORD_SLAIN,
    TURTLE_SOON,
    LORD_SOON,
    PING_RETREAT,
    PING_ATTACK,
    MATCH_END,
}

/** Semua yang berhasil dibaca dari satu screenshot. */
data class HudReading(
    val clockSeconds: Int?,
    val allyKills: Int?,
    val enemyKills: Int?,
    val events: Set<GameEvent>,
    /** Kill, death, assist pemain sendiri. */
    val kda: Triple<Int, Int, Int>? = null,
    /** Hitung mundur objektif yang tertulis di minimap. */
    val pitSeconds: Int? = null,
    /** True bila hitung mundur ada di pit kanan bawah, false bila kiri atas. */
    val pitIsRight: Boolean = true,
)

data class CoachResult(
    val advice: Advice,
    val clockSeconds: Int?,
    val allyKills: Int?,
    val enemyKills: Int?,
    /** Mis. "Turtle 0:35", atau null bila belum ada jam pertandingan. */
    val nextObjective: String?,
    val objective: Objective? = null,
)

/** @param confirmed waktunya dibaca dari minimap, bukan perkiraan jadwal. */
data class Objective(
    val name: String,
    val inSeconds: Int,
    val confirmed: Boolean,
    val pit: com.mlcoach.offline.vision.MapPoint?,
)

fun formatClock(totalSeconds: Int): String =
    "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
