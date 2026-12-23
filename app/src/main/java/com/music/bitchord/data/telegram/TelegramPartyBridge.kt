package com.music.bitchord.data.telegram

import android.util.Log
import com.music.bitchord.data.jukebox.JukeboxManager
import com.music.bitchord.data.listentogether.ArcadePlayMode
import com.music.bitchord.data.listentogether.ArcadeStage
import com.music.bitchord.data.listentogether.GeoMath
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.PartyArcadeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bridges Listen Together party lifecycle, Party Arcade mini-game events, and QR Jukebox
 * live sessions / guest requests to the user's linked Telegram chat when Party Alerts are enabled.
 */
object TelegramPartyBridge {
    private const val TAG = "TelegramPartyBridge"
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastAnnouncedPartyCode: String? = null

    @Volatile
    private var lastAnnouncedJukeboxRoom: String? = null

    @Volatile
    private var lastAnnouncedMatchStartId: String? = null

    @Volatile
    private var lastAnnouncedMatchPodiumId: String? = null

    private val announcedJukeboxRequestIds: MutableSet<Long> =
        Collections.synchronizedSet(HashSet())

    fun start() {
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            ListenTogether.state
                .map { it.code }
                .distinctUntilChanged()
                .collect { code ->
                    if (code.isNullOrBlank()) {
                        lastAnnouncedPartyCode = null
                        return@collect
                    }
                    if (code == lastAnnouncedPartyCode) return@collect
                    lastAnnouncedPartyCode = code

                    val st = ListenTogether.state.value
                    sendIfEligible { token, chatId ->
                        val trackLine = st.playback.track?.takeIf { it.title.isNotBlank() }?.let { t ->
                            "\n🎵 <b>Synced Track:</b> ${esc(t.title)} — <i>${esc(t.artist)}</i>"
                        }.orEmpty()
                        val text = buildString {
                            append("🎉 <b>Listen Together Party Live!</b>\n\n")
                            append("🔑 <b>Join Code:</b> <code>${esc(code)}</code>\n")
                            append("👥 <b>Listeners:</b> ${st.members.size}/${st.maxMembers}")
                            append(trackLine)
                            append("\n\n<i>React, view listeners, or track Party Arcade right from Telegram!</i>")
                        }
                        val markup = inlineKeyboard(
                            listOf(
                                listOf(
                                    btn("🎉 Open Party View", "nav:party"),
                                    btn("🎧 Now Playing", "nav:now"),
                                ),
                                listOf(
                                    btn("🔥", "act:party_react:🔥"),
                                    btn("❤️", "act:party_react:❤️"),
                                    btn("🎧", "act:party_react:🎧"),
                                    btn("🎉", "act:party_react:🎉"),
                                ),
                            ),
                        )
                        TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
                    }
                }
        }

        // QR Jukebox session start + guest song request moderation alerts
        scope.launch {
            JukeboxManager.state
                .map { Triple(it.isRunning, it.roomCode, it.joinUrl) }
                .distinctUntilChanged()
                .collect { (running, roomCode, joinUrl) ->
                    if (!running || roomCode.isBlank()) {
                        lastAnnouncedJukeboxRoom = null
                        announcedJukeboxRequestIds.clear()
                        return@collect
                    }
                    if (roomCode == lastAnnouncedJukeboxRoom) return@collect
                    lastAnnouncedJukeboxRoom = roomCode
                    val jb = JukeboxManager.state.value
                    sendIfEligible { token, chatId ->
                        val modeLine = if (jb.autoApprove) "⚡ Auto-Queue ON" else "🛡️ Host Approval Required"
                        val urlLine = if (joinUrl.isNotBlank()) "\n🔗 <code>${esc(joinUrl)}</code>" else ""
                        val text = buildString {
                            append("🎛️ <b>QR Jukebox Party Live!</b>\n\n")
                            append("🔑 <b>Room Code:</b> <code>${esc(roomCode)}</code>\n")
                            append("🎨 <b>Theme:</b> ${esc(jb.theme.label)} • $modeLine")
                            append(urlLine)
                            append("\n\n<i>Approve guest requests, manage upvotes, or add tracks straight from Telegram!</i>")
                        }
                        val markup = inlineKeyboard(
                            listOf(
                                listOf(
                                    btn("🎛️ Jukebox Booth", "nav:jukebox"),
                                    btn("🎧 Now Playing", "nav:now"),
                                ),
                            ),
                        )
                        TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
                    }
                }
        }

