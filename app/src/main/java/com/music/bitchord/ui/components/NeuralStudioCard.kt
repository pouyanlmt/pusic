package com.music.bitchord.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.music.bitchord.R
import com.music.bitchord.data.ai.NeuralMusicConcierge
import com.music.bitchord.data.ai.SonicDnaReport
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.telegram.TelegramBotService
import com.music.bitchord.data.telegram.TelegramInteractiveBot
import com.music.bitchord.data.telegram.TelegramPlayerBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.sin

private val NeuralSky = Color(0xFF2AABEE)
private val NeuralViolet = Color(0xFF8B5CF6)
private val NeuralEmerald = Color(0xFF26A17B)

sealed interface SonicDnaUiState {
    data object Idle : SonicDnaUiState
    data class Loading(val videoId: String) : SonicDnaUiState
    data class Ready(val report: SonicDnaReport) : SonicDnaUiState
    data class Error(val message: String) : SonicDnaUiState
}

class NeuralStudioViewModel : ViewModel() {
    private val _dnaState = MutableStateFlow<SonicDnaUiState>(SonicDnaUiState.Idle)
    val dnaState: StateFlow<SonicDnaUiState> = _dnaState.asStateFlow()

    private val _djBusy = MutableStateFlow(false)
    val djBusy: StateFlow<Boolean> = _djBusy.asStateFlow()

    fun syncForSong(song: Song?) {
        if (song == null) {
            _dnaState.value = SonicDnaUiState.Idle
            return
        }
        val cached = NeuralMusicConcierge.getCachedSonicDna(song.videoId)
        if (cached != null) {
            _dnaState.value = SonicDnaUiState.Ready(cached)
        } else if ((_dnaState.value as? SonicDnaUiState.Ready)?.report?.song?.videoId != song.videoId) {
            _dnaState.value = SonicDnaUiState.Idle
        }
    }

    fun analyze(song: Song) {
        _dnaState.value = SonicDnaUiState.Loading(song.videoId)
        viewModelScope.launch {
            NeuralMusicConcierge.analyzeSonicDna(song).fold(
                onSuccess = { report ->
                    _dnaState.value = SonicDnaUiState.Ready(report)
                },
                onFailure = { err ->
                    _dnaState.value = SonicDnaUiState.Error(
                        err.localizedMessage ?: "Could not decode Sonic DNA.",
                    )
                },
            )
        }
    }

    fun launchAutoDj(
        context: android.content.Context,
        seedSong: Song?,
        onResult: (Result<String>) -> Unit,
    ) {
        if (_djBusy.value) return
        _djBusy.value = true
        viewModelScope.launch {
            val res = TelegramInteractiveBot.launchSmartDjFromApp(
                context = context,
                seedSong = seedSong,
                beamToTelegram = true,
            )
            _djBusy.value = false
            onResult(res.map { it.title })
        }
    }
}

