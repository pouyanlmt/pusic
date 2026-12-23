package com.music.bitchord.data.jukebox

import com.music.bitchord.data.model.Song

enum class JukeboxRequestStatus {
    PENDING,
    QUEUED,
    UP_NEXT,
    DECLINED,
}

/** Visual style shared live between the host Jukebox card and guests' browser page. */
enum class JukeboxTheme(val id: String, val label: String) {
    MIDNIGHT("midnight", "Midnight"),
    NEON("neon", "Neon"),
    SUNSET("sunset", "Sunset"),
    EMERALD("emerald", "Emerald"),
    DOOMSDAY("doomsday", "Doomsday"),
}

data class JukeboxNetworkAddress(
    val ip: String,
    val label: String,
    val isEmulator: Boolean = false,
)

data class JukeboxRequest(
    val id: Long,
    val song: Song,
    val requesterName: String,
    val requesterIp: String,
    val requestedAtMs: Long,
    val status: JukeboxRequestStatus = JukeboxRequestStatus.PENDING,
    val voters: Set<String> = setOf(requesterIp),
) {
    val votes: Int get() = voters.size
}

data class JukeboxNowPlaying(
    val videoId: String = "",
    val title: String = "",
    val artist: String = "",
    val thumbnailUrl: String? = null,
    val isPlaying: Boolean = false,
)

data class JukeboxReaction(
    val id: Long,
    val emoji: String,
    val senderName: String,
    val atMs: Long,
)

data class JukeboxState(
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val serverVerified: Boolean = false,
    val joinUrl: String = "",
    val baseUrl: String = "",
    val roomCode: String = "",
    val localIp: String = "",
    val port: Int = 0,
    val availableIps: List<JukeboxNetworkAddress> = emptyList(),
    val isEmulatorNetwork: Boolean = false,
    val autoApprove: Boolean = false,
    val allowUpvotes: Boolean = true,
    val sortByVotes: Boolean = true,
    val theme: JukeboxTheme = JukeboxTheme.MIDNIGHT,
    val pendingRequests: List<JukeboxRequest> = emptyList(),
    val recentRequests: List<JukeboxRequest> = emptyList(),
    val connectedGuestCount: Int = 0,
    val hypeCount: Int = 0,
    val recentReactions: List<JukeboxReaction> = emptyList(),
    val nowPlaying: JukeboxNowPlaying = JukeboxNowPlaying(),
    val errorMessage: String? = null,
)