        scope.launch {
            JukeboxManager.state
                .map { it.pendingRequests }
                .distinctUntilChanged()
                .collect { pending ->
                    val jb = JukeboxManager.state.value
                    if (!jb.isRunning || jb.autoApprove) return@collect
                    for (req in pending) {
                        if (!announcedJukeboxRequestIds.add(req.id)) continue
                        sendIfEligible { token, chatId ->
                            val text = buildString {
                                append("🙋 <b>New Jukebox Song Request!</b>\n\n")
                                append("🎵 <b>${esc(req.song.title)}</b>\n")
                                append("👤 ${esc(req.song.artist)}\n")
                                append("🧑 <b>Requested by:</b> ${esc(req.requesterName)} • 👍 ${req.votes}")
                            }
                            val markup = inlineKeyboard(
                                listOf(
                                    listOf(
                                        btn("✅ Queue", "act:jb_ok:${req.id}"),
                                        btn("⏭️ Up Next", "act:jb_next:${req.id}"),
                                        btn("❌ Decline", "act:jb_no:${req.id}"),
                                    ),
                                    listOf(
                                        btn("🎛️ Full Queue (${pending.size})", "nav:jukebox"),
                                    ),
                                ),
                            )
                            TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
                        }
                    }
                }
        }

        scope.launch {
            PartyArcadeController.state
                .map { Triple(it.matchId, it.stage, it.playMode) }
                .distinctUntilChanged()
                .collect { (matchId, stage, playMode) ->
                    if (matchId.isBlank() || stage == ArcadeStage.LOBBY) return@collect
                    val snapshot = PartyArcadeController.state.value
                    val partyCode = ListenTogether.state.value.code

                    // Announce match start (once per match)
                    if (matchId != lastAnnouncedMatchStartId && (stage == ArcadeStage.PLAYING || stage == ArcadeStage.HANDOFF)) {
                        lastAnnouncedMatchStartId = matchId
                        // Only send Telegram invite alert when in a party or playing a live party match
                        if (!partyCode.isNullOrBlank() || playMode == ArcadePlayMode.PARTY_LIVE) {
                            sendIfEligible { token, chatId ->
                                val packLine = if (snapshot.gameType.id == "world_pin") {
                                    "\n🗺️ <b>Pack:</b> ${esc(snapshot.landmarkPack.label)}"
                                } else {
                                    ""
                                }
                                val text = buildString {
                                    append("🕹️ <b>Party Arcade: ${esc(snapshot.gameType.title)} Started!</b>\n\n")
                                    partyCode?.let { append("🔑 <b>Party:</b> <code>${esc(it)}</code>\n") }
                                    append("🎮 <b>Rounds:</b> ${snapshot.totalRounds}")
                                    append(packLine)
                                    append("\n👥 <b>Players:</b> ${snapshot.players.joinToString(", ") { esc(it.name) }}")
                                }
                                val markup = inlineKeyboard(
                                    listOf(
                                        listOf(
                                            btn("🎉 Party Status", "nav:party"),
                                            btn("⬅️ Main Menu", "nav:hub"),
                                        ),
                                    ),
                                )
                                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
                            }
                        }
                    }

                    // Announce final podium (once per match)
                    if (stage == ArcadeStage.PODIUM && matchId != lastAnnouncedMatchPodiumId) {
                        lastAnnouncedMatchPodiumId = matchId
                        if (!partyCode.isNullOrBlank() || playMode == ArcadePlayMode.PARTY_LIVE) {
                            sendIfEligible { token, chatId ->
                                val ranked = snapshot.players.sortedByDescending { it.totalPoints }
                                val text = buildString {
                                    append("🏆 <b>${esc(snapshot.gameType.title)} Final Podium!</b>\n\n")
                                    ranked.forEachIndexed { idx, player ->
                                        val medal = when (idx) {
                                            0 -> "🥇"
                                            1 -> "🥈"
                                            2 -> "🥉"
                                            else -> "#${idx + 1}"
                                        }
                                        val dist = player.lastDistanceKm?.let { " · ${GeoMath.formatDistance(it)}" }.orEmpty()
                                        append("$medal <b>${esc(player.name)}</b> — <code>${player.totalPoints} pts</code>$dist\n")
                                    }
                                }
                                val markup = inlineKeyboard(
                                    listOf(
                                        listOf(
                                            btn("🎉 Party Status", "nav:party"),
                                            btn("⬅️ Main Menu", "nav:hub"),
                                        ),
                                    ),
                                )
                                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
                            }
                        }
                    }
                }
        }
    }

    private fun sendIfEligible(block: (token: String, chatId: String) -> Unit) {
        if (!TelegramBotStore.isConfigured()) return
        if (!TelegramBotStore.botAssistantEnabled.value) return
        if (!TelegramBotStore.partyAlertsEnabled.value) return
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value.trim()
        if (token.isBlank() || chatId.isBlank()) return
        runCatching { block(token, chatId) }.onFailure { err ->
            Log.w(TAG, "Party bridge alert failed: ${err.message}")
        }
    }

    private fun btn(label: String, callbackData: String): JSONObject =
        JSONObject().apply {
            put("text", label)
            put("callback_data", callbackData.take(64))
        }

    private fun inlineKeyboard(rows: List<List<JSONObject>>): JSONObject {
        val matrix = JSONArray()
        rows.forEach { row ->
            val arr = JSONArray()
            row.forEach { arr.put(it) }
            matrix.put(arr)
        }
        return JSONObject().put("inline_keyboard", matrix)
    }

    private fun esc(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
