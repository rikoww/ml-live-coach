package com.mlcoach.offline.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlcoach.offline.CoachUiState
import com.mlcoach.offline.coach.DATA_DATE
import com.mlcoach.offline.coach.Damage
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.Role
import com.mlcoach.offline.coach.Strategy
import com.mlcoach.offline.coach.Threat

@Composable
fun HomeScreen(
    state: CoachUiState,
    overlayAllowed: Boolean,
    onAllowOverlay: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onMinimize: () -> Unit,
    onOpenGame: () -> Unit,
    onInterval: (Int) -> Unit,
    onProfile: (Profile) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CoachColors.Black)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("AI COACH", color = CoachColors.GoldBright, fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text("Pelatih Mobile Legends, semua diproses di HP ini", color = CoachColors.Muted, fontSize = 16.sp)
        }

        AdviceCard(state)

        if (!overlayAllowed) {
            Card {
                Text("Izinkan panel melayang", color = CoachColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Aktifkan \"Tampilkan di atas aplikasi lain\" untuk AI Coach ML. Jika pilihannya " +
                        "abu-abu, buka Info aplikasi, menu titik tiga, lalu \"Izinkan setelan terbatas\".",
                    color = CoachColors.Muted,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(12.dp))
                SecondaryButton("BUKA PENGATURAN", Modifier.fillMaxWidth(), true, onAllowOverlay)
            }
        }

        if (state.running) {
            PrimaryButton("BUKA MOBILE LEGENDS", Modifier.fillMaxWidth(), true, onOpenGame)
        } else {
            PrimaryButton("START", Modifier.fillMaxWidth(), overlayAllowed, onStart)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("STOP", Modifier.weight(1f), state.running, onStop)
            SecondaryButton("MINIMIZE", Modifier.weight(1f), state.running, onMinimize)
        }

        state.report?.let { ReportCard(it) }

        StrategyCards(state.profile, onProfile)

        Card {
            Text("Ambil screenshot setiap", color = CoachColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(3, 4, 5).forEach { seconds ->
                    val label = "$seconds detik"
                    if (seconds == state.intervalSeconds) {
                        PrimaryButton(label, Modifier.weight(1f), true, {}, 16)
                    } else {
                        SecondaryButton(label, Modifier.weight(1f), true, { onInterval(seconds) }, 16)
                    }
                }
            }
        }

        Card {
            Text("Yang terdeteksi", color = CoachColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(state.detected ?: "Belum ada pembacaan minimap dan HP.", color = CoachColors.Muted, fontSize = 15.sp)
            Text(
                state.roster ?: "Buka papan skor saat match supaya hero, item counter, dan gold tim terbaca.",
                color = CoachColors.Text,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text("Teks terbaca terakhir", color = CoachColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                if (state.framesAnalyzed == 0) {
                    "Belum ada. Setelah bermain, kembali ke sini untuk melihat apa saja yang terbaca dari layar game."
                } else {
                    "${state.framesAnalyzed} screenshot dianalisis, terakhir ${state.lastDurationMs} ms"
                },
                color = CoachColors.Muted,
                fontSize = 15.sp,
            )
            if (state.lastTexts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(state.lastTexts.joinToString("\n"), color = CoachColors.Text, fontSize = 15.sp)
            }
        }

        Text(
            "Batasan: skill, cooldown, item musuh, dan musuh di luar pandangan tidak bisa dibaca. " +
                "Aplikasi hanya membaca layar. Tidak ada auto-click, tidak mengendalikan hero, " +
                "tidak menyentuh memori atau file game, dan tidak punya izin internet.",
            color = CoachColors.Muted,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun ReportCard(report: MatchReport) {
    Card {
        CardTitle("Evaluasi match terakhir")
        Text(
            report.score?.let { "$it / 100" } ?: "Data belum cukup untuk nilai",
            color = CoachColors.GoldBright,
            fontSize = if (report.score != null) 34.sp else 20.sp,
            fontWeight = FontWeight.Black,
        )
        Spacer(Modifier.height(8.dp))
        report.lines.forEach { NameAndReason(it.substringBefore(":"), it.substringAfter(": ")) }
        Spacer(Modifier.height(6.dp))
        CardTitle("Latihan berikutnya")
        report.training.forEach { Text(it, color = CoachColors.Text, fontSize = 15.sp) }
    }
}

@Composable
private fun StrategyCards(profile: Profile, onProfile: (Profile) -> Unit) {
    Card {
        CardTitle("Role kamu")
        Choices(Role.entries, { it.label }, { it == profile.role }) { role ->
            val damage = when (role) {
                Role.MID -> Damage.MAGIC
                Role.ROAM -> Damage.TANK
                else -> Damage.PHYSICAL
            }
            onProfile(profile.copy(role = role, damage = damage))
        }
        Spacer(Modifier.height(14.dp))
        CardTitle("Jenis build")
        Choices(Damage.entries, { it.label }, { it == profile.damage }) { onProfile(profile.copy(damage = it)) }
    }
    val role = profile.role ?: return
    Card {
        CardTitle("Saran hero ${role.label}")
        Strategy.heroes(role).forEach { NameAndReason(it.name, it.reason) }
        Text("Data $DATA_DATE. Meta bisa berubah.", color = CoachColors.Muted, fontSize = 14.sp)
    }
    Card {
        CardTitle("Tim musuh punya apa?")
        Choices(Threat.entries, { it.label }, { it in profile.threats }) { threat ->
            val threats = if (threat in profile.threats) profile.threats - threat else profile.threats + threat
            onProfile(profile.copy(threats = threats))
        }
        val counters = Strategy.counterItems(profile)
        if (counters.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            CardTitle("Item counter")
            counters.forEach { NameAndReason(it.name, it.reason) }
        }
        Spacer(Modifier.height(14.dp))
        CardTitle("Item inti")
        Strategy.coreItems(role, profile.damage).forEach { NameAndReason(it.name, it.reason) }
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(text, color = CoachColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun NameAndReason(name: String, reason: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(name, color = CoachColors.GoldBright, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(reason, color = CoachColors.Muted, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<T>, label: (T) -> String, selected: (T) -> Boolean, onPick: (T) -> Unit) {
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
private fun AdviceCard(state: CoachUiState) {
    Card {
        Text(
            if (state.running) "AKTIF: ${state.advice.type.label}" else "TIDAK AKTIF",
            color = if (state.running) state.advice.type.color else CoachColors.Muted,
            fontSize = 16.sp,
            fontWeight = FontWeight.Black,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            state.advice.headline,
            color = CoachColors.Text,
            fontSize = 30.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(state.message ?: state.advice.reason, color = CoachColors.Muted, fontSize = 17.sp)
        val details = listOfNotNull(
            state.clock?.let { "Waktu $it" },
            state.score?.let { "Skor $it" },
            state.nextObjective,
        )
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(details.joinToString("   "), color = CoachColors.GoldBright, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val shape = CutCornerShape(topStart = 16.dp, bottomEnd = 16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(CoachColors.Panel, shape)
            .border(1.dp, CoachColors.Line, shape)
            .padding(18.dp),
        content = content,
    )
}

@Composable
private fun PrimaryButton(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit, size: Int = 22) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (size > 18) 64.dp else 48.dp),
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
private fun SecondaryButton(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit, size: Int = 18) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (size > 16) 56.dp else 48.dp),
        enabled = enabled,
        shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
        border = BorderStroke(1.5.dp, if (enabled) CoachColors.Gold else CoachColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = CoachColors.GoldBright,
            disabledContentColor = CoachColors.Muted,
        ),
    ) {
        Text(label, fontSize = size.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
