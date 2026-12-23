package com.mlcoach.offline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mlcoach.offline.CoachStore
import com.mlcoach.offline.CoachUiState
import com.mlcoach.offline.coach.AdviceType
import kotlinx.coroutines.flow.update

/** Isi panel melayang: bentuk penuh, atau label kecil saat diperkecil. */
@Composable
fun FloatingCoach(onStop: () -> Unit) {
    val state by CoachStore.state.collectAsStateWithLifecycle()
    fun setMinimized(value: Boolean) = CoachStore.state.update { it.copy(minimized = value) }

    CoachTheme {
        if (state.minimized) {
            MiniPanel(state, onExpand = { setMinimized(false) })
        } else {
            FullPanel(state, onMinimize = { setMinimized(true) }, onStop = onStop)
        }
    }
}

@Composable
private fun MiniPanel(state: CoachUiState, onExpand: () -> Unit) {
    val shape = CutCornerShape(8.dp)
    Box(
        Modifier
            .clip(shape)
            .background(CoachColors.Black.copy(alpha = 0.85f))
            .border(1.5.dp, state.advice.type.color, shape)
            .clickable(onClickLabel = "Perbesar panel", onClick = onExpand)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        // Saat diperkecil, kalimat hanya muncul bila ada yang penting.
        val calm = state.advice.type in listOf(AdviceType.WAITING, AdviceType.FARMING, AdviceType.ITEM)
        Text(
            if (calm) state.advice.type.label else state.advice.headline,
            color = state.advice.type.color,
            fontSize = if (calm) 14.sp else 18.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun FullPanel(state: CoachUiState, onMinimize: () -> Unit, onStop: () -> Unit) {
    val shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)
    val accent = state.advice.type.color
    Column(
        Modifier
            .width(236.dp)
            .clip(shape)
            .background(CoachColors.Black.copy(alpha = 0.85f))
            .border(1.5.dp, CoachColors.Gold, shape)
            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.advice.type.label,
                Modifier.weight(1f),
                color = accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
            )
            PanelButton("MINIMIZE", CoachColors.Gold, onMinimize)
            Spacer(Modifier.width(4.dp))
            PanelButton("STOP", CoachColors.Text, onStop)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            state.advice.headline,
            color = CoachColors.Text,
            fontSize = 20.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(state.message ?: state.advice.reason, color = CoachColors.Muted, fontSize = 13.sp, lineHeight = 16.sp)
        if (state.clock != null) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.clock, color = CoachColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                state.nextObjective?.let {
                    Text(it, color = CoachColors.GoldBright, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        Modifier
            .clip(CutCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
    )
}
