package com.mlcoach.offline.coach

import com.mlcoach.offline.vision.MapPoint
import com.mlcoach.offline.vision.VisionReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCoachTest {

    private val coach = LiveCoach().apply { profile = Profile(Role.JUNGLER) }

    private fun hud(clock: Int, ally: Int = 3, enemy: Int = 3, kda: Triple<Int, Int, Int>? = null, pit: Int? = null) =
        HudReading(clock, ally, enemy, emptySet(), kda, pit)

    private fun text(clock: Int, ally: Int = 3, enemy: Int = 3, kda: Triple<Int, Int, Int>? = null, pit: Int? = null) =
        coach.onText(hud(clock, ally, enemy, kda, pit), null, null, clock * 1000L)

    private fun see(
        clock: Int, hp: Float?, self: MapPoint?, allies: List<MapPoint> = emptyList(), enemies: List<MapPoint> = emptyList(),
    ) = coach.onVision(VisionReading(hp, 0.5f, self, allies, enemies), clock * 1000L)

    private val river = MapPoint(0.5f, 0.5f)

    @Test fun `hp rendah dekat musuh selalu paling utama`() {
        text(200); text(204)
        val advice = see(205, 0.2f, river, listOf(MapPoint(0.1f, 0.9f)), listOf(MapPoint(0.55f, 0.45f))).advice
        assertEquals("Mundur sekarang!", advice.headline)
        assertTrue("20%" in advice.reason)
    }

    @Test fun `kalah jumlah menyuruh mundur`() {
        text(200); text(204)
        val foes = listOf(MapPoint(0.55f, 0.45f), MapPoint(0.6f, 0.5f), MapPoint(0.5f, 0.4f))
        assertEquals("Mundur, kalah jumlah", see(205, 0.9f, river, emptyList(), foes).advice.headline)
    }

    @Test fun `musuh hilang saat kamu di area musuh`() {
        text(200); text(204)
        val deep = MapPoint(0.7f, 0.4f)
        val mates = listOf(MapPoint(0.6f, 0.45f))
        see(205, 0.9f, deep, mates, listOf(MapPoint(0.9f, 0.1f)))
        for (t in 207..225 step 2) see(t, 0.9f, deep, mates)
        assertEquals("Musuh tidak terlihat, main aman", see(226, 0.9f, deep, mates).advice.headline)
    }

    @Test fun `hitung mundur di minimap mengalahkan jadwal`() {
        // Kasus dari screenshot asli: menit 4:01, minimap menulis 30.
        text(237, 12, 1, pit = 34)
        val r = text(241, 12, 1, pit = 30)
        assertEquals("Turtle 0:30", r.nextObjective)
        assertTrue(r.objective!!.confirmed)
        assertEquals("Recall dulu sebelum Turtle", see(242, 0.39f, MapPoint(0.39f, 0.16f)).advice.headline)
    }

    @Test fun `objektif lama tidak diklaim masih ada`() {
        text(300); text(304)
        assertEquals("Turtle: cek map", text(308, 5, 3).nextObjective)
        assertTrue("Ambil Turtle" !in text(312, 5, 3).advice.headline)
    }

    @Test fun `tanpa data gambar tidak ada klaim hp atau posisi`() {
        text(200); text(204)
        val advice = coach.onVision(null, 206_000).advice
        assertTrue("HP" !in advice.headline && "HP" !in advice.reason)
    }

    @Test fun `saran yang sama tidak diulang terus`() {
        text(200); text(204)
        val mate = listOf(MapPoint(0.45f, 0.5f), MapPoint(0.5f, 0.55f))
        val foe = listOf(MapPoint(0.55f, 0.45f))
        val seen = (205..260).map { if (it % 4 == 0) text(it); see(it, 0.9f, river, mate, foe).advice.headline }
        assertTrue("Unggul jumlah, boleh war" in seen)
        assertTrue(seen.count { it == "Unggul jumlah, boleh war" } < 35)
        assertTrue(seen.zipWithNext().count { (a, b) -> a != b } <= 8)
    }

    @Test fun `layar hilang meminta aktifkan ulang`() {
        text(200); text(204)
        assertEquals("Layar tidak terbaca", coach.onVision(null, 255_000).advice.headline)
    }

    @Test fun `papan skor asli terbaca`() {
        fun l(t: String, x0: Int, y0: Int, x1: Int, y1: Int) = OcrLine(t, x0 / 1600f, y0 / 720f, x1 / 1600f, y1 / 720f)
        val board = ScoreboardParser.parse(
            listOf(
                l("Equipment", 193, 65, 295, 91), l("\$7.9k", 619, 112, 684, 139), l("$ 5.8k", 917, 112, 984, 139),
                l("1973", 722, 194, 778, 221), l("Lancelot", 315, 218, 390, 240), l("Vexana", 1220, 219, 1285, 240),
                l("[Computer] Vexana", 1088, 198, 1286, 220), l("1617", 724, 291, 775, 311), l("Miya", 314, 309, 357, 333),
                l("Zilong", 1231, 309, 1285, 333), l("1544", 725, 382, 776, 404), l("Zilong", 315, 401, 371, 425),
                l("Hanabi", 1224, 404, 1286, 424), l("1482", 725, 474, 776, 496), l("Alucard", 315, 495, 382, 516),
                l("Tigreal", 1226, 498, 1285, 515), l("1293", 724, 566, 776, 588), l("Tigreal", 316, 587, 377, 610),
                l("Alucard", 1220, 590, 1285, 607),
            ),
        )!!
        assertEquals(listOf("Lancelot", "Miya", "Zilong", "Alucard", "Tigreal"), board.allies)
        assertEquals(listOf("Vexana", "Zilong", "Hanabi", "Tigreal", "Alucard"), board.enemies)
        assertEquals(1973, board.allyGold["Lancelot"])
        assertEquals(7900, board.allyTeamGold)
        assertEquals(5800, board.enemyTeamGold)
        assertEquals(setOf(Threat.HEAL, Threat.MAGIC_BURST, Threat.MARKSMAN), Heroes.threats(board.enemies))
    }

    @Test fun `kda hanya diterima bila tiga angka`() {
        fun l(t: String, x: Float) = OcrLine(t, x, 0.03f, x + 0.01f, 0.05f)
        assertEquals(Triple(6, 0, 2), ScoreboardParser.parseKda(listOf(l("6", 0.778f), l("0", 0.812f), l("2", 0.846f))))
        assertNull(ScoreboardParser.parseKda(listOf(l("6", 0.778f), l("2", 0.846f))))
    }

    @Test fun `evaluasi hanya menilai yang terekam`() {
        for (t in 60..400 step 4) {
            val deaths = if (t < 200) 0 else 2.coerceAtMost(1 + (t - 200) / 100)
            text(t, 10, 5, Triple(4, deaths, 3))
            see(t, 0.8f, MapPoint(0.3f, 0.6f), listOf(MapPoint(0.3f, 0.7f)))
        }
        coach.finishMatch()
        val report = coach.report!!
        assertNotNull(report.score)
        assertTrue(report.lines.any { "mati 2 kali" in it })
        assertTrue(report.lines.any { "70% kill tim" in it })
        assertTrue(report.lines.any { "Farming: buka papan skor" in it })
    }

    @Test fun `rotasi ke objektif ikut dinilai dan label mengikuti waktu`() {
        for (t in 60..126 step 6) text(t, pit = if (t >= 100) 150 - t else null)
        var label: String? = null
        for (t in 128..200 step 2) {
            val r = see(t, 0.9f, MapPoint(0.65f, 0.6f))
            if (t == 140) label = r.nextObjective
            if (t % 8 == 0) text(t)
        }
        assertEquals("Turtle 0:10", label)
        coach.finishMatch()
        assertTrue(coach.report!!.lines.any { "hadir di 1 dari 1" in it })
    }

    @Test fun `match terlalu singkat tidak dinilai`() {
        text(10); text(14)
        coach.finishMatch()
        assertNull(coach.report)
    }
}
