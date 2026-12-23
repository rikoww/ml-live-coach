package com.mlcoach.offline.vision

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Gambar layar sebagai piksel ARGB; tidak bergantung pada Android supaya bisa diuji di JVM. */
class Frame(val width: Int, val height: Int, val pixels: IntArray)

/** Posisi di minimap, 0..1. Base sendiri di kiri bawah, base musuh di kanan atas. */
data class MapPoint(val x: Float, val y: Float) {
    fun distanceTo(other: MapPoint): Float = hypot(x - other.x, y - other.y)

    /** -1 = base sendiri, 0 = sungai, +1 = base musuh. */
    val depth: Float get() = x - y
}

/** Nilai null atau daftar kosong berarti tidak terdeteksi, bukan nol. */
data class VisionReading(
    val hp: Float?,
    val mana: Float?,
    val self: MapPoint?,
    val allies: List<MapPoint>,
    val enemies: List<MapPoint>,
    /** Seberapa utuh bentuk yang ditemukan, 0..1. Ini ukuran mutu bacaan, bukan peluang yang terkalibrasi. */
    val barConfidence: Float = 0.9f,
    val mapConfidence: Float = 0.9f,
) {
    val mapVisible: Boolean get() = self != null || allies.isNotEmpty()
}

/**
 * Computer vision berbasis warna dan bentuk, dikalibrasi dari tampilan Mobile Legends 1600x720.
 * Ukuran lain diskalakan mengikuti tinggi layar.
 */
object GameVision {

    private const val BAR_WIDTH = 121f
    private const val MAP_LEFT = 70f
    private const val MAP_SIZE = 228f
    private const val RING_RADIUS = 12.5f
    private const val ANGLES = 48

    fun read(frame: Frame): VisionReading? {
        if (frame.width < frame.height * 1.5f) return null // game selalu lanskap
        val scale = frame.height / 720f
        val bar = findOwnBar(frame, scale)
        val self = findRings(frame, scale, 0.16f, ::isSelfRing).maxByOrNull { it.second }
        val allies = findRings(frame, scale, 0.45f, ::isAllyRing).take(4)
        val enemies = findRings(frame, scale, 0.34f, ::isEnemyRing).take(5)
        // Cincin yang terputus lebih meragukan daripada cincin penuh.
        val arcs = (listOfNotNull(self) + allies + enemies).map { it.second }
        val mapConfidence = if (arcs.isEmpty()) 0f else 0.5f + 0.5f * arcs.min().coerceIn(0f, 1f)
        return VisionReading(
            bar?.first, bar?.second, self?.first, allies.map { it.first }, enemies.map { it.first },
            // Bar mana di bawah bar hijau memastikan bahwa itu bar hero sendiri.
            barConfidence = if (bar == null) 0f else if (bar.second != null) 0.95f else 0.7f,
            mapConfidence = mapConfidence,
        )
    }

    /** Baris pemain sendiri di papan skor berlatar lebih terang daripada baris teman. */
    fun highlightedRow(frame: Frame, rows: Map<String, Float>): String? {
        val x = (frame.width * 0.4375f).toInt()
        val light = rows.mapValues { (_, y) ->
            val c = frame.at(x, ((y - 0.012f) * frame.height).toInt())
            g(c) + b(c)
        }.entries.sortedByDescending { it.value }
        if (light.size < 2 || light[0].value - light[1].value < 40) return null
        return light[0].key
    }

    // ------------------------------------------------------------ bar HP dan mana sendiri

    /** Bar hijau dengan bar biru tepat di bawahnya, di sekitar tengah layar, hanya dimiliki hero sendiri. */
    private fun findOwnBar(f: Frame, s: Float): Pair<Float, Float?>? {
        val full = BAR_WIDTH * s
        val x0 = (f.width / 2 - 260 * s).toInt().coerceAtLeast(0)
        val x1 = (f.width / 2 + 200 * s).toInt().coerceAtMost(f.width - 1)
        for (y in (150 * s).toInt()..(430 * s).toInt()) {
            var x = x0
            while (x < x1) {
                if (!isHpGreen(f.at(x, y))) { x++; continue }
                val start = x
                // Garis pembagi memotong bagian atas bar, jadi ukur di tengah sampai hijau terakhir.
                val midY = y + (5 * s).roundToInt()
                val run = countRun(f, start, midY, full, ::isHpGreen)
                x = start + run.coerceAtLeast(1)
                if (run < 3 * s || isHpGreen(f.at(start + (full * 1.08f).toInt(), midY))) continue
                if (countMatching(f, start, midY, run, ::isHpGreen) < 0.85f) continue
                val manaY = y + (12 * s).roundToInt()
                val mana = countRun(f, start, manaY, full, ::isManaBlue)
                val restGray = countMatching(f, start + run + 2, midY, (full - run - 6 * s).toInt(), ::isBarGray)
                val hasMana = mana >= 3 * s
                val isFull = run > full * 0.94f
                if (!(hasMana && (isFull || restGray > 0.6f)) && !(run >= full * 0.25f && restGray > 0.85f && !isFull)) continue
                return (run / full).coerceAtMost(1f) to if (hasMana) (mana / full).coerceAtMost(1f) else null
            }
        }
        return null
    }

