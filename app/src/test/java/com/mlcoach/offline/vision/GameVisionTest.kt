package com.mlcoach.offline.vision

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GameVisionTest {

    private fun frame(vararg rings: Triple<Float, Float, Int>): Frame {
        val w = 1600
        val h = 720
        val px = IntArray(w * h) { 0xFF284632.toInt() }
        for ((mx, my, color) in rings) {
            val cx = 70 + mx * 228
            val cy = my * 228
            for (y in 0 until 240) for (x in 40 until 330) {
                if (hypot(x - cx, y - cy) in 11f..14f) px[y * w + x] = color
            }
        }
        return Frame(w, h, px)
    }

    private val self = 0xFF5FFE8A.toInt()
    private val ally = 0xFF5ED0FE.toInt()
    private val enemy = 0xFFFD4281.toInt()

    @Test fun `ikon berdempetan tidak menambah musuh`() {
        val r = GameVision.read(
            frame(
                Triple(0.25f, 0.70f, self), Triple(0.10f, 0.45f, ally),
                Triple(0.35f, 0.62f, enemy), Triple(0.30f, 0.55f, enemy), Triple(0.38f, 0.75f, enemy),
            ),
        )!!
        assertNotNull(r.self)
        assertEquals(1, r.allies.size)
        assertEquals(3, r.enemies.size)
    }

    @Test fun `minimap kosong tidak menghasilkan hero`() {
        val r = GameVision.read(frame())!!
        assertEquals(null, r.self)
        assertEquals(0, r.allies.size + r.enemies.size)
        assertEquals(null, r.hp)
    }
}
