package com.music.bitchord.data.telegram

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID

enum class TelegramDeliveryMode {
    AUDIO_FILE_OR_CARD,
    CARD_ONLY,
    PRESET_BOT,
}

object TelegramBotStore {
    private const val PREFS_NAME = "telegram_bot_prefs"
    private const val KEY_BOT_TOKEN = "telegram_bot_token"
    private const val KEY_CHAT_ID = "telegram_chat_id"
    private const val KEY_BOT_USERNAME = "telegram_bot_username"
    private const val KEY_BOT_FIRST_NAME = "telegram_bot_first_name"
    private const val KEY_SEND_AUDIO = "telegram_send_audio"
    private const val KEY_FAST_DELIVERY = "telegram_fast_delivery"
    private const val KEY_BOT_ASSISTANT_ENABLED = "telegram_bot_assistant_enabled"
    private const val KEY_DELIVERY_MODE = "telegram_delivery_mode"
    private const val KEY_PRESET_BOT = "telegram_preset_bot"
    private const val KEY_LINK_CODE = "telegram_link_code"
    private const val KEY_FILE_ID_CACHE = "telegram_file_id_cache_v1"
    private const val KEY_UPDATE_OFFSET = "telegram_update_offset"
    private const val KEY_PARTY_ALERTS = "telegram_party_alerts"
    private const val KEY_ARTIST_ALERTS = "telegram_artist_alerts"
    private const val MAX_FILE_ID_ENTRIES = 500

    private const val PLACEHOLDER_BOT_TOKEN = "MY_TELEGRAM_BOT_TOKEN"

    private var prefs: SharedPreferences? = null
    private val fileIdLock = Any()
    private val fileIdMap = LinkedHashMap<String, String>(64, 0.75f, true)

    private val _chatId = MutableStateFlow("")
    val chatId: StateFlow<String> = _chatId.asStateFlow()

    private val _botUsername = MutableStateFlow("")
    val botUsername: StateFlow<String> = _botUsername.asStateFlow()

    private val _botFirstName = MutableStateFlow("")
    val botFirstName: StateFlow<String> = _botFirstName.asStateFlow()

    private val _sendAudio = MutableStateFlow(true)
    val sendAudio: StateFlow<Boolean> = _sendAudio.asStateFlow()

    private val _fastDelivery = MutableStateFlow(true)
    val fastDelivery: StateFlow<Boolean> = _fastDelivery.asStateFlow()

    private val _botAssistantEnabled = MutableStateFlow(false)
    val botAssistantEnabled: StateFlow<Boolean> = _botAssistantEnabled.asStateFlow()

    private val _partyAlertsEnabled = MutableStateFlow(true)
    val partyAlertsEnabled: StateFlow<Boolean> = _partyAlertsEnabled.asStateFlow()

    private val _artistAlertsEnabled = MutableStateFlow(true)
    val artistAlertsEnabled: StateFlow<Boolean> = _artistAlertsEnabled.asStateFlow()

    private val _cachedFileIdCount = MutableStateFlow(0)
    val cachedFileIdCount: StateFlow<Int> = _cachedFileIdCount.asStateFlow()

    private val _deliveryMode = MutableStateFlow(TelegramDeliveryMode.AUDIO_FILE_OR_CARD)
    val deliveryMode: StateFlow<TelegramDeliveryMode> = _deliveryMode.asStateFlow()

    private val _presetBot = MutableStateFlow("vkmusic_bot")
    val presetBot: StateFlow<String> = _presetBot.asStateFlow()

    private val _linkCode = MutableStateFlow("")
    val linkCode: StateFlow<String> = _linkCode.asStateFlow()

    private val _lastStatus = MutableStateFlow<String?>(null)
    val lastStatus: StateFlow<String?> = _lastStatus.asStateFlow()

