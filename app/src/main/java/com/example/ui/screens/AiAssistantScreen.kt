package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.example.data.i18n.ApmcStrings
import com.example.data.i18n.tr
import com.example.data.model.AiActionStatus
import com.example.data.model.AiConversationRecord
import com.example.data.model.AiMessage
import com.example.data.model.AiMessageSyncStatus
import com.example.data.model.AiPendingAction
import com.example.data.model.AppLanguage
import com.example.data.model.PendingWorkflow
import com.example.data.model.UniversalPendingOp
import com.example.data.model.WorkflowDependencyKind
import com.example.data.util.MoneyUtil
import com.example.ui.components.AiSpeechHelper
import com.example.ui.components.BalanceText
import com.example.ui.components.TxTypeBadge
import com.example.ui.components.UniversalConfirmCard
import com.example.ui.components.buildMarkdownAnnotatedString
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import kotlinx.coroutines.delay

private data class AiFloatingToastState(
    val isError: Boolean,
    val title: String?,
    val body: String,
    val onDismiss: () -> Unit
)

@Composable
fun AiAssistantScreen(
    messages: List<AiMessage>,
    isThinking: Boolean,
    busyActionId: String?,
    lang: AppLanguage,
    autoSpeak: Boolean = true,
    onToggleAutoSpeak: (Boolean) -> Unit = {},
    onSendMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onConfirmAction: (String, AiPendingAction) -> Unit,
    onCancelAction: (String, String) -> Unit,
    onSelectWorker: (String) -> Unit,
    conversations: List<AiConversationRecord> = emptyList(),
    activeConversationId: String = "",
    activeWorkflow: PendingWorkflow? = null,
    onNewConversation: () -> Unit = {},
    onSwitchConversation: (String) -> Unit = {},
    onConfirmUniversalOp: (String, UniversalPendingOp) -> Unit = { _, _ -> },
    onCancelUniversalOp: (String, String) -> Unit = { _, _ -> },
    onClose: (() -> Unit)? = null
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var voiceLang by remember(lang) { mutableStateOf(lang) }
    var isListening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    var lastSpokenMsgId by remember { mutableStateOf(messages.lastOrNull { !it.isUser }?.id) }
    var ttsRef by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        speakingMessageId = utteranceId
                    }
                    override fun onDone(utteranceId: String?) {
                        if (speakingMessageId == utteranceId) speakingMessageId = null
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (speakingMessageId == utteranceId) speakingMessageId = null
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (speakingMessageId == utteranceId) speakingMessageId = null
                    }
                })
                ttsReady = true
            }
        }
        ttsRef = engine
        onDispose {
            try {
                engine.stop()
                engine.shutdown()
            } catch (_: Exception) {}
            ttsRef = null
            ttsReady = false
            speakingMessageId = null
        }
    }

    fun stopSpeaking() {
        try { ttsRef?.stop() } catch (_: Exception) {}
        speakingMessageId = null
    }

    fun speakMessage(msg: AiMessage) {
        val tts = ttsRef
        if (tts == null || !ttsReady) {
            voiceError = "Text-to-Speech engine is initializing..."
            return
        }
        val clean = AiSpeechHelper.cleanTextForSpeech(msg.content)
        if (clean.isBlank()) return
        val targetLocale = AiSpeechHelper.localeForLanguage(voiceLang)
        val langResult = tts.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(AiSpeechHelper.localeForLanguage(AppLanguage.EN))
        }
        tts.setSpeechRate(0.95f)
        speakingMessageId = msg.id
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, msg.id)
    }

    // Automatically speak newly arrived AI replies when Auto-Speak is enabled
    LaunchedEffect(messages.size, ttsReady, autoSpeak) {
        val latest = messages.lastOrNull() ?: return@LaunchedEffect
        if (!latest.isUser && !latest.isError && latest.id != lastSpokenMsgId) {
            lastSpokenMsgId = latest.id
            if (autoSpeak && ttsReady) {
                speakMessage(latest)
            }
        }
    }

    val speechRecognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { isListening = true; voiceError = null }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { isListening = false }
            override fun onError(error: Int) { isListening = false; voiceError = tr(lang, "aiMicNoSpeech") }
            override fun onResults(results: Bundle?) {
                isListening = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    input = if (input.isBlank()) spoken else "$input $spoken"
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose {
            try { speechRecognizer?.destroy() } catch (_: Exception) {}
        }
    }

    fun startListening() {
        stopSpeaking()
        val sr = speechRecognizer ?: run { voiceError = tr(lang, "aiMicUnsupported"); return }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLang.speechLocale)
        }
        try { sr.startListening(intent) } catch (_: Exception) { voiceError = tr(lang, "aiMicUnsupported") }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else voiceError = tr(lang, "aiMicDenied")
    }

    var dismissedWorkflowToastKey by remember(activeConversationId) { mutableStateOf<String?>(null) }
    var activeErrorBanner by remember(activeConversationId) { mutableStateOf<Pair<String, String>?>(null) }
    var lastSeenErrorMsgId by remember(activeConversationId) {
        mutableStateOf(messages.lastOrNull { !it.isUser && it.isError }?.id)
    }

    LaunchedEffect(messages.size, activeConversationId) {
        val latest = messages.lastOrNull()
        if (latest != null && !latest.isUser && latest.isError && latest.id != lastSeenErrorMsgId) {
            lastSeenErrorMsgId = latest.id
            activeErrorBanner = latest.id to latest.content
        } else if (latest != null && !latest.isError && activeErrorBanner != null) {
            activeErrorBanner = null
        }
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val topToast = remember(voiceError, activeErrorBanner, activeWorkflow, dismissedWorkflowToastKey) {
        when {
            !voiceError.isNullOrBlank() -> AiFloatingToastState(
                isError = true,
                title = null,
                body = voiceError!!,
                onDismiss = { voiceError = null }
            )
            activeErrorBanner != null -> AiFloatingToastState(
                isError = true,
                title = null,
                body = activeErrorBanner!!.second,
                onDismiss = { activeErrorBanner = null }
            )
            activeWorkflow != null -> {
                val wfKey = "${activeWorkflow.workflowId}:${activeWorkflow.activeDependencyIndex}"
                if (dismissedWorkflowToastKey == wfKey) {
                    null
                } else {
                    val (wfTitle, wfBody) = WorkflowDependencyKind.formatWorkflowWarning(activeWorkflow)
                    AiFloatingToastState(
                        isError = false,
                        title = wfTitle,
                        body = wfBody,
                        onDismiss = { dismissedWorkflowToastKey = wfKey }
                    )
                }
            }
            else -> null
        }
    }

    val rootModifier = if (onClose != null) {
        Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    } else {
        Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .imePadding()
    }

    Box(modifier = rootModifier) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Header strip
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(Forest800),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Gold300, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tr(lang, "aiAccountantTitle"),
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            tr(lang, "aiSafetyNote"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val next = !autoSpeak
                            if (!next) stopSpeaking()
                            onToggleAutoSpeak(next)
                        },
                        modifier = Modifier.testTag("ai_autospeak_toggle")
                    ) {
                        Icon(
                            imageVector = if (autoSpeak) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = if (autoSpeak) "Mute AI voice replies" else "Enable AI voice replies",
                            tint = if (autoSpeak) palette.forestPrimary else palette.muted
                        )
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                stopSpeaking()
                                onClearChat()
                            },
                            modifier = Modifier.testTag("ai_clear_chat")
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = tr(lang, "aiClearChat"), tint = palette.muted)
                        }
                    }
                    if (onClose != null) {
                        IconButton(
                            onClick = {
                                stopSpeaking()
                                onClose()
                            },
                            modifier = Modifier.testTag("ai_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr(lang, "close"),
                                tint = palette.ink
                            )
                        }
                    }
                }
            }
        }

        // Persistent conversation switcher + New Chat chip
        Surface(
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "new_chat_chip") {
                    FilterChip(
                        selected = false,
                        onClick = {
                            stopSpeaking()
                            onNewConversation()
                        },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(ApmcStrings.tr(lang, "newChat"), maxLines = 1) },
                        modifier = Modifier.testTag("ai_new_chat_chip")
                    )
                }
                items(conversations.take(15), key = { it.id }) { conv ->
                    val isSelected = conv.id == activeConversationId
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            stopSpeaking()
                            onSwitchConversation(conv.id)
                        },
                        label = {
                            Text(
                                text = conv.title.ifBlank { ApmcStrings.tr(lang, "chat") }.take(24),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("ai_conv_chip_${conv.id}")
                    )
                }
            }
        }

        // Messages list (warnings/errors float cleanly at top instead of sticking inside header)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr(lang, "aiAccountantSubtitle"), style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                                Text(tr(lang, "aiAccountantWelcome"), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                            }
                        }
                        val prompts = listOf(
                            "Show total pending balance and top 5 workers",
                            "Show all workers with no payment this month",
                            "Compare this month vs last month totals",
                            "Generate an outstanding balance PDF report",
                            "Add a new worker named Rahul from Morbi",
                            "Create an encrypted backup right now",
                            "મોરબી ગામના બધા કારીગરોની બાકી બતાવો",
                            "आज की कुल क्रेडिट, डेबिट और पेमेंट रिपोर्ट दिखाओ"
                        )
                        prompts.forEach { p ->
                            Surface(
                                onClick = { onSendMessage(p) },
                                shape = RoundedCornerShape(12.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = p,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.forestPrimary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                                )
                            }
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                AiMessageBubble(
                    msg = msg,
                    lang = lang,
                    busyActionId = busyActionId,
                    isSpeaking = speakingMessageId == msg.id,
                    onToggleSpeak = {
                        if (speakingMessageId == msg.id) stopSpeaking() else speakMessage(msg)
                    },
                    onPickChoice = { choice -> onSendMessage("Use worker ${choice.fullName} (${choice.workerCode})") },
                    onConfirmAction = { act -> onConfirmAction(msg.id, act) },
                    onCancelAction = { actId -> onCancelAction(msg.id, actId) },
                    onConfirmUniversalOp = { op -> onConfirmUniversalOp(msg.id, op) },
                    onCancelUniversalOp = { opId -> onCancelUniversalOp(msg.id, opId) },
                    onSelectWorker = onSelectWorker
                )
            }

            if (isThinking) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.forestPrimary)
                        Text(tr(lang, "aiThinkingTools"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    }
                }
            }
        }

        // Voice Language Selector + Error Hint + Input Bar
        Surface(color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr(lang, "aiVoiceLang") + ":", style = MaterialTheme.typography.labelSmall, color = palette.subtle)
                    AppLanguage.entries.forEach { l ->
                        FilterChip(
                            selected = voiceLang == l,
                            onClick = { voiceLang = l },
                            label = { Text(l.shortLabel, fontSize = 11.sp) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            if (isListening) {
                                speechRecognizer?.stopListening()
                                isListening = false
                            } else {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (granted) startListening() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.testTag("ai_mic_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = if (isListening) tr(lang, "aiMicStop") else tr(lang, "aiMicStart"),
                            tint = if (isListening) palette.danger else palette.forestPrimary
                        )
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text(tr(lang, "aiAccountantPlaceholder"), maxLines = 1) },
                        singleLine = false,
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Default
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.forestPrimary,
                            unfocusedBorderColor = palette.border
                        ),
                        modifier = Modifier.weight(1f).testTag("ai_message_input")
                    )
                    Surface(
                        onClick = {
                            if (input.isNotBlank() && !isThinking) {
                                val msg = input
                                input = ""
                                onSendMessage(msg)
                            }
                        },
                        shape = CircleShape,
                        color = if (input.isNotBlank() && !isThinking) Forest800 else palette.border,
                        modifier = Modifier.size(48.dp).testTag("ai_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = tr(lang, "aiSendBtn"),
                                tint = if (input.isNotBlank() && !isThinking) Gold300 else palette.muted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

        // Floating dismissible top toast for warnings (amber) & errors (red)
        AnimatedVisibility(
            visible = topToast != null,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(2f)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("ai_floating_top_toast")
        ) {
            topToast?.let { toast ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (toast.isError) palette.dangerBg else palette.goldSoft,
                    border = BorderStroke(
                        1.dp,
                        if (toast.isError) palette.danger.copy(alpha = 0.55f) else Gold400
                    ),
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (toast.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (toast.isError) palette.danger else palette.goldText,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (!toast.title.isNullOrBlank()) {
                                Text(
                                    text = toast.title,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (toast.isError) palette.danger else palette.goldText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = toast.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (toast.isError) palette.danger else palette.ink,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = toast.onDismiss,
                            modifier = Modifier.testTag("ai_floating_toast_close")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr(lang, "close"),
                                tint = if (toast.isError) palette.danger else palette.goldText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiMessageBubble(
    msg: AiMessage,
    lang: AppLanguage,
    busyActionId: String?,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onPickChoice: (com.example.data.model.AiWorkerChoice) -> Unit,
    onConfirmAction: (AiPendingAction) -> Unit,
    onCancelAction: (String) -> Unit,
    onConfirmUniversalOp: (UniversalPendingOp) -> Unit,
    onCancelUniversalOp: (String) -> Unit,
    onSelectWorker: (String) -> Unit
) {
    val palette = LocalBrandPalette.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(msg.id) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    Column(
        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (msg.isUser) 16.dp else 4.dp,
                bottomEnd = if (msg.isUser) 4.dp else 16.dp
            ),
            color = when {
                msg.isUser -> Forest800
                msg.isError -> palette.dangerBg
                else -> palette.surface
            },
            border = if (msg.isUser) null else BorderStroke(1.dp, if (msg.isError) palette.danger.copy(alpha = 0.3f) else palette.border),
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val bodyColor = when {
                    msg.isUser -> LightCanvas
                    msg.isError -> palette.danger
                    else -> palette.ink
                }
                val selectionColors = remember(msg.isUser, palette.forestPrimary) {
                    if (msg.isUser) {
                        TextSelectionColors(
                            handleColor = Gold300,
                            backgroundColor = Gold300.copy(alpha = 0.28f)
                        )
                    } else {
                        TextSelectionColors(
                            handleColor = palette.forestPrimary,
                            backgroundColor = palette.forestPrimary.copy(alpha = 0.20f)
                        )
                    }
                }
                CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
                    SelectionContainer {
                        if (msg.isUser) {
                            Text(
                                text = msg.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = bodyColor
                            )
                        } else {
                            val formattedContent = remember(msg.content, palette.forestSoft, palette.forestPrimary) {
                                buildMarkdownAnnotatedString(
                                    raw = msg.content,
                                    codeBackground = palette.forestSoft,
                                    codeForeground = palette.forestPrimary
                                )
                            }
                            Text(
                                text = formattedContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = bodyColor
                            )
                        }
                    }
                }
                if (msg.toolTrace.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(msg.toolTrace) { tool ->
                            Surface(color = palette.forestSoft, shape = RoundedCornerShape(6.dp)) {
                                Text(tool, fontFamily = IbmPlexMonoFamily, fontSize = 10.sp, color = palette.forestPrimary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = listOfNotNull(msg.dataPeriod, msg.timestamp).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (msg.isUser) Gold300 else palette.subtle
                        )
                        val syncIcon = when (msg.syncStatus) {
                            AiMessageSyncStatus.PENDING -> Icons.Rounded.CloudQueue
                            AiMessageSyncStatus.FAILED -> Icons.Rounded.ErrorOutline
                            AiMessageSyncStatus.SYNCED -> Icons.Rounded.CloudDone
                        }
                        val syncTint = when {
                            msg.syncStatus == AiMessageSyncStatus.FAILED -> palette.danger
                            msg.syncStatus == AiMessageSyncStatus.PENDING -> if (msg.isUser) Gold300 else palette.goldText
                            else -> if (msg.isUser) Gold300.copy(alpha = 0.7f) else palette.subtle
                        }
                        val syncLabel = when (msg.syncStatus) {
                            AiMessageSyncStatus.PENDING -> "Pending"
                            AiMessageSyncStatus.FAILED -> "Failed"
                            AiMessageSyncStatus.SYNCED -> "Synced"
                        }
                        Icon(
                            imageVector = syncIcon,
                            contentDescription = "Message sync status: $syncLabel",
                            tint = syncTint,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (copied) {
                            Text(
                                text = ApmcStrings.tr(lang, "copied"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = if (msg.isUser) Gold300 else palette.credit,
                                modifier = Modifier.padding(end = 2.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(msg.content))
                                copied = true
                            },
                            modifier = Modifier.testTag("ai_msg_copy_btn")
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = ApmcStrings.tr(lang, "copyMessage"),
                                tint = if (copied) {
                                    if (msg.isUser) Gold300 else palette.credit
                                } else {
                                    if (msg.isUser) Gold300.copy(alpha = 0.85f) else palette.muted
                                },
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (!msg.isUser && !msg.isError) {
                            IconButton(
                                onClick = onToggleSpeak,
                                modifier = Modifier.testTag("ai_msg_speak_btn")
                            ) {
                                Icon(
                                    imageVector = if (isSpeaking) Icons.Rounded.StopCircle else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isSpeaking) "Stop speaking" else "Listen to answer",
                                    tint = if (isSpeaking) palette.danger else palette.forestPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Disambiguation Worker Choice Chips
        if (msg.workerChoices.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            if (!msg.choicePrompt.isNullOrBlank()) {
                Text(msg.choicePrompt, style = MaterialTheme.typography.labelSmall, color = palette.muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                msg.workerChoices.forEach { c ->
                    Surface(
                        onClick = { onPickChoice(c) },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.forestPrimary.copy(alpha = 0.4f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.widthIn(min = 240.dp, max = 320.dp).padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column {
                                Text("${c.fullName} (${c.workerCode})", style = MaterialTheme.typography.labelMedium, color = palette.ink)
                                Text(c.village, style = MaterialTheme.typography.labelSmall, color = palette.muted)
                            }
                            BalanceText(c.currentBalancePaise, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // Interactive Confirmation Action Cards (All 13 legacy worker types)
        msg.pendingActions.forEach { act ->
            Spacer(modifier = Modifier.height(8.dp))
            AiActionCardView(
                action = act,
                lang = lang,
                isBusy = busyActionId == act.actionId,
                onConfirm = { onConfirmAction(act) },
                onCancel = { onCancelAction(act.actionId) },
                onSelectWorker = onSelectWorker
            )
        }

        // Universal APMC Confirmation Cards (10-min expiry, idempotent, workflow-aware)
        msg.universalOps.forEach { op ->
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth().padding(end = 12.dp)) {
                UniversalConfirmCard(
                    op = op,
                    lang = lang,
                    busy = busyActionId == op.operationId,
                    onConfirm = { onConfirmUniversalOp(op) },
                    onCancel = { onCancelUniversalOp(op.operationId) }
                )
            }
        }
    }
}

@Composable
private fun AiActionCardView(
    action: AiPendingAction,
    lang: AppLanguage,
    isBusy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onSelectWorker: (String) -> Unit
) {
    val palette = LocalBrandPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.5.dp, if (action.status == AiActionStatus.PENDING) Gold400 else palette.border),
        modifier = Modifier.fillMaxWidth().padding(end = 12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (action) {
                is AiPendingAction.AddTransactions -> {
                    Text("Confirm New Entry (${action.items.size})", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    action.items.forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.workerName, style = MaterialTheme.typography.labelMedium, color = palette.ink)
                                    TxTypeBadge(item.type, lang)
                                }
                                Text("${MoneyUtil.formatDateDDMMYYYY(item.date)} • ${item.description}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            BalanceText(item.amountPaise, fontSize = 14.sp)
                        }
                        Text(
                            text = "Balance: ${MoneyUtil.formatINR(item.currentBalancePaise)} → ${MoneyUtil.formatINR(item.projectedBalancePaise)}",
                            fontFamily = IbmPlexMonoFamily,
                            fontSize = 11.sp,
                            color = palette.subtle
                        )
                    }
                }

                is AiPendingAction.EditTransaction -> {
                    Text("Confirm Edit (${action.txCode})", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    Text("${action.workerName}: ${MoneyUtil.formatINR(action.beforeAmountPaise)} → ${MoneyUtil.formatINR(action.afterAmountPaise)}", fontFamily = IbmPlexMonoFamily, fontSize = 13.sp, color = palette.ink)
                    Text("Description: ${action.afterDescription}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    Text(
                        "Balance: ${MoneyUtil.formatINR(action.currentBalancePaise)} → ${MoneyUtil.formatINR(action.projectedBalancePaise)}",
                        fontFamily = IbmPlexMonoFamily,
                        fontSize = 11.sp,
                        color = palette.subtle
                    )
                }

                is AiPendingAction.ReverseTransaction -> {
                    Text("Confirm Reversal (${action.txCode})", style = MaterialTheme.typography.titleSmall, color = palette.danger)
                    Text("${action.workerName} • ${MoneyUtil.formatINR(action.txAmountPaise)}", fontFamily = IbmPlexMonoFamily, fontSize = 13.sp, color = palette.ink)
                    Text("Reason: ${action.reason}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    Text(
                        "Balance: ${MoneyUtil.formatINR(action.currentBalancePaise)} → ${MoneyUtil.formatINR(action.projectedBalancePaise)}",
                        fontFamily = IbmPlexMonoFamily,
                        fontSize = 11.sp,
                        color = palette.subtle
                    )
                }

                is AiPendingAction.CreateWorker -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                        Text("Confirm New Worker", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    }
                    Text("${action.fullName} • ${action.village}", style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    if (action.mobile.isNotBlank()) Text("Mobile: ${action.mobile}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    Text("Opening Balance: ${MoneyUtil.formatINR(action.openingBalancePaise)} (${action.openingDirection})", fontFamily = IbmPlexMonoFamily, fontSize = 11.sp, color = palette.subtle)
                    if (action.duplicateWarning.isNotBlank()) {
                        Surface(color = palette.goldSoft, shape = RoundedCornerShape(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().padding(8.dp)
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = palette.goldText, modifier = Modifier.size(16.dp))
                                Text(action.duplicateWarning, style = MaterialTheme.typography.labelSmall, color = palette.goldText)
                            }
                        }
                    }
                }

                is AiPendingAction.UpdateWorker -> {
                    Text("Confirm Worker Update (${action.workerCode})", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    Text(action.workerName, style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    action.fieldChangesSummary.forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    }
                }

                is AiPendingAction.ToggleWorkerStatus -> {
                    Text(
                        if (action.targetStatus == "inactive") "Confirm Deactivate Worker" else "Confirm Reactivate Worker",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (action.targetStatus == "inactive") palette.danger else palette.credit
                    )
                    Text("${action.workerName} (${action.workerCode}): ${action.currentStatus} → ${action.targetStatus}", style = MaterialTheme.typography.bodySmall, color = palette.ink)
                    Text("Current Balance: ${MoneyUtil.formatINR(action.currentBalancePaise)}", fontFamily = IbmPlexMonoFamily, fontSize = 11.sp, color = palette.subtle)
                }

                is AiPendingAction.DeleteWorker -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            if (action.fallbackToDeactivate) Icons.Rounded.Warning else Icons.Rounded.DeleteForever,
                            contentDescription = null,
                            tint = palette.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            if (action.fallbackToDeactivate) "Safe Deactivation (History Protected)" else "Confirm Delete Empty Worker",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.danger
                        )
                    }
                    Text("${action.workerName} (${action.workerCode}) • ${action.village}", style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Text(
                        if (action.fallbackToDeactivate) {
                            "Has ${action.transactionCount} transaction(s). Permanent deletion is blocked to protect financial history — this action will deactivate the worker instead."
                        } else {
                            "0 transactions found. Worker will be permanently removed."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }

                is AiPendingAction.GenerateStatements -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                        Text("Prepare PDF Statement (${action.targets.size})", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    }
                    action.targets.forEach { t ->
                        Text("${t.workerName}: ${MoneyUtil.formatDateDDMMYYYY(t.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(t.endDate)}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    }
                }

                is AiPendingAction.GenerateBusinessReportPdf -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                        Text("Prepare Report PDF", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    }
                    Text(action.title, style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Text(
                        "${MoneyUtil.formatDateDDMMYYYY(action.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(action.endDate)}" +
                            if (action.villageFilter.isNotBlank()) " • Village: ${action.villageFilter}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }

                is AiPendingAction.ShareStatement -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = palette.credit, modifier = Modifier.size(18.dp))
                        Text(
                            if (action.generateAllWorkersReport) "Share Report PDF" else tr(lang, "aiShareWaTitle"),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.credit
                        )
                    }
                    Text(
                        "${action.reportTitle} • ${action.workerName}" +
                            if (action.whatsappNumber.isNotBlank()) " (${action.whatsappNumber})" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.ink
                    )
                    if (action.previewMessage.isNotBlank()) {
                        Surface(color = palette.surfaceElevated, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                action.previewMessage.take(260),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    if (!action.generateAllWorkersReport) {
                        Text("Opens WhatsApp pre-filled — you must tap Send manually to deliver.", style = MaterialTheme.typography.labelSmall, color = palette.subtle)
                    }
                }

                is AiPendingAction.CreateBackup -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                        Text("Confirm Backup Snapshot", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    }
                    Text("${action.workerCount} workers • ${action.txCount} transactions", style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Text(
                        "AES-256-GCM Encrypted: ${if (action.encrypt) "Yes" else "No (Plain JSON)"} • Google Drive Upload: ${if (action.uploadToDrive) "If Authorized" else "Local Only"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }

                is AiPendingAction.RestoreBackup -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                        Text("Confirm Restore Snapshot", style = MaterialTheme.typography.titleSmall, color = palette.danger)
                    }
                    Text("${action.sourceLabel} (v${action.schemaVersion})", style = MaterialTheme.typography.labelMedium, color = palette.ink)
                    Text("${action.workerCount} workers • ${action.txCount} transactions. A pre-restore safety snapshot will be saved first.", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    action.warnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.labelSmall, color = palette.goldText)
                    }
                }

                is AiPendingAction.UpdateSettings -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                        Text("Confirm Settings Change", style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary)
                    }
                    action.changesSummary.forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall, color = palette.ink)
                    }
                }
            }

            if (action.status == AiActionStatus.PENDING) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onConfirm,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).testTag("ai_action_confirm")
                    ) {
                        if (isBusy) CircularProgressIndicator(Modifier.size(16.dp), color = Gold300, strokeWidth = 2.dp)
                        else {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr(lang, "aiConfirmSaveBtn"))
                        }
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("ai_action_cancel")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(ApmcStrings.tr(lang, "cancel"))
                    }
                }
            } else {
                val (col, txt) = when (action.status) {
                    AiActionStatus.SAVED -> palette.credit to (action.savedSummary ?: "Completed")
                    AiActionStatus.CANCELLED -> palette.muted to "Cancelled"
                    AiActionStatus.FAILED -> palette.danger to (action.error ?: "Failed")
                    else -> palette.muted to ""
                }
                Text(txt, style = MaterialTheme.typography.labelMedium, color = col)
            }
        }
    }
}
