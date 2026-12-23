package com.mlcoach.offline

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets

/** Layar tiruan untuk uji otomatis; ukuran dan warna mengikuti tampilan game 1600x720. */
class FakeGame : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        System.setProperty("mlcoach.debug", "1")
        window.attributes.layoutInDisplayCutoutMode = 3
        window.setDecorFitsSystemWindows(false)
        val start = SystemClock.elapsedRealtime()
        setContentView(object : View(this) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            var s = 1f
            fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
                p.style = Paint.Style.FILL; p.color = color
                c.drawRect(x * s, y * s, (x + w) * s, (y + h) * s, p)
            }
            fun text(c: Canvas, t: String, x: Float, y: Float, size: Float, align: Paint.Align = Paint.Align.CENTER, color: Int = Color.WHITE) {
                p.style = Paint.Style.FILL; p.color = color; p.textAlign = align; p.textSize = size * s
                c.drawText(t, x * s, y * s, p)
            }
            fun hero(c: Canvas, x: Float, y: Float, color: Int) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 3 * s; p.color = color
                c.drawCircle((70 + x * 228) * s, y * 228 * s, 12.5f * s, p)
            }
            override fun onDraw(c: Canvas) {
                s = height / 720f
                val w = width / s
                val t = ((SystemClock.elapsedRealtime() - start) / 1000).toInt()
                val clock = 80 + t
                c.drawColor(Color.rgb(40, 70, 50))
                rect(c, 70f, 0f, 228f, 228f, Color.rgb(70, 95, 100))
                val board = t in 90..129
                text(c, "%d:%02d".format(clock / 60, clock % 60), w / 2, 24f, 20f)
                if (board) { board(c, w); postInvalidateDelayed(500); return }
                text(c, "5", w / 2 - 58, 26f, 22f)
                text(c, "3", w / 2 + 58, 26f, 22f)
                listOf("3", "0", "1").forEachIndexed { i, v -> text(c, v, w - 350 + i * 55, 37f, 20f) }
                val low = t in 60..89
                val hp = if (low) 0.22f else 0.95f
                val x = w / 2 - 67
                rect(c, x, 268f, 122f, 12f, Color.rgb(71, 71, 71))
                rect(c, x, 268f, 122f * hp, 12f, Color.rgb(102, 205, 9))
                rect(c, x, 280f, 122f, 6f, Color.rgb(43, 43, 43))
                rect(c, x, 280f, 80f, 6f, Color.rgb(24, 112, 254))
                hero(c, 0.25f, 0.70f, Color.rgb(95, 254, 138))
                hero(c, 0.10f, 0.45f, Color.rgb(94, 208, 254))
                if (low) hero(c, 0.35f, 0.62f, Color.rgb(253, 66, 129))
                if (t >= 130) listOf(0.35f to 0.62f, 0.30f to 0.55f, 0.38f to 0.75f).forEach { hero(c, it.first, it.second, Color.rgb(253, 66, 129)) }
                if (t < 70) text(c, "${70 - t}", 228f, 164f, 17f)
                postInvalidateDelayed(500)
            }
            fun board(c: Canvas, w: Float) {
                rect(c, 0f, 52f, w, 600f, Color.rgb(28, 50, 70))
                fun fx(v: Float) = v / 1600 * w
                rect(c, 0f, 192f, w / 2, 90f, Color.rgb(20, 90, 132))
                text(c, "Equipment", fx(243f), 84f, 20f)
                text(c, "$7.9k", fx(651f), 132f, 20f); text(c, "$5.8k", fx(950f), 132f, 20f)
                val left = listOf("Lancelot" to 1973, "Miya" to 1617, "Zilong" to 1544, "Alucard" to 1482, "Tigreal" to 1293)
                val right = listOf("Vexana", "Zilong", "Hanabi", "Tigreal", "Alucard")
                for (i in 0..4) {
                    val y = 234f + i * 92
                    text(c, left[i].first, fx(317f), y, 17f, Paint.Align.LEFT)
                    text(c, "${left[i].second}", fx(750f), y - 19, 20f)
                    text(c, right[i], fx(1283f), y, 17f, Paint.Align.RIGHT)
                }
            }
        })
        window.insetsController?.hide(WindowInsets.Type.systemBars())
    }
}