    private val _isConfigured = MutableStateFlow(false)
    val isConfigured: StateFlow<Boolean> = _isConfigured.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        // Remove any legacy per-user token from earlier versions so all users share the single main bot.
        if (sp.contains(KEY_BOT_TOKEN)) {
            sp.edit().remove(KEY_BOT_TOKEN).apply()
        }
        _chatId.value = sp.getString(KEY_CHAT_ID, "").orEmpty().trim()
        _botUsername.value = sp.getString(KEY_BOT_USERNAME, "").orEmpty().trim()
        _botFirstName.value = sp.getString(KEY_BOT_FIRST_NAME, "").orEmpty().trim()
        _sendAudio.value = sp.getBoolean(KEY_SEND_AUDIO, true)
        _fastDelivery.value = sp.getBoolean(KEY_FAST_DELIVERY, true)
        _botAssistantEnabled.value = sp.getBoolean(KEY_BOT_ASSISTANT_ENABLED, true)
        _partyAlertsEnabled.value = sp.getBoolean(KEY_PARTY_ALERTS, true)
        _artistAlertsEnabled.value = sp.getBoolean(KEY_ARTIST_ALERTS, true)
        val modeOrdinal = sp.getInt(KEY_DELIVERY_MODE, TelegramDeliveryMode.AUDIO_FILE_OR_CARD.ordinal)
        _deliveryMode.value = TelegramDeliveryMode.entries.getOrElse(modeOrdinal) { TelegramDeliveryMode.AUDIO_FILE_OR_CARD }
        _presetBot.value = sp.getString(KEY_PRESET_BOT, "vkmusic_bot").orEmpty().ifBlank { "vkmusic_bot" }

        val storedCode = sp.getString(KEY_LINK_CODE, "").orEmpty().trim()
        val resolvedCode = storedCode.ifBlank { generateLinkCode().also { sp.edit().putString(KEY_LINK_CODE, it).apply() } }
        _linkCode.value = resolvedCode

