package com.tacmed.ai.ui.screens.assistant

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacmed.ai.R
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.ui.components.DrAiLogoMark
import com.tacmed.ai.ui.components.DrAiScreenHeader
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import com.tacmed.ai.ui.widgets.CprMetronomeWidget
import com.tacmed.ai.ui.widgets.InlineClarifyingWidget
import com.tacmed.ai.ui.widgets.InlineMarchTriageWidget
import com.tacmed.ai.ui.widgets.InlinePainAndMedicationWidget
import com.tacmed.ai.ui.widgets.InlineSaveCasualtyCardAction
import com.tacmed.ai.ui.widgets.TourniquetTimerWidget

/**
 * Unified single-stream Dr. AI Assistant screen:
 * - Compact 2-option Patient Context Switcher ("Інша особа" | "Мій профіль").
 * - Clean natural Ukrainian AI responses with zero technical telemetry clutter.
 * - Dynamic inline widgets (Tourniquet, CPR, M.A.R.C.H., ChoiceQuiz, ScaleSlider, contextual Gatekeeper).
 * - Runtime RECORD_AUDIO permission + MIUI-compatible Ukrainian voice input.
 */
@Composable
fun AssistantScreen(
    viewModel: AssistantViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var pendingSaveMessageId by remember { mutableStateOf<Long?>(null) }

    val voicePromptText = stringResource(id = R.string.assistant_voice_prompt)
    val voiceUnavailableText = stringResource(id = R.string.assistant_voice_unavailable)
    val voiceCancelledText = stringResource(id = R.string.assistant_voice_cancelled)
    val micPermissionDeniedText = stringResource(id = R.string.assistant_mic_permission_denied)

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognized = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!recognized.isNullOrEmpty()) {
                inputText = if (inputText.isBlank()) recognized else "${inputText.trim()} $recognized"
            } else {
                Toast.makeText(context, voiceCancelledText, Toast.LENGTH_SHORT).show()
            }
        } else if (result.resultCode == Activity.RESULT_CANCELED) {
            Toast.makeText(context, voiceCancelledText, Toast.LENGTH_SHORT).show()
        }
    }

    val startSpeechRecognizer: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA")
            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePromptText)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, voiceUnavailableText, Toast.LENGTH_SHORT).show()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSpeechRecognizer()
        } else {
            Toast.makeText(context, micPermissionDeniedText, Toast.LENGTH_SHORT).show()
        }
    }

    val launchVoiceInput: () -> Unit = {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMicPermission) {
            startSpeechRecognizer()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val quickPrompts = remember {
        listOf(
            "Масивна кровотеча",
            "Не дихає / немає пульсу",
            "У мене блювота",
            "Висока температура",
            "Які ліки від болю?",
            "Оцінка M.A.R.C.H."
        )
    }

    val submitQuery: () -> Unit = {
        val trimmed = inputText.trim()
        if (trimmed.isNotEmpty() && !uiState.isStreaming) {
            viewModel.sendQuery(trimmed)
            inputText = ""
        }
    }

    val handleSaveCardClick: (Long) -> Unit = { messageId ->
        if (uiState.patientContextMode == PatientContextMode.OTHER_PERSON) {
            pendingSaveMessageId = messageId
        } else {
            viewModel.saveCasualtyCardForMessage(messageId)
        }
    }

    AnimatedContent(
        targetState = uiState.messages.isEmpty(),
        modifier = modifier.fillMaxSize(),
        label = "assistant_landing_to_stream"
    ) { isLandingEmpty ->
        if (isLandingEmpty) {
            AssistantLandingView(
                patientContextMode = uiState.patientContextMode,
                onSelectContextMode = viewModel::selectPatientContext,
                inputText = inputText,
                onInputChange = { inputText = it },
                onSubmit = submitQuery,
                onVoiceInput = launchVoiceInput,
                quickPrompts = quickPrompts,
                onQuickPromptClick = { viewModel.sendQuery(it) }
            )
        } else {
            AssistantConversationView(
                uiState = uiState,
                onSelectContextMode = viewModel::selectPatientContext,
                inputText = inputText,
                onInputChange = { inputText = it },
                onSubmit = submitQuery,
                onVoiceInput = launchVoiceInput,
                onMarchEvent = viewModel::onMarchEvent,
                onRecordTourniquet = viewModel::recordTourniquetApplied,
                onRecordCprCycles = viewModel::recordCprCycles,
                onChoiceClarified = { msgId, _, selection ->
                    viewModel.submitClarification(msgId, selection, isSliderValue = false)
                },
                onSliderClarified = { msgId, _, _, label ->
                    viewModel.submitClarification(msgId, label, isSliderValue = true)
                },
                onSwitchProtocol = viewModel::switchMessageProtocol,
                onSaveCard = handleSaveCardClick,
                onResetChat = viewModel::resetConversation
            )
        }
    }

    // Prompt briefly for casualty callsign/name when saving DD Form 1380 in "Інша особа" mode
    pendingSaveMessageId?.let { targetMsgId ->
        CasualtyNamePromptDialog(
            onDismiss = { pendingSaveMessageId = null },
            onConfirm = { callsign ->
                viewModel.saveCasualtyCardForMessage(targetMsgId, customCasualtyName = callsign)
                pendingSaveMessageId = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PatientContextToggle(
    selectedMode: PatientContextMode,
    onSelectMode: (PatientContextMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth()
    ) {
        PatientContextMode.entries.forEachIndexed { index, mode ->
            val selected = selectedMode == mode
            SegmentedButton(
                selected = selected,
                onClick = { onSelectMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = PatientContextMode.entries.size
                ),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = tactical.cardSurface,
                    activeContentColor = tactical.criticalAccent,
                    inactiveContainerColor = tactical.navGlassSurface.copy(alpha = 0.65f),
                    inactiveContentColor = tactical.onCanvasPrimary,
                    activeBorderColor = tactical.criticalAccent.copy(alpha = 0.65f),
                    inactiveBorderColor = tactical.navGlassRim.copy(alpha = 0.45f)
                ),
                label = {
                    Text(
                        text = mode.labelUk,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantLandingView(
    patientContextMode: PatientContextMode,
    onSelectContextMode: (PatientContextMode) -> Unit,
    inputText: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceInput: () -> Unit,
    quickPrompts: List<String>,
    onQuickPromptClick: (String) -> Unit
) {
    val tactical = LocalTacticalColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(14.dp))

        PatientContextToggle(
            selectedMode = patientContextMode,
            onSelectMode = onSelectContextMode
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            DrAiLogoMark(size = 64.dp)

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(id = R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = tactical.onCanvasPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            DrAiPillInputBar(
                value = inputText,
                onValueChange = onInputChange,
                onSubmit = onSubmit,
                onVoiceInput = onVoiceInput,
                enabled = true
            )

            Spacer(modifier = Modifier.height(18.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { promptUk ->
                    Surface(
                        onClick = { onQuickPromptClick(promptUk) },
                        shape = RoundedCornerShape(50),
                        color = tactical.cardSurface.copy(alpha = if (tactical.isDark) 0.78f else 0.90f),
                        border = BorderStroke(
                            1.dp,
                            if (tactical.isDark) tactical.cardBorder else tactical.cardBorder.copy(alpha = 0.9f)
                        )
                    ) {
                        Text(
                            text = promptUk,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantConversationView(
    uiState: AssistantUiState,
    onSelectContextMode: (PatientContextMode) -> Unit,
    inputText: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceInput: () -> Unit,
    onMarchEvent: (MarchEvent) -> Unit,
    onRecordTourniquet: (String, Long) -> Unit,
    onRecordCprCycles: (Int) -> Unit,
    onChoiceClarified: (messageId: Long, contextId: String, selectionUk: String) -> Unit,
    onSliderClarified: (messageId: Long, contextId: String, value: Float, formattedLabel: String) -> Unit,
    onSwitchProtocol: (messageId: Long, protocolId: String) -> Unit,
    onSaveCard: (Long) -> Unit,
    onResetChat: () -> Unit
) {
    val tactical = LocalTacticalColors.current
    val listState = rememberLazyListState()
    val latestAssistantId = uiState.messages.lastOrNull { !it.isUser }?.id

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        DrAiScreenHeader(
            title = stringResource(id = R.string.app_name),
            trailingAction = {
                Surface(
                    onClick = onResetChat,
                    shape = CircleShape,
                    color = tactical.navGlassSurface,
                    border = BorderStroke(1.dp, tactical.navGlassRim),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(id = R.string.assistant_new_chat_cd),
                            tint = tactical.onCanvasPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        )

        PatientContextToggle(
            selectedMode = uiState.patientContextMode,
            onSelectMode = onSelectContextMode
        )

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp)
        ) {
            items(uiState.messages, key = { it.id }) { message ->
                if (message.isUser) {
                    UserQueryPillCard(textUk = message.textUk)
                } else {
                    AssistantResponseCard(
                        message = message,
                        isLatestAssistantMessage = message.id == latestAssistantId,
                        uiState = uiState,
                        onMarchEvent = onMarchEvent,
                        onRecordTourniquet = onRecordTourniquet,
                        onRecordCprCycles = onRecordCprCycles,
                        onChoiceClarified = { ctxId, selection ->
                            onChoiceClarified(message.id, ctxId, selection)
                        },
                        onSliderClarified = { ctxId, value, label ->
                            onSliderClarified(message.id, ctxId, value, label)
                        },
                        onSwitchProtocol = { targetProtocolId ->
                            onSwitchProtocol(message.id, targetProtocolId)
                        },
                        onSaveCard = { onSaveCard(message.id) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        DrAiPillInputBar(
            value = inputText,
            onValueChange = onInputChange,
            onSubmit = onSubmit,
            onVoiceInput = onVoiceInput,
            enabled = !uiState.isStreaming
        )

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun UserQueryPillCard(textUk: String) {
    TacticalGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DrAiLogoMark(size = 26.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = textUk,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Clean natural Ukrainian Dr. AI response card with zero technical telemetry badges.
 * Embeds only contextually relevant interactive widgets (Tourniquet, CPR, M.A.R.C.H.,
 * Clarifying Choice/Slider widgets, and contextual concise Medication Safety card).
 */
@Composable
private fun AssistantResponseCard(
    message: TriageChatMessage,
    isLatestAssistantMessage: Boolean,
    uiState: AssistantUiState,
    onMarchEvent: (MarchEvent) -> Unit,
    onRecordTourniquet: (String, Long) -> Unit,
    onRecordCprCycles: (Int) -> Unit,
    onChoiceClarified: (contextId: String, selectionUk: String) -> Unit,
    onSliderClarified: (contextId: String, value: Float, formattedLabelUk: String) -> Unit,
    onSwitchProtocol: (protocolId: String) -> Unit,
    onSaveCard: () -> Unit
) {
    val tactical = LocalTacticalColors.current

    val accentBorder = if (message.wasSafetyOverridden) {
        tactical.dangerCrimson
    } else {
        null
    }

    TacticalGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        accentBorderColor = accentBorder,
        contentPadding = PaddingValues(18.dp)
    ) {
        if (message.wasSafetyOverridden) {
            TacticalStatusPill(
                text = "ЗАСТЕРЕЖЕННЯ БЕЗПЕКИ",
                containerColor = tactical.dangerCrimsonContainer,
                contentColor = tactical.dangerCrimson
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (!message.isStreaming && message.alternativeProtocols.isNotEmpty() && !message.protocolTitleUk.isNullOrBlank()) {
            AlternativeProtocolSwitcherRow(
                activeProtocolId = message.protocolId,
                activeProtocolTitleUk = message.protocolTitleUk,
                alternatives = message.alternativeProtocols,
                onSelectProtocol = onSwitchProtocol
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = if (message.isStreaming) "${message.textUk} ▌" else message.textUk,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        // === Dynamic Context-Triggered Inline Widgets ===
        if (!message.isStreaming && message.clarifyingWidget != null) {
            Spacer(modifier = Modifier.height(16.dp))
            InlineClarifyingWidget(
                spec = message.clarifyingWidget,
                answeredSummaryUk = message.clarifyingAnswerSummaryUk,
                onChoiceSelected = onChoiceClarified,
                onSliderConfirmed = onSliderClarified
            )
        }

        if (!message.isStreaming && message.showTourniquetWidget) {
            Spacer(modifier = Modifier.height(16.dp))
            TourniquetTimerWidget(
                initialAppliedAtEpochMs = uiState.clinicalState.tourniquetAppliedAtEpochMs,
                initialLocation = uiState.clinicalState.tourniquetLocation,
                onRecordTourniquetApplied = onRecordTourniquet
            )
        }

        if (!message.isStreaming && message.showCprWidget) {
            Spacer(modifier = Modifier.height(16.dp))
            CprMetronomeWidget(
                initialCyclesCompleted = uiState.clinicalState.cprCyclesCompleted,
                onCyclesChanged = onRecordCprCycles
            )
        }

        if (!message.isStreaming && message.showMarchAssessment && isLatestAssistantMessage) {
            Spacer(modifier = Modifier.height(16.dp))
            InlineMarchTriageWidget(
                clinicalState = uiState.clinicalState,
                stagePrompt = uiState.stagePrompt,
                onEvent = onMarchEvent
            )
        }

        if (!message.isStreaming && (message.showMedicationSafety || message.showPainSlider) && isLatestAssistantMessage) {
            Spacer(modifier = Modifier.height(16.dp))
            InlinePainAndMedicationWidget(
                painScore = uiState.clinicalState.painScore,
                conciseGuidanceUk = uiState.conciseSafetyGuidanceUk,
                hasHardBlock = uiState.gatekeeperVerdict.hasHardBlock,
                showPainSlider = message.showPainSlider,
                onPainScoreChanged = { score -> onMarchEvent(MarchEvent.UpdatePainScore(score)) }
            )
        }

        if (!message.isStreaming && message.showSaveCardAction) {
            Spacer(modifier = Modifier.height(14.dp))
            InlineSaveCasualtyCardAction(
                isSaved = message.isCasualtyCardSaved,
                onSaveClick = onSaveCard
            )
        }
    }
}

@Composable
private fun AlternativeProtocolSwitcherRow(
    activeProtocolId: String?,
    activeProtocolTitleUk: String,
    alternatives: List<com.tacmed.ai.domain.ai.ProtocolAlternativeOption>,
    onSelectProtocol: (String) -> Unit
) {
    val tactical = LocalTacticalColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Інші схожі стани:",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Active protocol chip
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tactical.criticalAccent.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, tactical.criticalAccent.copy(alpha = 0.7f))
            ) {
                Text(
                    text = activeProtocolTitleUk,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tactical.criticalAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }

            // Selectable alternative protocol chips
            alternatives.forEach { alt ->
                Surface(
                    onClick = {
                        if (alt.protocolId != activeProtocolId) {
                            onSelectProtocol(alt.protocolId)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = tactical.nestedCardSurface,
                    border = BorderStroke(1.dp, tactical.cardBorder)
                ) {
                    Text(
                        text = alt.titleUk,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CasualtyNamePromptDialog(
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    val tactical = LocalTacticalColors.current
    var callsign by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tactical.dialogSurface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                text = "Зберегти картку DD 1380",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Вкажіть позивний або ім'я постраждалого (необов'язково):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = callsign,
                    onValueChange = { callsign = it },
                    placeholder = { Text("Невідомий поранений") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(callsign.takeIf { it.isNotBlank() }) },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tactical.criticalAccent,
                    contentColor = tactical.onCriticalAccent
                )
            ) {
                Text(
                    text = stringResource(id = R.string.profile_save),
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(id = R.string.profile_cancel))
            }
        }
    )
}

@Composable
private fun DrAiPillInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceInput: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = tactical.cardSurface,
        border = BorderStroke(
            1.dp,
            if (tactical.isDark) tactical.cardBorder else tactical.cardBorder.copy(alpha = 0.85f)
        ),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DrAiLogoMark(size = 24.dp)

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(id = R.string.assistant_input_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(tactical.criticalAccent),
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            IconButton(
                onClick = onVoiceInput,
                enabled = enabled,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(id = R.string.assistant_voice_input_cd),
                    tint = if (enabled) tactical.khakiAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(
                onClick = onSubmit,
                enabled = enabled && value.isNotBlank(),
                modifier = Modifier.size(42.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = stringResource(id = R.string.assistant_send_cd),
                    tint = if (value.isNotBlank() && enabled) {
                        tactical.criticalAccent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