    private fun countRun(f: Frame, start: Int, y: Int, max: Float, match: (Int) -> Boolean): Int {
        var last = -1
        for (i in 0..max.toInt()) if (match(f.at(start + i, y))) last = i
        return last + 1
    }

    private fun countMatching(f: Frame, start: Int, y: Int, length: Int, match: (Int) -> Boolean): Float {
        if (length <= 0) return 0f
        return (0 until length).count { match(f.at(start + it, y)) } / length.toFloat()
    }

    // ------------------------------------------------------------ ikon hero di minimap

    /** Mencari lingkaran berwarna. Cincin bisa terputus karena panjangnya mengikuti HP hero. */
    private fun findRings(f: Frame, s: Float, minArc: Float, match: (Int) -> Boolean): List<Pair<MapPoint, Float>> {
        val left = (50 * s).toInt()
        val right = (318 * s).toInt()
        val bottom = (240 * s).toInt()
        val w = right - left
        val votes = IntArray(w * (bottom + 1))
        for (y in 0..bottom) for (x in left until right) {
            if (!match(f.at(x, y))) continue
            for (a in 0 until ANGLES) {
                val cx = x - left + (RING_RADIUS * s * COS[a]).roundToInt()
                val cy = y + (RING_RADIUS * s * SIN[a]).roundToInt()
                if (cx in 0 until w && cy in 0..bottom) votes[cy * w + cx]++
            }
        }
        val found = mutableListOf<Pair<MapPoint, Float>>()
        val centers = mutableListOf<Pair<Int, Int>>()
        // Piksel yang sudah menjadi milik satu ikon tidak boleh dihitung lagi untuk ikon lain,
        // supaya beberapa hero yang berdempetan tidak menghasilkan musuh tambahan.
        val claimed = BooleanArray(w * (bottom + 1))
        for (index in votes.indices.filter { votes[it] >= 8 }.sortedByDescending { votes[it] }) {
            val cx = index % w + left
            val cy = index / w
            if (centers.any { hypot((it.first - cx).toFloat(), (it.second - cy).toFloat()) < 11 * s }) continue
            val arc = arcCoverage(f, cx, cy, s, claimed, left, w, match)
            if (arc < minArc) continue
            centers += cx to cy
            claimRing(cx, cy, s, claimed, left, w)
            found += MapPoint(
                ((cx - MAP_LEFT * s) / (MAP_SIZE * s)).coerceIn(0f, 1f),
                (cy / (MAP_SIZE * s)).coerceIn(0f, 1f),
            ) to arc
            if (found.size >= 6) break
        }
        return found
    }

    /** Bagian lingkaran yang warnanya cocok, dengan toleransi radius satu-dua piksel. */
    private fun arcCoverage(
        f: Frame, cx: Int, cy: Int, s: Float, claimed: BooleanArray, left: Int, w: Int, match: (Int) -> Boolean,
    ): Float {
        var hit = 0
        for (a in 0 until ANGLES) {
            for (r in 11..14) {
                val x = cx + (r * s * COS[a]).roundToInt()
                val y = cy + (r * s * SIN[a]).roundToInt()
                val index = y * w + x - left
                val taken = x - left in 0 until w && index in claimed.indices && claimed[index]
                if (!taken && match(f.at(x, y))) { hit++; break }
            }
        }
        return hit / ANGLES.toFloat()
    }

    private fun claimRing(cx: Int, cy: Int, s: Float, claimed: BooleanArray, left: Int, w: Int) {
        val outer = (15 * s).roundToInt()
        for (dy in -outer..outer) for (dx in -outer..outer) {
            val r = hypot(dx.toFloat(), dy.toFloat())
            val x = cx + dx - left
            val index = (cy + dy) * w + x
            if (r >= 10 * s && r <= 15 * s && x in 0 until w && index in claimed.indices) claimed[index] = true
        }
    }

    private val COS = FloatArray(ANGLES) { cos(2 * PI * it / ANGLES).toFloat() }
    private val SIN = FloatArray(ANGLES) { sin(2 * PI * it / ANGLES).toFloat() }

    private fun Frame.at(x: Int, y: Int): Int =
        if (x in 0 until width && y in 0 until height) pixels[y * width + x] else 0

    private fun r(c: Int) = c shr 16 and 255
    private fun g(c: Int) = c shr 8 and 255
    private fun b(c: Int) = c and 255

    private fun isHpGreen(c: Int) = g(c) > 165 && r(c) in 60..150 && b(c) < 60 && g(c) - r(c) > 70
    private fun isManaBlue(c: Int) = b(c) > 195 && r(c) < 75 && g(c) in 60..150
    private fun isBarGray(c: Int) = r(c) in 25..95 && maxOf(r(c), g(c), b(c)) - minOf(r(c), g(c), b(c)) <= 8
    private fun isSelfRing(c: Int) = g(c) > 205 && r(c) in 70..135 && b(c) in 105..165
    private fun isAllyRing(c: Int) = b(c) > 215 && g(c) in 165..225 && r(c) in 70..125
    private fun isEnemyRing(c: Int) = r(c) > 200 && g(c) in 40..95 && b(c) in 100..150
}
