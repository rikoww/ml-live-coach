package com.mlcoach.offline.review

import com.mlcoach.offline.coach.AdviceType
import com.mlcoach.offline.coach.HudReading
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.Role
import com.mlcoach.offline.net.ServerAddress
import com.mlcoach.offline.vision.Frame
import com.mlcoach.offline.vision.MapPoint
import com.mlcoach.offline.vision.VisionReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewTest {

    private fun hud(clock: Int) = HudReading(clock, 3, 3, emptySet(), Triple(1, 0, 1), null)
    private val mid = MapPoint(0.5f, 0.5f)
    private fun moment(t: Long, origin: Origin, text: String = "$origin$t") = Moment(t, null, AdviceType.WAR, text, "x", 0.9f, origin)

    @Test fun `semua role mencatat momen HP rendah pada waktu video yang tepat`() {
        for (role in Role.entries) {
            val engine = ReviewEngine(Profile(role))
            engine.onText(hud(200), null, null, 0)
            engine.onText(hud(205), null, null, 5_000)
            engine.onVision(VisionReading(0.9f, 0.5f, mid, emptyList(), emptyList()), 6_000)
            val hit = engine.onVision(VisionReading(0.2f, 0.5f, mid, emptyList(), listOf(MapPoint(0.55f, 0.5f)), 0.7f, 0.8f), 12_000)!!
            assertEquals("Mundur sekarang!", hit.instruction)
            assertEquals(12_000L, hit.tMs)
            assertEquals(212, hit.clock)
            assertEquals(0.7f, hit.confidence)
        }
    }

    @Test fun `tips umum tidak dicatat sebagai momen`() {
        val engine = ReviewEngine(Profile(Role.MID))
        for (t in 0..60 step 5) {
            engine.onText(hud(400 + t), null, null, t * 1000L)
            engine.onVision(VisionReading(0.9f, 0.9f, MapPoint(0.2f, 0.8f), emptyList(), listOf(MapPoint(0.9f, 0.1f))), t * 1000L)
        }
        assertTrue(engine.moments.toString(), engine.moments.none { it.type == AdviceType.FARMING || it.type == AdviceType.ITEM })
    }

    @Test fun `jadwal tidak dicatat, hitung mundur yang terlihat dicatat`() {
        val far = VisionReading(0.9f, 0.9f, MapPoint(0.2f, 0.8f), emptyList(), emptyList())
        fun run(pit: Boolean) = ReviewEngine(Profile(Role.JUNGLER)).apply {
            for (t in 0L..60_000L step 5_000L) {
                val clock = 80 + (t / 1000).toInt()
                onText(hud(clock).copy(pitSeconds = if (pit && clock < 150) 150 - clock else null), null, null, t)
                onVision(far, t)
            }
        }.moments
        assertEquals(emptyList<Moment>(), run(false))
        assertTrue(run(true).any { it.instruction == "Rotasi ke Turtle sekarang" && it.confidence == 0.9f })
    }

    @Test fun `keyakinan tidak menjadi nol saat papan skor dibuka`() {
        val engine = ReviewEngine(Profile(Role.EXP))
        val danger = VisionReading(0.2f, 0.5f, mid, emptyList(), listOf(MapPoint(0.55f, 0.5f)), 0.95f, 0.8f)
        engine.onVision(danger, 0)
        engine.onVision(VisionReading(null, null, null, emptyList(), emptyList(), 0f, 0f), 1_500)
        engine.onText(hud(300), null, null, 1_500)
        assertEquals(0.95f, engine.moments.single().confidence)
    }

    @Test fun `yang tidak terbaca ditandai tidak diketahui, bukan nol`() {
        val none = Detections.ofVision(null, 10)
        assertEquals(5, none.size)
        assertTrue(none.all { it.status == Status.UNKNOWN && it.value == null && it.confidence == 0f && it.tMs == 10L })
        val hidden = Detections.ofVision(VisionReading(0.5f, null, null, emptyList(), emptyList()), 10).associateBy { it.kind }
        assertEquals(Status.DETECTED, hidden.getValue("hp").status)
        assertEquals(Status.UNKNOWN, hidden.getValue("enemies").status)
    }

    @Test fun `gabungan mengutamakan AI dan membuang saran server yang kembar`() {
        val merged = mergeMoments(
            listOf(moment(10_000, Origin.LOCAL)),
            listOf(moment(11_000, Origin.RULE), moment(10_500, Origin.AI), moment(30_000, Origin.RULE)),
        )
        assertEquals(listOf("LOCAL10000", "AI10500", "RULE30000"), merged.map { it.instruction })
        assertEquals("AI10500", momentAt(merged, 12_000)!!.instruction)
        assertNull(momentAt(merged, 9_999))
        assertNull(momentAt(merged, 25_000))
    }

    @Test fun `panel tidak pernah menutupi elemen penting di berbagai ukuran`() {
        for ((w, h) in listOf(1600 to 720, 2400 to 1080, 1080 to 486, 1080 to 608)) {
            val pw = w / 6
            val ph = h / 8
            for (x in 0..w step w / 20) for (y in 0..h step h / 20) {
                val (a, b) = PanelPlacement.place(x, y, pw, ph, w, h)
                assertTrue("$w x $h di $x,$y", a >= 0 && b >= 0 && a + pw <= w && b + ph <= h)
                assertTrue("$w x $h di $x,$y", PanelPlacement.zones(w, h).none { it.overlaps(a, b, a + pw, b + ph) })
            }
        }
    }

    @Test fun `panel yang lebih besar dari video tidak membuat galat`() {
        assertEquals(0 to 0, PanelPlacement.place(50, 50, 500, 500, 100, 100))
    }

    @Test fun `perubahan gambar terukur`() {
        fun flat(gray: Int) = Frame(320, 180, IntArray(320 * 180) { gray shl 16 or (gray shl 8) or gray })
        val change = FrameChange()
        assertEquals(1f, change.update(flat(50)))
        assertEquals(0f, change.update(flat(50)))
        assertEquals(1f, change.update(flat(50).let { Frame(320, 180, IntArray(320 * 180) { 0xFFFFFF }) }) / (205 / 255f), 0.01f)
    }

    @Test fun `alamat tanpa enkripsi hanya untuk jaringan lokal`() {
        assertEquals("wss://coach.contoh.com/ws", ServerAddress.normalize("coach.contoh.com"))
        assertEquals("wss://coach.contoh.com/ws", ServerAddress.normalize(" https://coach.contoh.com/ "))
        assertEquals("ws://192.168.1.5:8787/ws", ServerAddress.normalize("192.168.1.5:8787"))
        assertEquals("ws://10.0.2.2:8787/ws", ServerAddress.normalize("ws://10.0.2.2:8787"))
        for (bad in listOf("", "http://coach.contoh.com", "ws://8.8.8.8", "ftp://x", "ws://172.40.0.1", "a b", "wss://", "ws://10.evil.com"))
            assertNull(bad, ServerAddress.normalize(bad))
    }
}
