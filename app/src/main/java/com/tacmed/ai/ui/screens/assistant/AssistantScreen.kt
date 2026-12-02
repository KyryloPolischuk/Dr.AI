package com.tacmed.ai.ui.screens.assistant

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacmed.ai.R
import com.tacmed.ai.domain.ai.DispatchTier
import com.tacmed.ai.domain.safety.MarchEvent
import com.tacmed.ai.ui.components.DrAiLogoMark
import com.tacmed.ai.ui.components.DrAiScreenHeader
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import com.tacmed.ai.ui.widgets.CprMetronomeWidget
import com.tacmed.ai.ui.widgets.InlineMarchTriageWidget
import com.tacmed.ai.ui.widgets.InlinePainAndMedicationWidget
import com.tacmed.ai.ui.widgets.InlineSaveCasualtyCardAction
import com.tacmed.ai.ui.widgets.TourniquetTimerWidget

/**
 * Unified single-stream Dr. AI Assistant screen matching the Figma layout:
 * - Zero top badges ("ОФЛАЙН" / "DD 1380") and zero internal sub-tabs.
 * - Clean centered "Dr. AI" + "Що вас турбує?" landing state when empty.
 * - Dynamic context-triggered inline widgets embedded directly inside AI response cards.
 */
@Composable
fun AssistantScreen(
    viewModel: AssistantViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }

    val voicePromptText = stringResource(id = R.string.assistant_voice_prompt)
    val voiceUnavailableText = stringResource(id = R.string.assistant_voice_unavailable)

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
            }
        }
    }

    val launchVoiceInput: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "uk-UA")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePromptText)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, voiceUnavailableText, Toast.LENGTH_SHORT).show()
        }
    }

    val quickPrompts = remember {
        listOf(
            "Масивна кровотеча",
            "Не дихає / немає пульсу",
            "Проникаюче поранення грудей",
            "Які ліки від болю?",
            "Оцінка M.A.R.C.H.",
            "Термічний опік руки"
        )
    }

    val submitQuery: () -> Unit = {
        val trimmed = inputText.trim()
        if (trimmed.isNotEmpty() && !uiState.isStreaming) {
            viewModel.sendQuery(trimmed)
            inputText = ""
        }
    }

    AnimatedContent(
        targetState = uiState.messages.isEmpty(),
        modifier = modifier.fillMaxSize(),
        label = "assistant_landing_to_stream"
    ) { isLandingEmpty ->
        if (isLandingEmpty) {
            AssistantLandingView(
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
                inputText = inputText,
                onInputChange = { inputText = it },
                onSubmit = submitQuery,
                onVoiceInput = launchVoiceInput,
                onMarchEvent = viewModel::onMarchEvent,
                onRecordTourniquet = viewModel::recordTourniquetApplied,
                onRecordCprCycles = viewModel::recordCprCycles,
                onSaveCard = viewModel::saveCasualtyCardForMessage,
                onResetChat = viewModel::resetConversation
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantLandingView(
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
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        DrAiLogoMark(size = 64.dp)

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(id = R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = tactical.onCanvasPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(28.dp))

        DrAiPillInputBar(
            value = inputText,
            onValueChange = onInputChange,
            onSubmit = onSubmit,
            onVoiceInput = onVoiceInput,
            enabled = true
        )

        Spacer(modifier = Modifier.height(20.dp))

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

@Composable
private fun AssistantConversationView(
    uiState: AssistantUiState,
    inputText: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceInput: () -> Unit,
    onMarchEvent: (MarchEvent) -> Unit,
    onRecordTourniquet: (String, Long) -> Unit,
    onRecordCprCycles: (Int) -> Unit,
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

/**
 * Figma-faithful user symptom bubble: Obsidian/White pill card with Dr. AI cross mark on the left.
 */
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
 * Figma-faithful Dr. AI protocol response card hosting dynamic inline clinical widgets
 * ONLY when contextually triggered by the symptoms or triage progression.
 */
@Composable
private fun AssistantResponseCard(
    message: TriageChatMessage,
    isLatestAssistantMessage: Boolean,
    uiState: AssistantUiState,
    onMarchEvent: (MarchEvent) -> Unit,
    onRecordTourniquet: (String, Long) -> Unit,
    onRecordCprCycles: (Int) -> Unit,
    onSaveCard: () -> Unit
) {
    val tactical = LocalTacticalColors.current

    val accentBorder = when {
        message.wasSafetyOverridden -> tactical.dangerCrimson
        message.tier == DispatchTier.TIER_1_REFLEX -> tactical.dangerCrimson.copy(alpha = 0.75f)
        else -> null
    }

    TacticalGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        accentBorderColor = accentBorder,
        contentPadding = PaddingValues(18.dp)
    ) {
        if (message.tier != null || message.wasSafetyOverridden) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                message.tier?.let { tier ->
                    val latencyText = message.latencyMs?.let { " • %.1f мс".format(it) }.orEmpty()
                    val (bg, fg) = when (tier) {
                        DispatchTier.TIER_1_REFLEX -> tactical.dangerCrimsonContainer to tactical.dangerCrimson
                        DispatchTier.TIER_2_VECTOR -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        DispatchTier.TIER_3_LLM -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    TacticalStatusPill(
                        text = "${tier.labelUk}$latencyText",
                        containerColor = bg,
                        contentColor = fg
                    )
                }

                if (message.wasSafetyOverridden) {
                    TacticalStatusPill(
                        text = "БЛОК БЕЗПЕКИ",
                        containerColor = tactical.dangerCrimsonContainer,
                        contentColor = tactical.dangerCrimson
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = if (message.isStreaming) "${message.textUk} ▌" else message.textUk,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        // === Dynamic Context-Triggered Inline Widgets (only rendered when triggered) ===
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

        if (!message.isStreaming && message.showPainAndMedicationWidget && isLatestAssistantMessage) {
            Spacer(modifier = Modifier.height(16.dp))
            InlinePainAndMedicationWidget(
                painScore = uiState.clinicalState.painScore,
                verdict = uiState.gatekeeperVerdict,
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

/**
 * Figma-faithful rounded pill input bar ("Що вас турбує?") with Dr. AI emblem,
 * offline-friendly Ukrainian voice dictation mic button, and right arrow send CTA.
 */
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
