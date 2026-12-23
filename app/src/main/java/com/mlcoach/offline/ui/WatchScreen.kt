package com.mlcoach.offline.ui

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mlcoach.offline.coach.formatClock
import com.mlcoach.offline.review.Moment
import com.mlcoach.offline.review.Origin
import com.mlcoach.offline.review.PanelPlacement
import com.mlcoach.offline.review.Review
import com.mlcoach.offline.review.ReviewRunner
import com.mlcoach.offline.review.Settings
import com.mlcoach.offline.review.momentAt
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Memutar rekaman dengan panel coach di atasnya dan riwayat instruksi di bawah. */
@Composable
fun WatchScreen(video: Uri, review: Review, settings: Settings, onSettings: (Settings) -> Unit, onClose: () -> Unit) {
    var player by remember { mutableStateOf<VideoView?>(null) }
    var position by rememberSaveable { mutableLongStateOf(0L) }
    var ratio by rememberSaveable { mutableFloatStateOf(16f / 9f) }
    var failed by remember { mutableStateOf(false) }
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

    BackHandler(onBack = onClose)
    LaunchedEffect(player) {
        val view = player ?: return@LaunchedEffect
        while (true) {
            if (view.isPlaying) position = view.currentPosition.toLong()
            delay(250)
        }
    }

    Column(Modifier.fillMaxSize().background(CoachColors.Black).safeDrawingPadding()) {
        BoxWithConstraints(
            (if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth()),
            contentAlignment = Alignment.Center,
        ) {
            // Di layar mendatar tinggi yang membatasi, jadi kotak video selalu sama persis dengan gambarnya.
            val byHeight = wide && maxWidth / maxHeight > ratio
            Box((if (byHeight) Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true) else Modifier.fillMaxWidth().aspectRatio(ratio))) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        VideoView(context).apply {
                            setMediaController(MediaController(context).also { it.setAnchorView(this) })
                            setOnErrorListener { _, _, _ -> failed = true; true }
                            setOnPreparedListener { media: MediaPlayer ->
                                if (media.videoHeight > 0) ratio = media.videoWidth / media.videoHeight.toFloat()
                                seekTo(position.toInt())
                                start()
                            }
                            setVideoURI(video)
                            player = this
                        }
                    },
                    onRelease = { it.stopPlayback() },
                )
                if (failed) {
                    Text(
                        "Rekaman tidak ditemukan atau sudah dihapus.", Modifier.align(Alignment.Center).padding(16.dp),
                        color = CoachColors.Text, fontSize = 16.sp,
                    )
                } else {
                    CoachPanel(momentAt(review.moments, position), settings, onSettings)
                }
            }
        }
        if (!wide) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("KEMBALI", Modifier.weight(1f), true, onClose, 15)
                SecondaryButton(if (settings.mini) "PANEL NORMAL" else "PANEL MINI", Modifier.weight(1f), true, {
                    onSettings(settings.copy(mini = !settings.mini))
                }, 15)
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(review.moments) { moment ->
                    MomentRow(moment) {
                        // Mulai tiga detik lebih awal supaya penyebabnya ikut terlihat.
                        val start = (moment.tMs - 3_000).coerceAtLeast(0)
                        position = start
                        player?.apply { seekTo(start.toInt()); start() }
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentRow(moment: Moment, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(ReviewRunner.time(moment.tMs), color = CoachColors.Muted, fontSize = 16.sp)
        Column {
            Text(moment.instruction, color = moment.type.color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(moment.reason, color = CoachColors.Text, fontSize = 15.sp)
            Text("${moment.origin.label}, keyakinan ${(moment.confidence * 100).roundToInt()}%", color = CoachColors.Muted, fontSize = 14.sp)
        }
    }
}

/** Panel kecil yang bisa digeser. Setelah dilepas, panel menjauh dari minimap, bar HP, dan tombol skill. */
@Composable
private fun CoachPanel(moment: Moment?, settings: Settings, onSettings: (Settings) -> Unit) {
    val density = LocalDensity.current
    var area by remember { mutableStateOf(IntSize.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var drag by remember { mutableStateOf<IntOffset?>(null) }
    val current by rememberUpdatedState(settings)
    val save by rememberUpdatedState(onSettings)

    Box(Modifier.fillMaxSize().onSizeChanged { area = it }) {
        fun spot(x: Int, y: Int) = PanelPlacement.place(x, y, size.width, size.height, area.width, area.height)
        val shown = drag ?: spot((settings.panelX * area.width).roundToInt(), (settings.panelY * area.height).roundToInt())
            .let { (x, y) -> IntOffset(x, y) }
        val shape = CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
        Column(
            Modifier
                .offset { shown }
                .onSizeChanged { size = it }
                .widthIn(max = minOf(if (settings.mini) 150.dp else 190.dp, with(density) { area.width.toDp() } * 0.44f))
                .background(CoachColors.Black.copy(alpha = 0.55f), shape)
                .border(0.75.dp, CoachColors.Gold.copy(alpha = 0.6f), shape)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            val at = drag ?: spot((current.panelX * area.width).roundToInt(), (current.panelY * area.height).roundToInt())
                                .let { (x, y) -> IntOffset(x, y) }
                            drag = at
                        },
                        onDragEnd = {
                            drag?.let { at ->
                                val (x, y) = spot(at.x, at.y)
                                save(current.copy(panelX = x / area.width.toFloat(), panelY = y / area.height.toFloat()))
                            }
                            drag = null
                        },
                        onDragCancel = { drag = null },
                    ) { change, amount ->
                        change.consume()
                        drag = drag?.let {
                            IntOffset(
                                (it.x + amount.x.roundToInt()).coerceIn(0, (area.width - size.width).coerceAtLeast(0)),
                                (it.y + amount.y.roundToInt()).coerceIn(0, (area.height - size.height).coerceAtLeast(0)),
                            )
                        }
                    }
                }
                .clickable { save(current.copy(mini = !current.mini)) }
                .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
            val text = settings.textSize
            val info = (text - 2).coerceAtLeast(10)
            if (!settings.mini) {
                Text(moment?.type?.label ?: "COACH", color = moment?.type?.color ?: CoachColors.Muted, fontSize = (text + 1).sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                moment?.instruction ?: "Tidak ada catatan",
                color = if (moment != null) CoachColors.GoldBright else CoachColors.Muted, fontSize = text.sp, lineHeight = (text + 3).sp,
            )
            if (!settings.mini && moment != null) {
                Text(moment.reason, color = CoachColors.Text, fontSize = info.sp, lineHeight = (info + 3).sp)
                val clock = moment.clock?.let { "${formatClock(it)}  " }.orEmpty()
                val by = if (moment.origin == Origin.AI) "AI " else ""
                Text("$clock$by${(moment.confidence * 100).roundToInt()}%", color = CoachColors.Muted, fontSize = info.sp)
            }
        }
    }
}
