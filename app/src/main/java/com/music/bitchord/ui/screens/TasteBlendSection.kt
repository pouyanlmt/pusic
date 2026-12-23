package com.music.bitchord.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.listentogether.BlendTrack
import com.music.bitchord.data.listentogether.BlendTrackOrigin
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.PartyBlendResult
import com.music.bitchord.data.listentogether.PartyTasteProfile
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.launch
import java.util.Locale

private data class FriendTarget(
    val key: String,
    val name: String,
    val avatarUrl: String?,
    val profileReady: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TasteBlendSection(
    state: ListenTogether.State,
    myProfile: PartyTasteProfile?,
    memberProfiles: Map<String, PartyTasteProfile>,
    activeBlend: PartyBlendResult?,
    onPlayBlend: (friendName: String, songs: List<Song>, startIndex: Int) -> Unit,
    onSaveBlendPlaylist: (title: String, songs: List<Song>) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var selectedKey by remember { mutableStateOf<String?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val otherMembers = remember(state.members, state.you?.memberId) {
        state.members.filter { it.memberId != state.you?.memberId }
    }

    val friendTargets = remember(otherMembers, memberProfiles) {
        val partyTargets = otherMembers.map { member ->
            FriendTarget(
                key = member.memberId,
                name = member.displayName.ifBlank { "Friend" },
                avatarUrl = member.avatarUrl,
                profileReady = memberProfiles.containsKey(member.memberId),
            )
        }
        val partyIds = otherMembers.mapTo(hashSetOf()) { it.memberId }
        val extraTargets = memberProfiles.entries
            .filter { (key, _) -> key !in partyIds }
            .map { (key, profile) ->
                FriendTarget(
                    key = key,
                    name = profile.displayName.ifBlank { "Friend" },
                    avatarUrl = profile.avatarUrl,
                    profileReady = true,
                )
            }
        partyTargets + extraTargets
    }

    LaunchedEffect(Unit) {
        ListenTogether.refreshMyTasteProfile()
        if (state.inParty) {
            ListenTogether.shareMyTasteWithParty()
        }
    }

    // Automatically select the first ready friend (or first party member) if none is selected
    LaunchedEffect(friendTargets, activeBlend?.friendKey) {
        val current = selectedKey
        if (current == null || friendTargets.none { it.key == current }) {
            val preferred = friendTargets.firstOrNull { it.profileReady } ?: friendTargets.firstOrNull()
            selectedKey = preferred?.key
            if (preferred?.profileReady == true) {
                ListenTogether.generateBlendWith(preferred.key)
                    .onFailure { statusMessage = it.message }
                    .onSuccess { statusMessage = null }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                importError = null
            },
            title = {
                Text(
                    text = stringResource(R.string.listen_together_blend_import_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = {
                            importInput = it
                            importError = null
                        },
                        placeholder = {
                            Text(stringResource(R.string.listen_together_blend_import_hint))
                        },
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("blend_import_input"),
                    )
                    importError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        ListenTogether.importFriendTasteCode(importInput)
                            .onSuccess { imported ->
                                showImportDialog = false
                                importInput = ""
                                importError = null
                                selectedKey = imported.memberId
                                Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.listen_together_blend_imported,
                                        imported.displayName,
                                    ),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                scope.launch {
                                    ListenTogether.generateBlendWith(imported.memberId)
                                        .onSuccess { statusMessage = null }
                                        .onFailure { statusMessage = it.message }
                                }
                            }
                            .onFailure { err ->
                                importError = err.message
                            }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("blend_import_confirm"),
                ) {
                    Text(stringResource(R.string.listen_together_blend_import_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showImportDialog = false
                        importError = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    SettingsGroup(
        header = stringResource(R.string.listen_together_taste_blend_header),
        footer = stringResource(R.string.listen_together_taste_blend_footer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ROW_INSET, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Friend selector chips
            if (friendTargets.isEmpty()) {
                Text(
                    text = stringResource(R.string.listen_together_blend_no_friends),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(R.string.listen_together_blend_pick_friend),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    friendTargets.forEach { target ->
                        val isSelected = selectedKey == target.key
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    },
                                    shape = RoundedCornerShape(24.dp),
                                )
                                .clip(RoundedCornerShape(24.dp))
                                .clickable {
                                    selectedKey = target.key
                                    statusMessage = null
                                    if (target.profileReady) {
                                        scope.launch {
                                            ListenTogether.generateBlendWith(target.key)
                                                .onFailure { statusMessage = it.message }
                                        }
                                    } else {
                                        ListenTogether.shareMyTasteWithParty()
                                    }
                                }
                                .testTag("blend_friend_chip_${target.name.lowercase(Locale.ROOT)}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SmallAvatar(
                                    url = target.avatarUrl,
                                    fallbackLetter = target.name.take(1).uppercase(),
                                    size = 24.dp,
                                )
                                Text(
                                    text = target.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (target.profileReady) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Copy / Import / Sync taste actions
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val code = ListenTogether.buildMyTasteShareCode()
                            clipboard.setText(AnnotatedString(code))
                            ListenTogether.shareMyTasteWithParty()
                            Toast.makeText(
                                context,
                                context.getString(R.string.listen_together_blend_code_copied),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("blend_copy_code_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.listen_together_blend_copy_code))
                }

                FilledTonalButton(
                    onClick = {
                        importInput = ""
                        importError = null
                        showImportDialog = true
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("blend_import_code_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPasteGo,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.listen_together_blend_import_code))
                }

                if (state.inParty) {
                    FilledTonalButton(
                        onClick = {
                            ListenTogether.shareMyTasteWithParty()
                            selectedKey?.let { key ->
                                if (memberProfiles.containsKey(key)) {
                                    scope.launch {
                                        ListenTogether.generateBlendWith(key)
                                            .onFailure { statusMessage = it.message }
                                            .onSuccess { statusMessage = null }
                                    }
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("blend_sync_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = stringResource(R.string.listen_together_blend_refresh),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (myProfile?.isEmpty == true) {
                Text(
                    text = stringResource(R.string.listen_together_blend_empty_history),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val selectedFriend = friendTargets.firstOrNull { it.key == selectedKey }
            if (selectedFriend != null && !selectedFriend.profileReady) {
                Text(
                    text = stringResource(
                        R.string.listen_together_blend_waiting_friend,
                        selectedFriend.name,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            AnimatedVisibility(visible = activeBlend != null) {
                activeBlend?.let { blend ->
                    BlendResultCard(
                        blend = blend,
                        yourName = myProfile?.displayName?.ifBlank { null }
                            ?: state.you?.displayName?.ifBlank { null }
                            ?: stringResource(R.string.listen_together_blend_origin_you),
                        yourAvatarUrl = myProfile?.avatarUrl ?: state.you?.avatarUrl,
                        onPlayFrom = { startIndex ->
                            val songs = blend.tracks.map { it.track.toSong() }
                            onPlayBlend(blend.friendName, songs, startIndex)
                        },
                        onSavePlaylist = { title ->
                            val songs = blend.tracks.map { it.track.toSong() }
                            onSaveBlendPlaylist(title, songs)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlendResultCard(
    blend: PartyBlendResult,
    yourName: String,
    yourAvatarUrl: String?,
    onPlayFrom: (Int) -> Unit,
    onSavePlaylist: (String) -> Unit,
) {
    val playlistTitle = stringResource(
        R.string.listen_together_blend_playlist_title,
        yourName,
        blend.friendName,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                    ),
                ),
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Dual avatars + score hero row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(modifier = Modifier.width(64.dp), contentAlignment = Alignment.CenterStart) {
                SmallAvatar(
                    url = yourAvatarUrl,
                    fallbackLetter = yourName.take(1).uppercase(),
                    size = 38.dp,
                    modifier = Modifier.border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                )
                SmallAvatar(
                    url = blend.friendAvatarUrl,
                    fallbackLetter = blend.friendName.take(1).uppercase(),
                    size = 38.dp,
                    modifier = Modifier
                        .offset(x = 24.dp)
                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.listen_together_blend_match_percent,
                            blend.match.matchPercent,
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text(
                    text = blend.match.label,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
        }

        // Breakdown chips (shared artists, genres, listening hour)
        if (blend.match.sharedArtists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.listen_together_blend_shared_artists),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    blend.match.sharedArtists.forEach { artist ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        if (blend.match.sharedGenres.isNotEmpty() || (blend.match.sameListeningVibe && blend.match.yourPeakHour != null)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                blend.match.sharedGenres.forEach { genre ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    ) {
                        Text(
                            text = genre,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
                if (blend.match.sameListeningVibe && blend.match.yourPeakHour != null) {
                    val hourText = "%02d:00".format(blend.match.yourPeakHour)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = stringResource(R.string.listen_together_blend_same_hours, hourText),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Play + Save CTA row
        if (blend.tracks.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onPlayFrom(0) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("blend_play_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.listen_together_blend_play_party),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FilledTonalButton(
                    onClick = { onSavePlaylist(playlistTitle) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("blend_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlaylistAdd,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.listen_together_blend_save_playlist),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Track list header + scrollable tracks
            Text(
                text = stringResource(R.string.listen_together_blend_track_count, blend.tracks.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
            ) {
                blend.tracks.forEachIndexed { index, item ->
                    BlendTrackRow(
                        item = item,
                        onClick = { onPlayFrom(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BlendTrackRow(
    item: BlendTrack,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (item.track.thumbnailUrl != null) {
                AsyncImage(
                    model = item.track.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.track.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val (pillBg, pillFg, pillText) = when (item.origin) {
            BlendTrackOrigin.BOTH -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
                stringResource(R.string.listen_together_blend_origin_both),
            )
            BlendTrackOrigin.YOU -> Triple(
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer,
                stringResource(R.string.listen_together_blend_origin_you),
            )
            BlendTrackOrigin.FRIEND -> Triple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                item.sourceName,
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = pillBg,
        ) {
            Text(
                text = pillText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = pillFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun SmallAvatar(
    url: String?,
    fallbackLetter: String,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        } else {
            Text(
                text = fallbackLetter,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
