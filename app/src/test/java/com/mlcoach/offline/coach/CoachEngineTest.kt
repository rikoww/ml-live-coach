package com.mlcoach.offline.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoachEngineTest {

    private val engine = CoachEngine()

    private fun line(text: String, x: Float = 0.5f, y: Float = 0.3f) =
        OcrLine(text, x - 0.02f, y - 0.02f, x + 0.02f, y + 0.02f)

    private fun hud(clock: String, ally: Int, enemy: Int, vararg banners: String) =
        listOf(line(clock, 0.5f, 0.05f), line("$ally", 0.42f, 0.05f), line("$enemy", 0.58f, 0.05f)) +
            banners.map { line(it) }

    private fun step(atSeconds: Int, lines: List<OcrLine>) =
        engine.update(HudParser.parse(lines), atSeconds * 1000L)

    /** Jalankan pertandingan tenang mulai menit tertentu sampai skor 0-0 terkonfirmasi. */
    private fun warmUp(clock: Int) {
        step(clock, hud(formatClock(clock), 0, 0))
        step(clock + 4, hud(formatClock(clock + 4), 0, 0))
    }

    @Test fun `tanpa jam pertandingan aplikasi menunggu`() {
        assertEquals(AdviceType.WAITING, step(0, listOf(line("Mulai"))).advice.type)
    }

    @Test fun `jam dan skor terbaca`() {
        val r = HudParser.parse(hud("08:12", 5, 3))
        assertEquals(492, r.clockSeconds)
        assertEquals(5, r.allyKills)
        assertEquals(3, r.enemyKills)
    }

    @Test fun `jam dan skor dalam satu baris serta huruf O`() {
        val r = HudParser.parse(listOf(line("12 1O:O5 7", 0.5f, 0.05f)))
        assertEquals(605, r.clockSeconds)
        assertEquals(12, r.allyKills)
        assertEquals(7, r.enemyKills)
    }

    @Test fun `jam di minimap diabaikan`() {
        assertNull(HudParser.parse(listOf(line("1:20", 0.1f, 0.1f))).clockSeconds)
    }

    @Test fun `situasi tenang menyarankan farming`() {
        warmUp(40)
        assertEquals(AdviceType.FARMING, step(48, hud("0:48", 0, 0)).advice.type)
    }

    @Test fun `unggul dua kill menyarankan war`() {
        warmUp(180)
        // Turtle pertama sudah diambil supaya tidak ada objektif aktif.
        step(188, hud("3:08", 0, 0, "Turtle has been slain"))
        assertEquals(AdviceType.WAR, step(192, hud("3:12", 2, 0)).advice.type)
    }

    @Test fun `unggul saat lord ada menyarankan lord`() {
        warmUp(540)
        val advice = step(548, hud("9:08", 2, 0)).advice
        assertEquals(AdviceType.OBJECTIVE, advice.type)
        assertEquals("Ambil Lord sekarang!", advice.headline)
    }

    @Test fun `kalah jumlah menyarankan mundur`() {
        warmUp(200)
        assertEquals(AdviceType.RETREAT, step(208, hud("3:28", 0, 2)).advice.type)
    }

    @Test fun `skor dan teks yang sama tidak dihitung dua kali`() {
        warmUp(200)
        val advice = step(208, hud("3:28", 0, 1, "An ally has been slain")).advice
        assertEquals("Main aman, tunggu tim", advice.headline)
    }

    @Test fun `base diserang selalu diutamakan`() {
        warmUp(700)
        val r = step(708, hud("11:48", 3, 0, "Our base is under attack!"))
        assertEquals(AdviceType.DEFEND, r.advice.type)
    }

    @Test fun `peringatan turtle dan lord`() {
        warmUp(90)
        assertEquals("Siap ke Turtle", step(98, hud("1:38", 0, 0)).advice.headline)
        engine.reset()
        warmUp(450)
        assertEquals("Siap ke Lord", step(458, hud("7:38", 0, 0)).advice.headline)
    }

    @Test fun `lord terbunuh memundurkan jadwal`() {
        warmUp(600)
        val r = step(608, hud("10:08", 0, 0, "Lord has been slain"))
        assertEquals("Lord 3:00", r.nextObjective)
    }

    @Test fun `satu salah baca jam tidak merusak waktu`() {
        warmUp(300)
        assertEquals(308, step(308, hud("55:08", 0, 0)).clockSeconds)
        assertEquals(312, step(312, hud("5:12", 0, 0)).clockSeconds)
    }

    @Test fun `pertandingan baru mereset skor`() {
        warmUp(900)
        engine.update(HudParser.parse(hud("0:20", 0, 0)), 1_000_000)
        val r = engine.update(HudParser.parse(hud("0:24", 0, 0)), 1_004_000)
        assertEquals(24, r.clockSeconds)
        assertEquals("Turtle 1:36", r.nextObjective)
    }

    @Test fun `teks pengumuman dikenali`() {
        val cases = mapOf(
            "You have been slain" to GameEvent.PLAYER_DEAD,
            "You have slain an enemy" to GameEvent.ENEMY_SLAIN,
            "An enemy has been slain" to GameEvent.ENEMY_SLAIN,
            "An ally has been slain" to GameEvent.ALLY_SLAIN,
            "Your turret has been destroyed" to GameEvent.OWN_TURRET_LOST,
            "Enemy turret destroyed" to GameEvent.ENEMY_TURRET_DESTROYED,
            "Turtie has been slain" to GameEvent.TURTLE_SLAIN,
            "Lord akan segera muncul" to GameEvent.LORD_SOON,
            "Turret kita diserang" to GameEvent.BASE_UNDER_ATTACK,
            "Initiate retreat!" to GameEvent.PING_RETREAT,
            "VICTORY" to GameEvent.MATCH_END,
        )
        cases.forEach { (text, event) -> assertEquals(text, event, HudParser.eventOf(text)) }
        assertNull(HudParser.eventOf("Halo semua"))
    }

    @Test fun `saran objektif mengikuti role`() {
        engine.profile = Profile(Role.JUNGLER)
        warmUp(90)
        assertEquals("Simpan Retribution, ke Turtle", step(98, hud("1:38", 0, 0)).advice.headline)
        engine.profile = Profile(Role.GOLD)
        assertEquals("Tetap farm, awas gank", step(102, hud("1:42", 0, 0)).advice.headline)
    }

    @Test fun `item counter muncul setelah gugur`() {
        engine.profile = Profile(Role.GOLD, Damage.PHYSICAL, setOf(Threat.HEAL))
        warmUp(400)
        step(408, hud("6:48", 0, 1, "You have been slain"))
        val advice = step(422, hud("7:02", 0, 1)).advice
        assertEquals(AdviceType.ITEM, advice.type)
        assertEquals("Siapkan Sea Halberd", advice.headline)
    }

    @Test fun `setiap role punya isi dan saran muat di panel`() {
        for (role in Role.entries) {
            assertEquals(5, Strategy.heroes(role).size)
            val texts = (0..1300 step 5).mapNotNull { Strategy.timedAdvice(role, it)?.headline } +
                listOf("Turtle", "Lord").flatMap {
                    listOf(Strategy.beforeObjective(role, it), Strategy.duringObjective(role, it))
                } + (Strategy.calmTips(role, false) + Strategy.calmTips(role, true)).map { it.headline }
            texts.forEach { assertEquals(it, true, it.length <= 36) }
        }
    }
}
