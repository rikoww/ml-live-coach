package com.mlcoach.offline.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.mlcoach.offline.coach.AdviceType

object CoachColors {
    val Black = Color(0xFF08080A)
    val Panel = Color(0xFF131216)
    val Line = Color(0xFF3A3118)
    val Gold = Color(0xFFE0B23C)
    val GoldBright = Color(0xFFFFD76A)
    val Text = Color(0xFFF5F0E1)
    val Muted = Color(0xFFB5AD98)
}

/** Warna per jenis saran, supaya bisa dibedakan sekilas tanpa membaca. */
val AdviceType.color: Color
    get() = when (this) {
        AdviceType.WAITING -> CoachColors.Muted
        AdviceType.FARMING -> Color(0xFF6FD98A)
        AdviceType.WAR -> Color(0xFFFF9A3D)
        AdviceType.RETREAT -> Color(0xFFFF5F57)
        AdviceType.OBJECTIVE -> CoachColors.GoldBright
        AdviceType.DEFEND -> Color(0xFF6DB7FF)
        AdviceType.ITEM -> Color(0xFFC79BFF)
    }

@Composable
fun CoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = CoachColors.Gold,
            onPrimary = CoachColors.Black,
            background = CoachColors.Black,
            onBackground = CoachColors.Text,
            surface = CoachColors.Panel,
            onSurface = CoachColors.Text,
        ),
        content = content,
    )
}
