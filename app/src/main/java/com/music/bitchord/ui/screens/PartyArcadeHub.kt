package com.music.bitchord.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.listentogether.ArcadeGameType
import com.music.bitchord.data.listentogether.ArcadeMatchState
import com.music.bitchord.data.listentogether.ArcadePlayMode
import com.music.bitchord.data.listentogether.ArcadeStage
import com.music.bitchord.data.listentogether.GeoMath
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.PartyArcadeController
import com.music.bitchord.data.listentogether.WorldLandmarkPack
import com.music.bitchord.ui.components.PillTextField

/**
 * Embedded Party Arcade showcase card inside ListenTogetherScreen (available both in an active
 * party room and on the landing screen so users can challenge party friends or pass-and-play).
 */
@Composable
internal fun PartyArcadeSection(
    inParty: Boolean,
    memberCount: Int,
    onOpenArcade: (ArcadeGameType?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsGroup(
        header = stringResource(R.string.party_arcade_header),
        footer = stringResource(
            if (inParty) R.string.party_arcade_footer_live
            else R.string.party_arcade_footer_local,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            scheme.primaryContainer.copy(alpha = 0.55f),
                            scheme.surfaceContainer,
                        ),
                    ),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.party_arcade_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = if (inParty) {
                            stringResource(R.string.party_arcade_live_ready, memberCount)
                        } else {
                            stringResource(R.string.party_arcade_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            // Highlighted Flagship Card: World Pin (GeoGuesser)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surface.copy(alpha = 0.85f))
                    .border(1.dp, scheme.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .clickable { onOpenArcade(ArcadeGameType.WORLD_PIN) }
                    .padding(12.dp)
                    .testTag("party_arcade_launch_world_pin"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(scheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = ArcadeGameType.WORLD_PIN.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        Badge(ArcadeGameType.WORLD_PIN.badge)
                    }
                    Text(
                        text = ArcadeGameType.WORLD_PIN.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.play),
                    tint = scheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }

            // Quick launch strip for the other 3 party mini-games
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    ArcadeGameType.ATLAS_BLITZ to Icons.Rounded.Flag,
                    ArcadeGameType.SONG_BLITZ to Icons.Rounded.MusicNote,
                    ArcadeGameType.VIBE_SYNC to Icons.Rounded.AutoAwesome,
                ).forEach { (game, icon) ->
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surface.copy(alpha = 0.78f))
                            .border(0.75.dp, scheme.outline.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .clickable { onOpenArcade(game) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("party_arcade_launch_${game.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                    }
                }
            }

            Button(
                onClick = { onOpenArcade(null) },
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("party_arcade_open_hub_button"),
            ) {
                Icon(Icons.Rounded.SportsEsports, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.party_arcade_open_button),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Full-screen Party Arcade experience layered neatly over Listen Together without interrupting music.
 */
@Composable
internal fun PartyArcadeDialog(
    initialGame: ArcadeGameType?,
    onDismiss: () -> Unit,
) {
    val partyState by ListenTogether.state.collectAsStateWithLifecycle()
    val matchState by PartyArcadeController.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // Top Arcade Chrome + Live Song Ticker
                ArcadeTopBar(
                    matchState = matchState,
                    partyTrackTitle = partyState.playback.track?.title,
                    partyTrackArtist = partyState.playback.track?.artist,
                    onToggleSound = { PartyArcadeController.toggleSound() },
                    onBackToLobby = { PartyArcadeController.returnToLobby() },
                    onClose = onDismiss,
                )

                matchState.statusBanner?.let { banner ->
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(scheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        textAlign = TextAlign.Center,
                    )
                }

                AnimatedContent(
                    targetState = matchState.stage,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    modifier = Modifier.weight(1f),
                    label = "arcadeStage",
                ) { stage ->
                    when (stage) {
                        ArcadeStage.LOBBY -> ArcadeLobbyView(
                            initialGame = initialGame ?: matchState.gameType,
                            initialPack = matchState.landmarkPack,
                            inParty = partyState.inParty,
                            partyMembersCount = partyState.members.size,
                            defaultPlayerName = partyState.you?.displayName
                                ?: ListenTogether.nickname().ifBlank { "Player 1" },
                            onStartMatch = { game, mode, rounds, pack, localNames ->
                                PartyArcadeController.startMatch(
                                    gameType = game,
                                    playMode = mode,
                                    totalRounds = rounds,
                                    landmarkPack = pack,
                                    passAndPlayNames = localNames,
                                )
                            },
                        )

                        ArcadeStage.HANDOFF -> PassAndPlayHandoffView(
                            playerName = matchState.activeTurnPlayer?.name ?: "Next Player",
                            playerColor = Color(matchState.activeTurnPlayer?.colorArgb ?: 0xFF38BDF8L),
                            roundNumber = matchState.roundIndex + 1,
                            totalRounds = matchState.totalRounds,
                            gameTitle = matchState.gameType.title,
                            onReady = { PartyArcadeController.confirmPassAndPlayTurnReady() },
                        )

                        ArcadeStage.PLAYING, ArcadeStage.ROUND_REVEAL -> when (matchState.gameType) {
                            ArcadeGameType.WORLD_PIN -> WorldPinGameStage(matchState)
                            ArcadeGameType.ATLAS_BLITZ, ArcadeGameType.SONG_BLITZ -> QuizBlitzGameStage(matchState)
                            ArcadeGameType.VIBE_SYNC -> VibeSyncGameStage(matchState)
                        }

                        ArcadeStage.PODIUM -> ArcadePodiumView(
                            state = matchState,
                            onPlayAgain = {
                                PartyArcadeController.startMatch(
                                    gameType = matchState.gameType,
                                    playMode = matchState.playMode,
                                    totalRounds = matchState.totalRounds,
                                    landmarkPack = matchState.landmarkPack,
                                    passAndPlayNames = matchState.players.map { it.name },
                                )
                            },
                            onChooseAnother = { PartyArcadeController.returnToLobby() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcadeTopBar(
    matchState: ArcadeMatchState,
    partyTrackTitle: String?,
    partyTrackArtist: String?,
    onToggleSound: () -> Unit,
    onBackToLobby: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (matchState.stage != ArcadeStage.LOBBY) {
                IconButton(onClick = onBackToLobby) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to game picker",
                        tint = scheme.onSurface,
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (matchState.stage == ArcadeStage.LOBBY) {
                        stringResource(R.string.party_arcade_title)
                    } else {
                        matchState.gameType.title
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!partyTrackTitle.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (!partyTrackArtist.isNullOrBlank()) "$partyTrackTitle · $partyTrackArtist" else partyTrackTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (matchState.stage == ArcadeStage.PLAYING || matchState.stage == ArcadeStage.ROUND_REVEAL) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${matchState.roundIndex + 1}/${matchState.totalRounds}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimaryContainer,
                    )
                    if (matchState.stage == ArcadeStage.PLAYING) {
                        Text(
                            text = "${matchState.secondsRemaining}s",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (matchState.secondsRemaining <= 6) scheme.error else scheme.primary,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onToggleSound) {
                Icon(
                    imageVector = if (matchState.soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = if (matchState.soundEnabled) "Mute arcade cues" else "Enable arcade cues",
                    tint = if (matchState.soundEnabled) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = scheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun ArcadeLobbyView(
    initialGame: ArcadeGameType,
    initialPack: WorldLandmarkPack,
    inParty: Boolean,
    partyMembersCount: Int,
    defaultPlayerName: String,
    onStartMatch: (ArcadeGameType, ArcadePlayMode, Int, WorldLandmarkPack, List<String>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var selectedGame by remember(initialGame) { mutableStateOf(initialGame) }
    var selectedPack by remember(initialPack) { mutableStateOf(initialPack) }
    var selectedMode by remember(inParty) {
        mutableStateOf(
            if (inParty && partyMembersCount > 1) ArcadePlayMode.PARTY_LIVE
            else ArcadePlayMode.SOLO_VS_BOTS,
        )
    }
    var roundCount by remember { mutableIntStateOf(5) }
    val localPlayers = remember(defaultPlayerName) {
        mutableStateListOf(defaultPlayerName, "Player 2")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.party_arcade_choose_game),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.primary,
            fontWeight = FontWeight.Bold,
        )

        listOf(
            Triple(ArcadeGameType.WORLD_PIN, Icons.Rounded.Public, "Guess worldwide places on an interactive map"),
            Triple(ArcadeGameType.ATLAS_BLITZ, Icons.Rounded.Flag, "Speed challenge on flags, capitals & regions"),
            Triple(ArcadeGameType.SONG_BLITZ, Icons.Rounded.MusicNote, "Music trivia using your party tracks & hits"),
            Triple(ArcadeGameType.VIBE_SYNC, Icons.Rounded.AutoAwesome, "Co-op slider match on the song's energy"),
        ).forEach { (game, icon, desc) ->
            val selected = selectedGame == game
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) scheme.primaryContainer.copy(alpha = 0.65f) else scheme.surfaceContainer)
                    .border(
                        width = if (selected) 1.5.dp else 0.75.dp,
                        color = if (selected) scheme.primary else scheme.outline.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable { selectedGame = game }
                    .padding(14.dp)
                    .testTag("arcade_pick_${game.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) scheme.primary else scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) scheme.onPrimary else scheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        Badge(game.badge)
                    }
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.party_arcade_play_mode),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.primary,
            fontWeight = FontWeight.Bold,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModeChip(
                label = "Party Room",
                subtitle = if (inParty) "$partyMembersCount live" else "Need party",
                icon = Icons.Rounded.Groups,
                selected = selectedMode == ArcadePlayMode.PARTY_LIVE,
                enabled = inParty,
                onClick = { selectedMode = ArcadePlayMode.PARTY_LIVE },
                modifier = Modifier.weight(1f),
            )
            ModeChip(
                label = "Pass & Play",
                subtitle = "2–4 local",
                icon = Icons.Rounded.Person,
                selected = selectedMode == ArcadePlayMode.PASS_AND_PLAY,
                enabled = true,
                onClick = { selectedMode = ArcadePlayMode.PASS_AND_PLAY },
                modifier = Modifier.weight(1f),
            )
            ModeChip(
                label = "vs. Bots",
                subtitle = "Solo duel",
                icon = Icons.Rounded.SmartToy,
                selected = selectedMode == ArcadePlayMode.SOLO_VS_BOTS,
                enabled = true,
                onClick = { selectedMode = ArcadePlayMode.SOLO_VS_BOTS },
                modifier = Modifier.weight(1f),
            )
        }

        if (selectedMode == ArcadePlayMode.PASS_AND_PLAY) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Local Players (${localPlayers.size}/4)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { if (localPlayers.size > 2) localPlayers.removeAt(localPlayers.lastIndex) },
                            enabled = localPlayers.size > 2,
                        ) { Text("−") }
                        TextButton(
                            onClick = { if (localPlayers.size < 4) localPlayers += "Player ${localPlayers.size + 1}" },
                            enabled = localPlayers.size < 4,
                        ) { Text("+") }
                    }
                }
                localPlayers.forEachIndexed { idx, name ->
                    PillTextField(
                        value = name,
                        onValueChange = { localPlayers[idx] = it.take(24) },
                        placeholder = "Player ${idx + 1}",
                        container = scheme.surfaceContainerHigh,
                    )
                }
            }
        }

        if (selectedGame == ArcadeGameType.WORLD_PIN) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "LANDMARK PACK",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorldLandmarkPack.entries.forEach { pack ->
                        val active = selectedPack == pack
                        Box(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) scheme.primary else scheme.surfaceContainer)
                                .border(
                                    width = if (active) 1.5.dp else 0.75.dp,
                                    color = if (active) scheme.primary else scheme.outline.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(50),
                                )
                                .clickable { selectedPack = pack }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("arcade_pack_${pack.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = pack.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) scheme.onPrimary else scheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Rounds selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Rounds",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5, 8).forEach { count ->
                    val active = roundCount == count
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) scheme.primary else scheme.surfaceContainerHigh)
                            .clickable { roundCount = count },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (active) scheme.onPrimary else scheme.onSurface,
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                onStartMatch(selectedGame, selectedMode, roundCount, selectedPack, localPlayers.toList())
            },
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("arcade_start_match_button"),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Start ${selectedGame.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    !enabled -> scheme.surfaceContainerLow.copy(alpha = 0.55f)
                    selected -> scheme.primaryContainer
                    else -> scheme.surfaceContainer
                },
            )
            .border(
                width = if (selected && enabled) 1.5.dp else 0.75.dp,
                color = if (selected && enabled) scheme.primary else scheme.outline.copy(alpha = 0.5f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.45f)
                selected -> scheme.primary
                else -> scheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f),
            maxLines = 1,
        )
    }
}

@Composable
private fun PassAndPlayHandoffView(
    playerName: String,
    playerColor: Color,
    roundNumber: Int,
    totalRounds: Int,
    gameTitle: String,
    onReady: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(playerColor.copy(alpha = 0.18f))
                .border(2.dp, playerColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Visibility,
                contentDescription = null,
                tint = playerColor,
                modifier = Modifier.size(40.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Round $roundNumber of $totalRounds · $gameTitle",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.primary,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Pass the device to\n$playerName",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = scheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Previous guesses are hidden so everyone gets a fair shot.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onReady,
            shape = RoundedCornerShape(percent = 50),
            colors = ButtonDefaults.buttonColors(
                containerColor = playerColor,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Text(
                text = "I'm $playerName — Show Round",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ArcadePodiumView(
    state: ArcadeMatchState,
    onPlayAgain: () -> Unit,
    onChooseAnother: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ranked = remember(state.players) {
        state.players.sortedByDescending { it.totalPoints }
    }
    val winner = ranked.firstOrNull()
    val confettiProgress = rememberInfiniteTransition(label = "podiumConfetti").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "confettiFall",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Theme-synced animated confetti shower
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val palette = listOf(
                scheme.primary,
                scheme.secondary,
                scheme.tertiary,
                Color(0xFFFACC15),
                Color(0xFF38BDF8),
                Color(0xFFF43F5E),
            )
            for (i in 0 until 28) {
                val seedX = ((i * 73 + 17) % 100) / 100f
                val seedPhase = ((i * 37) % 100) / 100f
                val yFrac = (confettiProgress.value + seedPhase) % 1f
                val px = seedX * w + kotlin.math.sin((yFrac * 6.28f + i).toDouble()).toFloat() * 14.dp.toPx()
                val py = yFrac * h * 0.85f
                val alpha = (1f - yFrac).coerceIn(0f, 0.72f)
                drawCircle(
                    color = palette[i % palette.size].copy(alpha = alpha),
                    radius = (3f + (i % 3) * 1.4f).dp.toPx(),
                    center = Offset(px, py),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer)
                    .border(2.dp, scheme.primary.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(44.dp),
                )
            }
            Text(
                text = "${winner?.name ?: "Winner"} Takes the Crown!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "${state.gameType.title} · ${state.totalRounds} Rounds Complete",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.surfaceContainer)
                .border(0.75.dp, scheme.outline.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ranked.forEachIndexed { index, player ->
                val medal = when (index) {
                    0 -> "🥇"
                    1 -> "🥈"
                    2 -> "🥉"
                    else -> "#${index + 1}"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (index == 0) scheme.primary.copy(alpha = 0.14f)
                            else scheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = medal,
                        fontSize = 20.sp,
                        modifier = Modifier.width(32.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(player.colorArgb)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = player.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        player.lastDistanceKm?.let { km ->
                            Text(
                                text = "Final pin: ${GeoMath.formatDistance(km)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "%,d pts".format(player.totalPoints),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (index == 0) scheme.primary else scheme.onSurface,
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Button(
            onClick = onPlayAgain,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text(
                text = "Play ${state.gameType.title} Again",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        OutlinedButton(
            onClick = onChooseAnother,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text("Switch Mini-Game")
        }
        }
    }
}
