package com.tessytv.android.player

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tessytv.android.ui.AccentCyan
import com.tessytv.android.ui.LiquidBorder
import com.tessytv.android.ui.LiquidDockFill
import com.tessytv.android.ui.TessyTheme
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

class VlcPlayerActivity : ComponentActivity() {
    private lateinit var libVlc: LibVLC
    private lateinit var mediaPlayer: MediaPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val streamUrl = intent.getStringExtra("url") ?: ""
        val streamTitle = intent.getStringExtra("title") ?: "TessyTV"
        val isLive = intent.getBooleanExtra("is_live", false)

        libVlc = LibVLC(
            this,
            arrayListOf(
                "--network-caching=2000",
                "--http-user-agent=VLC/3.0.20",
                "--avcodec-fast"
            )
        )
        mediaPlayer = MediaPlayer(libVlc)

        setContent {
            TessyTheme {
                VlcPlayerScreen(
                    title = streamTitle,
                    url = streamUrl,
                    isLive = isLive,
                    libVlc = libVlc,
                    mediaPlayer = mediaPlayer,
                    onBack = { finish() }
                )
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onStop() {
        super.onStop()
        if (::mediaPlayer.isInitialized && mediaPlayer.isPlaying) {
            mediaPlayer.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::mediaPlayer.isInitialized) {
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
        }
        if (::libVlc.isInitialized) {
            libVlc.release()
        }
    }
}

@Composable
private fun VlcPlayerScreen(
    title: String,
    url: String,
    isLive: Boolean,
    libVlc: LibVLC,
    mediaPlayer: MediaPlayer,
    onBack: () -> Unit
) {
    var showHud by remember { mutableStateOf(true) }
    var hudTrigger by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var currentMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekSliderPos by remember { mutableFloatStateOf(0f) }

    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubDialog by remember { mutableStateOf(false) }
    var scaleIndex by remember { mutableIntStateOf(0) }
    val scaleModes = listOf(
        "Adatta" to MediaPlayer.ScaleType.SURFACE_BEST_FIT,
        "Riempi" to MediaPlayer.ScaleType.SURFACE_FILL,
        "16:9" to MediaPlayer.ScaleType.SURFACE_16_9
    )

    // Auto-hide HUD dopo 3.5 secondi
    LaunchedEffect(showHud, hudTrigger, isSeeking, showAudioDialog, showSubDialog) {
        if (showHud && !isSeeking && !showAudioDialog && !showSubDialog) {
            delay(3500)
            showHud = false
        }
    }

    // Aggiornamento posizione ogni 500ms
    LaunchedEffect(Unit) {
        while (true) {
            isPlaying = mediaPlayer.isPlaying
            val t = mediaPlayer.time
            val d = mediaPlayer.length
            if (t >= 0) currentMs = t
            if (d > 0) durationMs = d
            if (!isSeeking && durationMs > 0) {
                seekSliderPos = (currentMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            }
            delay(500)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                showHud = !showHud
                if (showHud) hudTrigger++
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    mediaPlayer.attachViews(layout, null, false, false)
                    mediaPlayer.videoScale = scaleModes[scaleIndex].second
                    if (url.isNotEmpty()) {
                        val media = Media(libVlc, Uri.parse(url))
                        media.setHWDecoderEnabled(true, false)
                        mediaPlayer.media = media
                        media.release()
                        mediaPlayer.play()
                    }
                }
            }
        )

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                // Barra superiore Liquid Glass
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(LiquidDockFill)
                                .border(1.dp, LiquidBorder, CircleShape)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Chiudi", tint = Color.White)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = title,
                            color = AccentCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(22.dp))
                                .background(LiquidDockFill)
                                .border(1.dp, LiquidBorder, RoundedCornerShape(22.dp))
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HudPillButton("Audio", Icons.Default.List) {
                            hudTrigger++
                            showAudioDialog = true
                        }
                        if (!isLive) {
                            HudPillButton("Sub", Icons.Default.Info) {
                                hudTrigger++
                                showSubDialog = true
                            }
                        }
                        HudPillButton(scaleModes[scaleIndex].first, Icons.Default.Refresh) {
                            hudTrigger++
                            scaleIndex = (scaleIndex + 1) % scaleModes.size
                            mediaPlayer.videoScale = scaleModes[scaleIndex].second
                        }
                    }
                }

                // Controlli inferiori Liquid Glass
                if (!isLive) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 620.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(26.dp))
                            .background(LiquidDockFill)
                            .border(1.dp, LiquidBorder, RoundedCornerShape(26.dp))
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(formatMs(currentMs), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Slider(
                                value = seekSliderPos,
                                onValueChange = {
                                    isSeeking = true
                                    seekSliderPos = it
                                    hudTrigger++
                                },
                                onValueChangeFinished = {
                                    if (durationMs > 0) {
                                        mediaPlayer.time = (seekSliderPos * durationMs).toLong()
                                    }
                                    isSeeking = false
                                    hudTrigger++
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = AccentCyan,
                                    inactiveTrackColor = Color(0x55FFFFFF)
                                ),
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            )
                            Text(formatMs(durationMs), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    hudTrigger++
                                    mediaPlayer.time = (mediaPlayer.time - 15000L).coerceAtLeast(0L)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x22FFFFFF))
                                    .border(1.dp, LiquidBorder, CircleShape)
                            ) {
                                Text("-15", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }

                            IconButton(
                                onClick = {
                                    hudTrigger++
                                    if (mediaPlayer.isPlaying) mediaPlayer.pause() else mediaPlayer.play()
                                    isPlaying = !isPlaying
                                },
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(AccentCyan)
                            ) {
                                if (isPlaying) {
                                    Text("⏸", color = Color(0xFF06101C), fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Play",
                                        tint = Color(0xFF06101C),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    hudTrigger++
                                    mediaPlayer.time = mediaPlayer.time + 15000L
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x22FFFFFF))
                                    .border(1.dp, LiquidBorder, CircleShape)
                            ) {
                                Text("+15", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }

        if (showAudioDialog) {
            val tracks = mediaPlayer.audioTracks?.toList().orEmpty()
            TrackPickerDialog(
                title = "Traccia Audio",
                tracks = tracks.map { it.id to (it.name ?: "Traccia ${it.id}") },
                selectedId = mediaPlayer.audioTrack,
                onSelect = { id ->
                    mediaPlayer.audioTrack = id
                    showAudioDialog = false
                },
                onDismiss = { showAudioDialog = false }
            )
        }

        if (showSubDialog) {
            val tracks = mediaPlayer.spuTracks?.toList().orEmpty()
            TrackPickerDialog(
                title = "Sottotitoli",
                tracks = tracks.map { it.id to (it.name ?: "Sub ${it.id}") },
                selectedId = mediaPlayer.spuTrack,
                onSelect = { id ->
                    mediaPlayer.spuTrack = id
                    showSubDialog = false
                },
                onDismiss = { showSubDialog = false }
            )
        }
    }
}

@Composable
private fun HudPillButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(LiquidDockFill)
            .border(1.dp, LiquidBorder, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = text, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TrackPickerDialog(
    title: String,
    tracks: List<Pair<Int, String>>,
    selectedId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141B2D),
        title = { Text(title, color = AccentCyan, fontWeight = FontWeight.Bold) },
        text = {
            if (tracks.isEmpty()) {
                Text("Nessuna traccia disponibile.", color = Color.White)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tracks.forEach { (id, name) ->
                        val active = id == selectedId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0x3338BDF8) else Color(0x14FFFFFF))
                                .clickable { onSelect(id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = name,
                                color = if (active) AccentCyan else Color.White,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Chiudi", color = AccentCyan) }
        }
    )
}

private fun formatMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

