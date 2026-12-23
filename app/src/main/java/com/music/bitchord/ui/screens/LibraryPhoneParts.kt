package com.music.bitchord.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.spotify_logo
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.download.Downloads
import com.music.bitchord.download.SavedCollection
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.ReplayCardRowSkeleton
import com.music.bitchord.ui.replay.ReplayCardRow
import com.music.bitchord.ui.replay.ReplayHeroCard
import com.music.bitchord.ui.replay.ReplayStoryPage

// The phone's halves of the shared Library page: its list of folders, what
// sits on its "On device" shelf, and the way in to Replay at its head.

/**
 * The phone's folders, drawn as a list under the Replay cards: Downloads and
 * Local Music, the song cache when Settings has it shown, and the two remote
 * libraries it can reach.
 */
@Composable
fun libraryLinks(): List<LibraryLink> {
    val webdavConfigured by AppSettings.webdavUrl.collectAsStateWithLifecycle()
    val smbHost by AppSettings.smbHost.collectAsStateWithLifecycle()
    val smbShare by AppSettings.smbShare.collectAsStateWithLifecycle()
    val showCacheFolder by AppSettings.showCacheFolder.collectAsStateWithLifecycle()
    val spotifyConnected by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    val downloadsTitle = stringResource(R.string.downloads)
    val downloadsSub = stringResource(R.string.downloaded_songs)
    val localTitle = stringResource(R.string.local_music)
    val localSub = stringResource(R.string.audio_files_on_device)
    val cacheTitle = stringResource(R.string.cached_songs)
    val cacheSub = stringResource(R.string.cached_songs_subtitle)
    val webdavTitle = stringResource(R.string.webdav)
    val webdavSub = stringResource(R.string.webdav_subtitle)
    val smbTitle = stringResource(R.string.smb)
    val smbSub = stringResource(R.string.smb_subtitle)
    val spotifyTitle = stringResource(R.string.spotify)
    val spotifySub = stringResource(R.string.spotify_library_subtitle)
    return remember(
        webdavConfigured,
        smbHost,
        smbShare,
        showCacheFolder,
        spotifyConnected,
        downloadsTitle,
        downloadsSub,
        localTitle,
        localSub,
        cacheTitle,
        cacheSub,
        webdavTitle,
        webdavSub,
        smbTitle,
        smbSub,
        spotifyTitle,
        spotifySub,
    ) {
        fun link(
            title: String,
            subtitle: String,
            browseId: String,
            icon: ImageVector = deviceFolderIcon(browseId) ?: Icons.Rounded.Cloud,
        ) = LibraryLink(
            item = ShelfItem(
                title = title,
                subtitle = subtitle,
                thumbnailUrl = null,
                videoId = null,
                browseId = browseId,
            ),
            icon = icon,
        )
        listOfNotNull(
            link(downloadsTitle, downloadsSub, "local:downloads"),
            link(localTitle, localSub, "local:all"),
            // Opt-in from Settings -> Storage: what the song cache is holding from
            // YouTube and JioSaavn. See [com.music.bitchord.playback.AudioCache.cachedSongs].
            link(cacheTitle, cacheSub, CACHE_FOLDER_BROWSE_ID).takeIf { showCacheFolder },
            // Only once set up in Sources; unconfigured, they'd just be dead ends.
            link(webdavTitle, webdavSub, com.music.bitchord.data.webdav.WebDavConfig.BROWSE_ID)
                .takeIf { webdavConfigured.isNotBlank() },
            link(smbTitle, smbSub, com.music.bitchord.data.smb.SmbConfig.BROWSE_ID)
                .takeIf { smbHost.isNotBlank() && smbShare.isNotBlank() },
            // Only while signed in to Spotify in Settings -> Accounts; it opens that
            // account's playlists rather than a browse page.
            link(spotifyTitle, spotifySub, SPOTIFY_BROWSE_ID)
                .takeIf { spotifyConnected.isNotBlank() }?.copy(logo = Res.drawable.spotify_logo),
        )
    }
}

/**
 * The phone's "On device" shelf: the playlists and albums downloaded whole —
 * the same promise the folders above it make, here, now, without a network.
 * Nothing is truncated: the shelf is a row that scrolls, so "all of them"
 * costs nothing.
 */
@Composable
fun libraryDeviceItems(downloadedReleases: List<SavedCollection>): List<ShelfItem> {
    val downloadedPlaylist = stringResource(R.string.downloaded_playlist)
    return remember(downloadedReleases, downloadedPlaylist) {
        downloadedReleases.map { release ->
            ShelfItem(
                title = release.title,
                // The credit the release was downloaded with, because this is also
                // what the page it opens bills itself by — see `headerLines`, which
                // reads the kind and the owner back out of it. Saying "Downloaded
                // playlist" here instead would make that header read "Downloaded
                // playlist" over "PLAYLIST • 12 SONGS", and the shelf this card is on
                // already says where it lives.
                subtitle = release.subtitle.ifBlank { if (release.playlist) downloadedPlaylist else "" },
                thumbnailUrl = release.thumbnailUrl,
                videoId = null,
                browseId = Downloads.pageIdFor(release.id),
            )
        }
    }
}

/**
 * The glyph a device folder is drawn with — its row on the Library page, and
 * the placeholder cover its own page opens on. Null for anything that isn't
 * one of the folders.
 */
fun deviceFolderIcon(browseId: String): ImageVector? = when (browseId) {
    "local:downloads" -> Icons.Rounded.Download
    "local:all" -> Icons.Rounded.Folder
    CACHE_FOLDER_BROWSE_ID -> Icons.Rounded.Storage
    com.music.bitchord.data.webdav.WebDavConfig.BROWSE_ID -> Icons.Rounded.Cloud
    com.music.bitchord.data.smb.SmbConfig.BROWSE_ID -> Icons.Rounded.Lan
    else -> null
}

/** The Library row that opens the connected Spotify account; handled by the app, not a browse page. */
const val SPOTIFY_BROWSE_ID = "app:spotify"

/** The Cached songs folder's page id — one of the `local:` device folders. */
const val CACHE_FOLDER_BROWSE_ID = "local:cache"

/**
 * The phone's way in to Replay: its row of headline cards, placeholders for
 * them while the history is read, and nothing at all while there is not yet
 * enough listening to deal them — Settings still opens Replay either way.
 */
@Composable
fun LibraryReplayEntry(
    cards: List<ReplayHeroCard>,
    loading: Boolean,
    holder: String,
    memberSince: String?,
    onOpenReplay: (ReplayStoryPage) -> Unit,
) {
    if (loading) {
        ReplayCardRowSkeleton()
    } else if (cards.isNotEmpty()) {
        ReplayCardRow(
            cards = cards,
            holder = holder,
            memberSince = memberSince,
            onCardClick = onOpenReplay,
            modifier = Modifier.padding(vertical = 6.dp),
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
        )
    }
}