@Composable
fun NeuralStudioCard(
    currentSong: Song?,
    isPlaying: Boolean,
    isTelegramLinked: Boolean,
    modifier: Modifier = Modifier,
    studioViewModel: NeuralStudioViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dnaState by studioViewModel.dnaState.collectAsStateWithLifecycle()
    val djBusy by studioViewModel.djBusy.collectAsStateWithLifecycle()

    LaunchedEffect(currentSong?.videoId) {
        studioViewModel.syncForSong(currentSong)
    }

    val surfaceBase = MaterialTheme.colorScheme.surfaceVariant
    val primaryText = MaterialTheme.colorScheme.onSurface
    val secondaryText = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, NeuralViolet.copy(alpha = 0.28f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("neural_studio_card")
            .clip(RoundedCornerShape(22.dp))
            .drawBehind {
                drawRect(color = surfaceBase)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeuralViolet.copy(alpha = 0.20f),
                            NeuralSky.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.10f),
                        radius = size.width * 0.95f,
                    ),
                )
            },
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(NeuralViolet.copy(alpha = 0.26f), NeuralSky.copy(alpha = 0.24f)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = NeuralSky,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.neural_studio_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = primaryText,
                    )
                    Text(
                        text = stringResource(R.string.neural_studio_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryText,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeuralEmerald.copy(alpha = 0.16f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = NeuralEmerald,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.neural_voice_ready_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = NeuralEmerald,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Animated live spectrum visualizer + current track deck
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    LiveSpectrumBar(isPlaying = isPlaying && currentSong != null)
                    Spacer(Modifier.height(10.dp))

                    if (currentSong != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentSong.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentSong.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            IconButton(
                                onClick = { scope.launch { TelegramPlayerBridge.skipPrevious(context) } },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    tint = primaryText,
                                )
                            }
                            IconButton(
                                onClick = { scope.launch { TelegramPlayerBridge.togglePlayPause(context) } },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(NeuralSky.copy(alpha = 0.18f)),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = NeuralSky,
                                )
                            }
                            IconButton(
                                onClick = { scope.launch { TelegramPlayerBridge.skipNext(context) } },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    tint = primaryText,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.neural_no_track_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryText,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Primary high-tech actions: Sonic DNA & Smart Auto-DJ
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val isAnalyzing = dnaState is SonicDnaUiState.Loading
                OutlinedButton(
                    onClick = {
                        currentSong?.let { studioViewModel.analyze(it) }
                    },
                    enabled = currentSong != null && !isAnalyzing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("decode_sonic_dna_button"),
                ) {
                    if (isAnalyzing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = NeuralViolet,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.neural_decoding_dna),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = NeuralViolet,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.neural_decode_dna),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Button(
                    onClick = {
                        studioViewModel.launchAutoDj(context, currentSong) { res ->
                            res.fold(
                                onSuccess = { title ->
                                    Toast.makeText(
                                        context,
                                        "Auto-DJ active: $title",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onFailure = { err ->
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Could not start Auto-DJ",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                    },
                    enabled = !djBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeuralViolet),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("launch_smart_auto_dj_button"),
                ) {
                    if (djBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.neural_mixing_dj),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.neural_launch_dj),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (isTelegramLinked && currentSong != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        TelegramInteractiveBot.pushNowPlayingCardToUser(context, currentSong)
                        Toast.makeText(context, "Track card beamed to Telegram!", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("beam_track_card_telegram_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Send,
                        contentDescription = null,
                        tint = NeuralSky,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.neural_beam_card))
                }
            }

            AnimatedVisibility(
                visible = dnaState is SonicDnaUiState.Ready || dnaState is SonicDnaUiState.Error,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                when (val s = dnaState) {
                    is SonicDnaUiState.Ready -> {
                        SonicDnaReportPanel(
                            report = s.report,
                            onPlayGem = { song ->
                                scope.launch { TelegramPlayerBridge.playSongs(context, listOf(song), 0, "Sonic DNA") }
                            },
                            onSendGemToTelegram = { song ->
                                val started = TelegramBotService.startSongDelivery(context, song)
                                if (!started) {
                                    Toast.makeText(context, R.string.telegram_already_sending, Toast.LENGTH_SHORT).show()
                                }
                            },
                            isTelegramLinked = isTelegramLinked,
                        )
                    }
                    is SonicDnaUiState.Error -> {
                        Text(
                            text = s.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    else -> Unit
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.neural_voice_hint),
                style = MaterialTheme.typography.labelSmall,
                color = secondaryText.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun LiveSpectrumBar(isPlaying: Boolean) {
    val transition = rememberInfiniteTransition(label = "neural_spectrum")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spectrum_phase",
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp),
    ) {
        val bars = 22
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(2.dp.toPx())
        for (i in 0 until bars) {
            val factor = if (isPlaying) {
                val wave = 0.5f + 0.5f * sin(phase + i * 0.55f)
                val harmonic = 0.5f + 0.5f * sin(phase * 1.7f - i * 0.35f)
                (0.22f + 0.78f * (wave * 0.65f + harmonic * 0.35f)).coerceIn(0.18f, 1f)
            } else {
                0.22f + 0.14f * ((i % 3) / 2f)
            }
            val barH = size.height * factor
            val x = i * (barWidth + gap)
            val y = (size.height - barH) / 2f
            val color = when {
                i % 3 == 0 -> NeuralViolet.copy(alpha = if (isPlaying) 0.9f else 0.38f)
                i % 3 == 1 -> NeuralSky.copy(alpha = if (isPlaying) 0.9f else 0.38f)
                else -> NeuralEmerald.copy(alpha = if (isPlaying) 0.85f else 0.35f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun SonicDnaReportPanel(
    report: SonicDnaReport,
    onPlayGem: (Song) -> Unit,
    onSendGemToTelegram: (Song) -> Unit,
    isTelegramLinked: Boolean,
) {
    Column(modifier = Modifier.padding(top = 14.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f))
        Spacer(Modifier.height(12.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            DnaStatBadge(label = "BPM", value = "${report.bpmEstimate}", accent = NeuralSky, modifier = Modifier.weight(1f))
            DnaStatBadge(label = "KEY", value = report.musicalKey, accent = NeuralViolet, modifier = Modifier.weight(1f))
            DnaStatBadge(label = "VIBE", value = report.atmosphereTag, accent = NeuralEmerald, modifier = Modifier.weight(1.4f))
        }

        Spacer(Modifier.height(12.dp))
        DnaMeterRow(label = "Energy", value = report.energyScore, color = NeuralSky)
        Spacer(Modifier.height(6.dp))
        DnaMeterRow(label = "Mood", value = report.moodScore, color = NeuralEmerald)

        Spacer(Modifier.height(10.dp))
        Text(
            text = report.sonicSignature,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = NeuralSky,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = report.storyAndCraft,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (report.nextGems.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Next Sonic Gems",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            report.nextGems.forEach { gem ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = gem.song.title,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${gem.song.artist} • ${gem.reason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onPlayGem(gem.song) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play ${gem.song.title}",
                                tint = NeuralSky,
                            )
                        }
                        if (isTelegramLinked) {
                            IconButton(
                                onClick = { onSendGemToTelegram(gem.song) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Send,
                                    contentDescription = "Send ${gem.song.title} to Telegram",
                                    tint = NeuralEmerald,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DnaStatBadge(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.13f),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = accent,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DnaMeterRow(label: String, value: Int, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(48.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((value.coerceIn(0, 100) / 100f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
        Text(
            text = "$value%",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(34.dp),
        )
    }
}
