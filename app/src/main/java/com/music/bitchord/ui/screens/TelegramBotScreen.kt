package com.music.bitchord.ui.screens

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.telegram.TelegramBotForegroundService
import com.music.bitchord.data.telegram.TelegramBotService
import com.music.bitchord.data.telegram.TelegramBotStore
import com.music.bitchord.data.telegram.TelegramInteractiveBot
import com.music.bitchord.data.telegram.TelegramSyncStatus
import com.music.bitchord.ui.components.IosSwitch
import com.music.bitchord.ui.components.NeuralStudioCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelegramBotScreen(
    currentSong: Song?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    val hasMainBot = remember { TelegramBotStore.hasMainBotToken() }
    val savedChatId by TelegramBotStore.chatId.collectAsStateWithLifecycle()
    val botUsername by TelegramBotStore.botUsername.collectAsStateWithLifecycle()
    val botFirstName by TelegramBotStore.botFirstName.collectAsStateWithLifecycle()
    val sendAudio by TelegramBotStore.sendAudio.collectAsStateWithLifecycle()
    val fastDelivery by TelegramBotStore.fastDelivery.collectAsStateWithLifecycle()
    val botAssistantEnabled by TelegramBotStore.botAssistantEnabled.collectAsStateWithLifecycle()
    val partyAlertsEnabled by TelegramBotStore.partyAlertsEnabled.collectAsStateWithLifecycle()
    val artistAlertsEnabled by TelegramBotStore.artistAlertsEnabled.collectAsStateWithLifecycle()
    val botRunning by TelegramInteractiveBot.isRunning.collectAsStateWithLifecycle()
    val syncState by TelegramInteractiveBot.syncState.collectAsStateWithLifecycle()
    val partyState by ListenTogether.state.collectAsStateWithLifecycle()
    val cachedFileIdCount by TelegramBotStore.cachedFileIdCount.collectAsStateWithLifecycle()
    val linkCode by TelegramBotStore.linkCode.collectAsStateWithLifecycle()
    val lastStatus by TelegramBotStore.lastStatus.collectAsStateWithLifecycle()
    val isConnected by TelegramBotStore.isConfigured.collectAsStateWithLifecycle()

    var inputChatId by remember(savedChatId) { mutableStateOf(savedChatId) }

    var isLoadingBotInfo by remember { mutableStateOf(false) }
    var botLoadError by remember { mutableStateOf<String?>(null) }
    var isDetectingChatId by remember { mutableStateOf(false) }
    var ytAccount by remember { mutableStateOf<Account?>(null) }
    val isYtSignedIn = Innertube.cookie != null

    var chatStatusMessage by remember { mutableStateOf<String?>(null) }
    var chatStatusIsError by remember { mutableStateOf(false) }

    val scheme = MaterialTheme.colorScheme
    val accentColor = scheme.primary
    val telegramBlue = Color(0xFF2AABEE)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        TelegramBotStore.setBotAssistantEnabled(true)
        TelegramBotForegroundService.start(context)
    }

    fun enableBotAssistantWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TelegramBotStore.setBotAssistantEnabled(true)
            TelegramBotForegroundService.start(context)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.isIgnoringBatteryOptimizations(context.packageName) == true,
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOptimizations =
                    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                        ?.isIgnoringBatteryOptimizations(context.packageName) == true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isConnected, botAssistantEnabled) {
        if (isConnected && botAssistantEnabled) {
            TelegramBotForegroundService.start(context)
        }
    }

    LaunchedEffect(hasMainBot, isYtSignedIn) {
        if (hasMainBot) {
            isLoadingBotInfo = true
            botLoadError = null
            val infoRes = TelegramBotService.fetchMainBotInfo()
            isLoadingBotInfo = false
            infoRes.onFailure { err ->
                if (botUsername.isBlank()) {
                    botLoadError = err.message ?: "Could not load bot profile"
                }
            }
        }
        if (isYtSignedIn) {
            ytAccount = YtMusicRepository.account().getOrNull()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // --- Hero Status Card ---
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            scheme.primaryContainer.copy(alpha = 0.68f),
                            scheme.surfaceContainer,
                        ),
                    ),
                )
                .border(1.dp, scheme.outline.copy(alpha = 0.45f), RoundedCornerShape(22.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                            contentDescription = "Telegram",
                            tint = accentColor,
                            modifier = Modifier.size(28.dp),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = botFirstName.ifBlank { stringResource(R.string.telegram_bot_title) },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when {
                                !hasMainBot -> "Main bot token not configured"
                                isConnected -> if (botUsername.isNotBlank()) "Linked with @$botUsername" else "Chat linked"
                                botUsername.isNotBlank() -> "@$botUsername • Ready to link"
                                else -> "Link your Telegram chat"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                !hasMainBot -> MaterialTheme.colorScheme.error
                                isConnected -> Color(0xFF4CAF50)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    if (isConnected) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF4CAF50).copy(alpha = 0.15f),
                            modifier = Modifier.padding(start = 4.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF4CAF50),
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Linked",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF4CAF50),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.telegram_bot_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (lastStatus != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Last action: $lastStatus",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }

        NeuralStudioCard(
            currentSong = currentSong,
            isPlaying = isPlaying,
            isTelegramLinked = isConnected,
        )

        if (!hasMainBot) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Shared Bot Not Configured",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Add TELEGRAM_BOT_TOKEN in the Secrets panel and rebuild so all users can link directly to the single Pusic bot without creating their own.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            // --- Step 1: Open Main Pusic Bot ---
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.telegram_step_1_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.telegram_step_1_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))

                    if (botUsername.isNotBlank()) {
                        Button(
                            onClick = {
                                TelegramBotService.openTelegram(context, botUsername, linkCode)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_main_telegram_bot_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = telegramBlue),
                        ) {
                            Icon(
                                imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.telegram_open_bot_named, botUsername))
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                if (!isLoadingBotInfo) {
                                    isLoadingBotInfo = true
                                    botLoadError = null
                                    scope.launch {
                                        val res = TelegramBotService.fetchMainBotInfo()
                                        isLoadingBotInfo = false
                                        res.onFailure { err ->
                                            botLoadError = err.message ?: "Could not load bot profile"
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("refresh_main_telegram_bot_button"),
                            shape = RoundedCornerShape(12.dp),
                            enabled = !isLoadingBotInfo,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = telegramBlue),
                        ) {
                            if (isLoadingBotInfo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = telegramBlue,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Connecting to Pusic Bot…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Load Pusic Bot")
                            }
                        }

                        botLoadError?.let { err ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            // --- Step 2: Verify & Link Chat ID ---
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.telegram_step_2_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.telegram_step_2_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = {
                            isDetectingChatId = true
                            chatStatusMessage = null
                            scope.launch {
                                val res = TelegramBotService.detectChatIdForCurrentUser(linkCode)
                                isDetectingChatId = false
                                res.fold(
                                    onSuccess = { det ->
                                        inputChatId = det.chatId
                                        TelegramBotStore.setChatId(det.chatId)
                                        enableBotAssistantWithPermission()
                                        TelegramInteractiveBot.pushMainMenuToUser(context)
                                        chatStatusMessage = "Linked to ${det.userDisplayName} (Chat ID: ${det.chatId})!"
                                        chatStatusIsError = false
                                    },
                                    onFailure = { err ->
                                        val rawMsg = err.message.orEmpty()
                                        chatStatusMessage = when {
                                            rawMsg.contains("deleteWebhook", ignoreCase = true) || rawMsg.contains("webhook is active", ignoreCase = true) ->
                                                "Telegram connection was refreshed. Tap 'Open Bot in Telegram' above, tap START, then tap Verify & Link again."
                                            rawMsg.contains("not found yet", ignoreCase = true) || rawMsg.contains("No verification message", ignoreCase = true) ->
                                                "No START message received yet. Please tap 'Open Bot in Telegram' above, tap START, then tap Verify & Link."
                                            else -> rawMsg.ifBlank { "Could not verify chat yet. Please tap START in the Telegram bot." }
                                        }
                                        chatStatusIsError = true
                                    },
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verify_telegram_chat_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = telegramBlue),
                        enabled = !isDetectingChatId,
                    ) {
                        if (isDetectingChatId) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Verifying start message…")
                        } else {
                            Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.telegram_detect_chat_id))
                        }
                    }

                    chatStatusMessage?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (chatStatusIsError) MaterialTheme.colorScheme.error else Color(0xFF4CAF50),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Having trouble?",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .testTag("telegram_reset_connection_button")
                                    .clickable {
                                        scope.launch {
                                            Toast.makeText(context, "Resetting Telegram bot connection…", Toast.LENGTH_SHORT).show()
                                            TelegramBotStore.resetUpdateOffset()
                                            val hookUrl = TelegramBotService.getWebhookInfo().getOrNull().orEmpty()
                                            if (hookUrl.isNotBlank()) {
                                                TelegramBotService.deleteWebhook(dropPendingUpdates = false)
                                            }
                                            val res = TelegramBotService.fetchMainBotInfo()
                                            if (TelegramBotStore.botAssistantEnabled.value) {
                                                TelegramInteractiveBot.reconnect(context, resetConnections = true)
                                            }
                                            if (res.isSuccess) {
                                                chatStatusMessage = "Connection reset! Tap 'Open Bot in Telegram', send /start, then tap Verify & Link."
                                                chatStatusIsError = false
                                                Toast.makeText(context, "Bot connection reset! Ready to link.", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Connection reset complete.", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.telegram_reset_connection),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = telegramBlue,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = inputChatId,
                        onValueChange = {
                            inputChatId = it
                            TelegramBotStore.setChatId(it)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("telegram_manual_chat_id_input"),
                        label = { Text(stringResource(R.string.telegram_manual_chat_id)) },
                        placeholder = { Text("e.g. 123456789") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = telegramBlue,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val item = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!item.isNullOrBlank()) {
                                        inputChatId = item.trim()
                                        TelegramBotStore.setChatId(inputChatId)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "Paste",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { TelegramBotService.openUserInfoBot(context) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = telegramBlue,
                        )
                        Text(
                            text = stringResource(R.string.telegram_find_chat_id_helper),
                            style = MaterialTheme.typography.labelSmall,
                            color = telegramBlue,
                        )
                    }
                }
            }
        }

        // --- Delivery Preferences ---
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = stringResource(R.string.telegram_options_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { TelegramBotStore.setSendAudio(!sendAudio) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.telegram_send_audio_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.telegram_send_audio_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IosSwitch(
                        checked = sendAudio,
                        onCheckedChange = { TelegramBotStore.setSendAudio(it) },
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { TelegramBotStore.setFastDelivery(!fastDelivery) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = Color(0xFFFFB300),
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.telegram_fast_mode_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.telegram_fast_mode_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IosSwitch(
                        checked = fastDelivery,
                        onCheckedChange = { TelegramBotStore.setFastDelivery(it) },
                    )
                }

                if (cachedFileIdCount > 0) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            TelegramBotStore.clearCachedFileIds()
                            Toast.makeText(context, R.string.telegram_cache_cleared, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_telegram_file_cache_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.telegram_clear_cache, cachedFileIdCount))
                    }
                }
            }
        }

        // --- Account, Party & Full App Access in Bot ---
        if (isConnected) {
            val livePulse = rememberInfiniteTransition(label = "botLivePulse")
            val liveDotAlpha by livePulse.animateFloat(
                initialValue = 0.45f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(750, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "botLiveDotAlpha",
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                scheme.primaryContainer.copy(alpha = 0.48f),
                                scheme.surfaceContainer,
                            ),
                        ),
                    )
                    .border(1.dp, scheme.outline.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.telegram_bot_hub_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = when {
                                    partyState.inParty && ytAccount != null ->
                                        "Party ${partyState.code.orEmpty()} · ${ytAccount?.name.orEmpty()}"
                                    partyState.inParty ->
                                        "Party ${partyState.code.orEmpty()} live (${partyState.members.size} listening)"
                                    ytAccount != null -> "Account synced: ${ytAccount?.name.orEmpty()}"
                                    isYtSignedIn -> "YouTube Music account connected"
                                    else -> "Guest mode (sign in for Liked Songs & Playlists)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (partyState.inParty || isYtSignedIn) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val badgeLabel = when (syncState.status) {
                            TelegramSyncStatus.SYNCED -> stringResource(R.string.telegram_status_live)
                            TelegramSyncStatus.CONNECTING -> stringResource(R.string.telegram_status_connecting)
                            TelegramSyncStatus.RECONNECTING -> stringResource(R.string.telegram_status_reconnecting)
                            TelegramSyncStatus.CONFLICT -> stringResource(R.string.telegram_status_conflict)
                            TelegramSyncStatus.RATE_LIMITED -> stringResource(R.string.telegram_status_rate_limited)
                            TelegramSyncStatus.ERROR -> stringResource(R.string.telegram_status_error)
                            TelegramSyncStatus.IDLE -> stringResource(R.string.telegram_status_offline)
                        }
                        val badgeColor = when (syncState.status) {
                            TelegramSyncStatus.SYNCED -> Color(0xFF4CAF50)
                            TelegramSyncStatus.CONNECTING,
                            TelegramSyncStatus.RECONNECTING,
                            -> Color(0xFFFFB300)
                            TelegramSyncStatus.CONFLICT,
                            TelegramSyncStatus.RATE_LIMITED,
                            TelegramSyncStatus.ERROR,
                            -> scheme.error
                            TelegramSyncStatus.IDLE -> scheme.onSurfaceVariant
                        }
                        if (botRunning || syncState.status != TelegramSyncStatus.IDLE) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = badgeColor.copy(alpha = 0.16f),
                                modifier = Modifier.testTag("telegram_sync_status_badge"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (syncState.status == TelegramSyncStatus.SYNCED ||
                                                    syncState.status == TelegramSyncStatus.CONNECTING ||
                                                    syncState.status == TelegramSyncStatus.RECONNECTING
                                                ) {
                                                    badgeColor.copy(alpha = liveDotAlpha)
                                                } else {
                                                    badgeColor
                                                },
                                            ),
                                    )
                                    Text(
                                        text = badgeLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = badgeColor,
                                    )
                                }
                            }
                        }
                    }

                    if (!syncState.lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = syncState.lastError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (syncState.status == TelegramSyncStatus.ERROR ||
                                    syncState.status == TelegramSyncStatus.CONFLICT
                                ) {
                                    scheme.error
                                } else {
                                    Color(0xFFFFB300)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .testTag("telegram_reconnect_now_button")
                                    .clickable {
                                        TelegramInteractiveBot.reconnect(context, resetConnections = true)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.telegram_reconnect_now),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = accentColor,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.telegram_bot_hub_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable {
                                if (botAssistantEnabled) {
                                    TelegramBotStore.setBotAssistantEnabled(false)
                                    TelegramBotForegroundService.stop(context)
                                } else {
                                    enableBotAssistantWithPermission()
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.telegram_bot_hub_toggle_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.telegram_bot_hub_toggle_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IosSwitch(
                            checked = botAssistantEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    enableBotAssistantWithPermission()
                                } else {
                                    TelegramBotStore.setBotAssistantEnabled(false)
                                    TelegramBotForegroundService.stop(context)
                                }
                            },
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { TelegramBotStore.setPartyAlertsEnabled(!partyAlertsEnabled) }
                            .padding(vertical = 4.dp)
                            .testTag("telegram_party_alerts_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.telegram_party_alerts_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.telegram_party_alerts_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IosSwitch(
                            checked = partyAlertsEnabled,
                            onCheckedChange = { TelegramBotStore.setPartyAlertsEnabled(it) },
                            modifier = Modifier.testTag("telegram_party_alerts_toggle"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { TelegramBotStore.setArtistAlertsEnabled(!artistAlertsEnabled) }
                            .padding(vertical = 4.dp)
                            .testTag("telegram_artist_alerts_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.telegram_artist_alerts_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.telegram_artist_alerts_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IosSwitch(
                            checked = artistAlertsEnabled,
                            onCheckedChange = { TelegramBotStore.setArtistAlertsEnabled(it) },
                            modifier = Modifier.testTag("telegram_artist_alerts_toggle"),
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("/menu", "/jukebox", "/party", "/releases", "/find", "/now", "/dna", "/dj", "/search", "/ai", "/liked", "/playlists", "/downloads")
                            .forEach { cmd ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = scheme.surfaceContainerHigh.copy(alpha = 0.9f),
                                ) {
                                    Text(
                                        text = cmd,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            if (!botAssistantEnabled) {
                                enableBotAssistantWithPermission()
                            } else {
                                TelegramBotForegroundService.start(context)
                            }
                            TelegramInteractiveBot.pushMainMenuToUser(context)
                            if (botUsername.isNotBlank()) {
                                TelegramBotService.openTelegram(context, botUsername)
                            } else {
                                Toast.makeText(context, "Sent /menu to your Telegram chat!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_telegram_interactive_hub_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = scheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.telegram_bot_hub_open_menu))
                    }

                    if (botAssistantEnabled) {
                        Spacer(Modifier.height(10.dp))
                        if (!isIgnoringBatteryOptimizations) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("telegram_allow_unrestricted_battery_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = Color(0xFFFFB300),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.telegram_battery_notice_action))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.telegram_battery_notice_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.telegram_battery_unrestricted_ok),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF4CAF50),
                            )
                        }
                    }
                }
            }
        }

        // --- Send Test Track & Unlink ---
        if (isConnected) {
            val activeTransfer by TelegramBotService.transferState.collectAsStateWithLifecycle()
            activeTransfer?.let { currentTransfer ->
                com.music.bitchord.ui.components.TelegramTransferBanner(
                    state = currentTransfer,
                    onCancel = { TelegramBotService.cancelTransfer() },
                    onDismiss = { TelegramBotService.dismissTransfer() },
                )
            }

            val trackToSend = currentSong ?: Song(
                videoId = "kJQP7kiw5Fk",
                title = "Despacito",
                artist = "Luis Fonsi ft. Daddy Yankee",
                thumbnailUrl = "https://i.ytimg.com/vi/kJQP7kiw5Fk/maxresdefault.jpg",
                durationText = "3:48",
                albumName = "VIDA",
            )

            val transferBusy = activeTransfer?.let { transfer ->
                transfer.phase != com.music.bitchord.data.telegram.TelegramTransferPhase.COMPLETED &&
                    transfer.phase != com.music.bitchord.data.telegram.TelegramTransferPhase.FAILED
            } ?: false

            Button(
                onClick = {
                    val started = TelegramBotService.startSongDelivery(context, trackToSend)
                    if (!started) {
                        Toast.makeText(context, R.string.telegram_already_sending, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("send_test_telegram_song_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = telegramBlue),
                enabled = !transferBusy,
            ) {
                if (transferBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(activeTransfer?.statusText?.ifBlank { "Sending to Telegram…" } ?: "Sending to Telegram…")
                } else {
                    Icon(imageVector = Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send Test Music File (${trackToSend.title})")
                }
            }

            OutlinedButton(
                onClick = {
                    TelegramBotForegroundService.stop(context)
                    TelegramBotStore.clearCredentials()
                    inputChatId = ""
                    chatStatusMessage = null
                    Toast.makeText(context, "Telegram chat unlinked", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("unlink_telegram_chat_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.telegram_disconnect))
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