        loadFileIdCacheLocked(sp)
        refreshConfiguredState()
    }

    private fun loadFileIdCacheLocked(sp: SharedPreferences) {
        synchronized(fileIdLock) {
            fileIdMap.clear()
            val raw = sp.getString(KEY_FILE_ID_CACHE, null)
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optString(k)
                        if (k.isNotBlank() && v.isNotBlank()) {
                            fileIdMap[k] = v
                        }
                    }
                }
            }
            _cachedFileIdCount.value = fileIdMap.size
        }
    }

    private fun persistFileIdCacheLocked() {
        val sp = prefs ?: return
        val obj = JSONObject()
        fileIdMap.forEach { (k, v) -> obj.put(k, v) }
        sp.edit().putString(KEY_FILE_ID_CACHE, obj.toString()).apply()
        _cachedFileIdCount.value = fileIdMap.size
    }

    private fun fileIdKey(token: String, videoId: String): String {
        val tokenTag = token.substringBefore(':').ifBlank { token.hashCode().toString() }
        return "$tokenTag:$videoId"
    }

    fun getCachedFileId(token: String, videoId: String): String? {
        if (token.isBlank() || videoId.isBlank()) return null
        val key = fileIdKey(token, videoId)
        synchronized(fileIdLock) {
            return fileIdMap[key]
        }
    }

    fun putCachedFileId(token: String, videoId: String, fileId: String) {
        if (token.isBlank() || videoId.isBlank() || fileId.isBlank()) return
        val key = fileIdKey(token, videoId)
        synchronized(fileIdLock) {
            fileIdMap[key] = fileId
            while (fileIdMap.size > MAX_FILE_ID_ENTRIES) {
                val eldest = fileIdMap.entries.firstOrNull()?.key ?: break
                fileIdMap.remove(eldest)
            }
            persistFileIdCacheLocked()
        }
    }

    fun removeCachedFileId(token: String, videoId: String) {
        if (token.isBlank() || videoId.isBlank()) return
        val key = fileIdKey(token, videoId)
        synchronized(fileIdLock) {
            if (fileIdMap.remove(key) != null) {
                persistFileIdCacheLocked()
            }
        }
    }

    fun clearCachedFileIds() {
        synchronized(fileIdLock) {
            fileIdMap.clear()
            persistFileIdCacheLocked()
        }
    }

    private val updateOffsetLock = Any()

    fun getUpdateOffset(): Long = synchronized(updateOffsetLock) {
        prefs?.getLong(KEY_UPDATE_OFFSET, 0L) ?: 0L
    }

    fun setUpdateOffset(offset: Long, force: Boolean = false) {
        synchronized(updateOffsetLock) {
            val sp = prefs ?: return
            val current = sp.getLong(KEY_UPDATE_OFFSET, 0L)
            if (force || offset > current) {
                sp.edit().putLong(KEY_UPDATE_OFFSET, offset.coerceAtLeast(0L)).apply()
            }
        }
    }

    fun resetUpdateOffset() {
        setUpdateOffset(0L, force = true)
    }

    private fun generateLinkCode(): String {
        val raw = UUID.randomUUID().toString().replace("-", "").take(10)
        return "link_$raw"
    }

    /**
     * Returns the single shared main bot token injected at build time from AI Studio Secrets.
     * Never returns the `.env.example` placeholder string.
     */
    fun effectiveBotToken(): String {
        val buildToken = BuildConfig.TELEGRAM_BOT_TOKEN.trim()
        return if (buildToken.isNotBlank() && buildToken != PLACEHOLDER_BOT_TOKEN) {
            buildToken
        } else {
            ""
        }
    }

    fun hasMainBotToken(): Boolean = effectiveBotToken().isNotBlank()

    fun isConfigured(): Boolean = hasMainBotToken() && _chatId.value.isNotBlank()

    private fun refreshConfiguredState() {
        _isConfigured.value = isConfigured()
    }

    fun setBotInfo(username: String, firstName: String) {
        _botUsername.value = username.trim().removePrefix("@")
        _botFirstName.value = firstName.trim()
        prefs?.edit()
            ?.putString(KEY_BOT_USERNAME, _botUsername.value)
            ?.putString(KEY_BOT_FIRST_NAME, _botFirstName.value)
            ?.apply()
    }

    fun setChatId(id: String) {
        val clean = id.trim()
        _chatId.value = clean
        if (clean.isNotBlank()) {
            _botAssistantEnabled.value = true
        }
        prefs?.edit()
            ?.putString(KEY_CHAT_ID, clean)
            ?.putBoolean(KEY_BOT_ASSISTANT_ENABLED, _botAssistantEnabled.value)
            ?.apply()
        refreshConfiguredState()
    }

    fun regenerateLinkCode(): String {
        val fresh = generateLinkCode()
        _linkCode.value = fresh
        prefs?.edit()?.putString(KEY_LINK_CODE, fresh)?.apply()
        return fresh
    }

    fun setSendAudio(enabled: Boolean) {
        _sendAudio.value = enabled
        prefs?.edit()?.putBoolean(KEY_SEND_AUDIO, enabled)?.apply()
    }

    fun setFastDelivery(enabled: Boolean) {
        _fastDelivery.value = enabled
        prefs?.edit()?.putBoolean(KEY_FAST_DELIVERY, enabled)?.apply()
    }

    fun setBotAssistantEnabled(enabled: Boolean) {
        _botAssistantEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_BOT_ASSISTANT_ENABLED, enabled)?.apply()
    }

    fun setPartyAlertsEnabled(enabled: Boolean) {
        _partyAlertsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_PARTY_ALERTS, enabled)?.apply()
    }

    fun setArtistAlertsEnabled(enabled: Boolean) {
        _artistAlertsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_ARTIST_ALERTS, enabled)?.apply()
    }

    fun setDeliveryMode(mode: TelegramDeliveryMode) {
        _deliveryMode.value = mode
        prefs?.edit()?.putInt(KEY_DELIVERY_MODE, mode.ordinal)?.apply()
    }

    fun setPresetBot(botDomain: String) {
        val clean = botDomain.trim().removePrefix("@")
        _presetBot.value = clean
        prefs?.edit()?.putString(KEY_PRESET_BOT, clean)?.apply()
    }

    fun setLastStatus(status: String?) {
        _lastStatus.value = status
    }

    fun clearCredentials() {
        _chatId.value = ""
        _botAssistantEnabled.value = false
        _lastStatus.value = null
        val nextCode = generateLinkCode()
        _linkCode.value = nextCode
        prefs?.edit()
            ?.remove(KEY_BOT_TOKEN)
            ?.remove(KEY_CHAT_ID)
            ?.putBoolean(KEY_BOT_ASSISTANT_ENABLED, false)
            ?.putString(KEY_LINK_CODE, nextCode)
            ?.apply()
        refreshConfiguredState()
    }
}
