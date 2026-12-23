package com.mlcoach.offline.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    val shape = CutCornerShape(topStart = 16.dp, bottomEnd = 16.dp)
    Column(
        Modifier.fillMaxWidth().background(CoachColors.Panel, shape).border(1.dp, CoachColors.Line, shape).padding(18.dp),
        content = content,
    )
}

@Composable
internal fun CardTitle(text: String) {
    Text(text, color = CoachColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
}

@Composable
internal fun NameAndReason(name: String, reason: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(name, color = CoachColors.GoldBright, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(reason, color = CoachColors.Muted, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(options: List<T>, label: (T) -> String, selected: (T) -> Boolean, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            if (selected(option)) {
                PrimaryButton(label(option), Modifier, true, { onPick(option) }, 15)
            } else {
                SecondaryButton(label(option), Modifier, true, { onPick(option) }, 15)
            }
        }
    }
}

@Composable
internal fun PrimaryButton(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit, size: Int = 20) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (size > 18) 60.dp else 48.dp),
        enabled = enabled,
        shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = CoachColors.Gold,
            contentColor = CoachColors.Black,
            disabledContainerColor = CoachColors.Line,
            disabledContentColor = CoachColors.Muted,
        ),
    ) {
        Text(label, fontSize = size.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
internal fun SecondaryButton(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit, size: Int = 18) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (size > 16) 56.dp else 48.dp),
        enabled = enabled,
        shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
        border = BorderStroke(1.5.dp, if (enabled) CoachColors.Gold else CoachColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoachColors.GoldBright, disabledContentColor = CoachColors.Muted),
    ) {
        Text(label, fontSize = size.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
