package com.mlcoach.offline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlcoach.offline.UiState
import com.mlcoach.offline.coach.Damage
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Role
import com.mlcoach.offline.review.Settings

@Composable
fun HomeScreen(
    state: UiState,
    onPick: () -> Unit,
    onCancel: () -> Unit,
    onWatch: () -> Unit,
    onSettings: (Settings) -> Unit,
) {
    val settings = state.settings
    Column(
        Modifier.fillMaxSize().background(CoachColors.Black).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("ML COACH", color = CoachColors.GoldBright, fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text("Tinjau rekaman match kamu setelah bermain", color = CoachColors.Muted, fontSize = 16.sp)
        }

        val progress = state.progress
        if (progress != null) {
            Card {
                CardTitle(progress.label)
                LinearProgressIndicator(
                    progress = { progress.done }, modifier = Modifier.fillMaxWidth(), color = CoachColors.Gold, trackColor = CoachColors.Line,
                )
                Spacer(Modifier.height(8.dp))
                Text("${progress.connection.label}. Biarkan aplikasi tetap terbuka.", color = CoachColors.Muted, fontSize = 15.sp)
                Spacer(Modifier.height(12.dp))
                SecondaryButton("BATALKAN", Modifier.fillMaxWidth(), true, onCancel)
            }
        } else {
            PrimaryButton("PILIH REKAMAN", Modifier.fillMaxWidth(), true, onPick)
        }
        state.message?.let { Text(it, color = CoachColors.Text, fontSize = 17.sp) }

        state.review?.let { review ->
            Card {
                CardTitle("Hasil tinjauan")
                Text(
                    if (review.moments.isEmpty()) "Tidak ada momen penting yang terbaca." else "${review.moments.size} momen ditandai di rekaman.",
                    color = CoachColors.Muted, fontSize = 16.sp,
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton("TONTON DENGAN COACH", Modifier.fillMaxWidth(), true, onWatch, 17)
                val details = listOfNotNull(review.roster, review.summary).joinToString("\n")
                if (details.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(details, color = CoachColors.Text, fontSize = 15.sp)
                }
            }
            review.report?.let { ReportCard(it) }
        }

        Card {
            CardTitle("Role kamu")
            Choices(Role.entries, { it.label }, { it == settings.role }) { role ->
                val damage = when (role) {
                    Role.MID -> Damage.MAGIC
                    Role.ROAM -> Damage.TANK
                    else -> Damage.PHYSICAL
                }
                onSettings(settings.copy(role = role, damage = damage))
            }
        }

        Card {
            CardTitle("Ukuran teks panel")
            Choices(Settings.TEXT_SIZES, { "${it}sp" }, { it == settings.textSize }) { onSettings(settings.copy(textSize = it)) }
            Spacer(Modifier.height(12.dp))
            Text("Contoh: Mundur dulu", color = CoachColors.GoldBright, fontSize = settings.textSize.sp)
            Spacer(Modifier.height(16.dp))
            CardTitle("Baca teks setiap")
            Choices(listOf(3, 5, 8), { "$it detik" }, { it == settings.interval }) { onSettings(settings.copy(interval = it)) }
        }

        Card {
            CardTitle("Server AI (opsional)")
            Text("Kosongkan untuk analisis di HP saja.", color = CoachColors.Muted, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = settings.server, onValueChange = { onSettings(settings.copy(server = it)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Alamat server") },
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = settings.token, onValueChange = { onSettings(settings.copy(token = it.trim())) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Token server") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Bila server diisi, gambar momen penting dikirim ke server itu lalu ke OpenAI. Nama pemain dan chat di gambar ikut terkirim.",
                color = CoachColors.Muted, fontSize = 14.sp,
            )
        }

        Text(
            "Skill, cooldown, item musuh, dan musuh yang tidak tampak di minimap tidak bisa dibaca dari rekaman. " +
                "Aplikasi ini hanya membuka file video dan tidak berjalan saat kamu bermain.",
            color = CoachColors.Muted, fontSize = 14.sp,
        )
    }
}

@Composable
private fun ReportCard(report: MatchReport) {
    Card {
        CardTitle("Evaluasi match")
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
