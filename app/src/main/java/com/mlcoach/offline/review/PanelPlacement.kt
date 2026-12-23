package com.mlcoach.offline.review

import kotlin.math.abs

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun overlaps(l: Int, t: Int, r: Int, b: Int) = l < right && r > left && t < bottom && b > top
}

/** Menjaga panel tidak menutupi minimap, jam, skor, bar HP, joystick, atau tombol skill di rekaman. */
object PanelPlacement {

    /** Ukuran dihitung dari tampilan game setinggi 720. */
    fun zones(width: Int, height: Int): List<Box> {
        fun px(value: Int) = value * height / 720
        return listOf(
            Box(0, 0, px(318), px(240)),
            Box(width / 2 - px(105), 0, width / 2 + px(85), px(42)),
            Box(width - px(400), 0, width - px(215), px(48)),
            Box(width / 2 - px(130), px(225), width / 2 + px(100), px(300)),
            Box(px(60), px(430), px(360), height),
            Box(width - px(430), px(330), width, height),
        )
    }

    /** Posisi bebas terdekat dari ([x], [y]). Bila tidak ada, posisi semula yang sudah dibatasi ke tepi. */
    fun place(x: Int, y: Int, panelWidth: Int, panelHeight: Int, width: Int, height: Int): Pair<Int, Int> {
        val maxX = (width - panelWidth).coerceAtLeast(0)
        val maxY = (height - panelHeight).coerceAtLeast(0)
        val cx = x.coerceIn(0, maxX)
        val cy = y.coerceIn(0, maxY)
        val zones = zones(width, height)
        fun free(a: Int, b: Int) = a in 0..maxX && b in 0..maxY && zones.none { it.overlaps(a, b, a + panelWidth, b + panelHeight) }
        if (free(cx, cy)) return cx to cy
        val xs = listOf(cx, 0, maxX) + zones.flatMap { listOf(it.left - panelWidth, it.right) }
        val ys = listOf(cy, 0, maxY) + zones.flatMap { listOf(it.top - panelHeight, it.bottom) }
        return xs.flatMap { a -> ys.map { b -> a to b } }
            .filter { (a, b) -> free(a, b) }
            .minByOrNull { (a, b) -> abs(a - cx) + abs(b - cy) } ?: (cx to cy)
    }
}
