package com.tacmed.ai.ui.screens.assistant

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacmed.ai.R
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.domain.ai.DispatchTier
import com.tacmed.ai.domain.ai.InferenceBackendMode
import com.tacmed.ai.domain.safety.RecommendedWidget
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import com.tacmed.ai.ui.widgets.CprMetronomeWidget
import com.tacmed.ai.ui.widgets.TourniquetTimerWidget
import com.tacmed.ai.ui.widgets.TriageFlowScreen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    viewModel: AssistantViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tactical = LocalTacticalColors.current
    var showCasualtyCardsSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        // Tactical Header with Offline Badge & DD Form 1380 Journal Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.MedicalServices,
                        contentDescription = null,
                        tint = tactical.criticalAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                TacticalStatusPill(
                    text = stringResource(id = R.string.status_offline_badge),
                    containerColor = tactical.safeGreenContainer,
                    contentColor = tactical.safeGreen
                )
            }

            Surface(
                onClick = { showCasualtyCardsSheet = true },
                shape = RoundedCornerShape(14.dp),
                color = tactical.glassSurface,
                border = BorderStroke(1.dp, tactical.khakiAccent.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        tint = tactical.khakiAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "DD 1380 (${uiState.casualtyCards.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Sub-mode Switcher: ШІ-Тріаж | M.A.R.C.H. | Інструменти
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            AssistantSubTab.entries.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = uiState.activeSubTab == tab,
                    onClick = { viewModel.selectSubTab(tab) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = AssistantSubTab.entries.size
                    ),
                    label = {
                        Text(
                            text = tab.labelUk,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        AnimatedContent(
            targetState = uiState.activeSubTab,
            modifier = Modifier.weight(1f),
            label = "assistant_subtab_transition"
        ) { activeTab ->
            when (activeTab) {
                AssistantSubTab.CHAT -> AssistantChatPane(
                    uiState = uiState,
                    onSendQuery = viewModel::sendQuery,
                    onOpenWidget = viewModel::openRecommendedWidget
                )

                AssistantSubTab.MARCH_FLOW -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp)
                ) {
                    TriageFlowScreen(
                        clinicalState = uiState.clinicalState,
                        stagePrompt = uiState.stagePrompt,
                        gatekeeperVerdict = uiState.gatekeeperVerdict,
                        onEvent = viewModel::onMarchEvent,
                        onSaveCasualtyCard = viewModel::saveCurrentCasualtyCard,
                        onOpenWidgetTab = viewModel::openRecommendedWidget,
                        lastSavedCardBannerUk = uiState.lastSavedCardBannerUk
                    )
                }

                AssistantSubTab.TOOLS -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TourniquetTimerWidget(
                        initialAppliedAtEpochMs = uiState.clinicalState.tourniquetAppliedAtEpochMs,
                        initialLocation = uiState.clinicalState.tourniquetLocation,
                        onRecordTourniquetApplied = viewModel::recordTourniquetApplied
                    )
                    CprMetronomeWidget(
                        initialCyclesCompleted = uiState.clinicalState.cprCyclesCompleted,
                        onCyclesChanged = viewModel::recordCprCycles
                    )
                }
            }
        }
    }

    if (showCasualtyCardsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCasualtyCardsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CasualtyCardsBottomSheetContent(
                cards = uiState.casualtyCards,
                onDelete = viewModel::deleteCasualtyCard
            )
        }
    }
}

@Composable
private fun AssistantChatPane(
    uiState: AssistantUiState,
    onSendQuery: (String) -> Unit,
    onOpenWidget: (RecommendedWidget) -> Unit
) {
    val tactical = LocalTacticalColors.current
    val listState = rememberLazyListState()
    var inputText by rememberSaveable { mutableStateOf("") }

    val quickChips = remember {
        listOf(
            "Масивна кровотеча",
            "Не дихає / немає пульсу",
            "Проникаюче поранення грудей",
            "Термічний опік руки",
            "Які ліки від болю?",
            "Низький цукор при діабеті"
        )
    }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Quick Tactical Triage Trigger Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickChips.forEach { chipText ->
                AssistChip(
                    onClick = { onSendQuery(chipText) },
                    label = {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = tactical.glassSurface,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.dp, tactical.glassBorder)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Message Stream
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(uiState.messages, key = { it.id }) { msg ->
                ChatMessageCard(
                    message = msg,
                    onOpenWidget = onOpenWidget
                )
            }
        }

        // Bottom Ukrainian Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(id = R.string.assistant_input_placeholder),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                shape = RoundedCornerShape(20.dp),
                maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tactical.criticalAccent,
                    unfocusedBorderColor = tactical.glassBorder,
                    focusedContainerColor = tactical.glassSurface,
                    unfocusedContainerColor = tactical.glassSurface
                )
            )

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = {
                    val trimmed = inputText.trim()
                    if (trimmed.isNotEmpty()) {
                        onSendQuery(trimmed)
                        inputText = ""
                    }
                },
                enabled = inputText.isNotBlank() && !uiState.isStreaming,
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = tactical.criticalAccent,
                    contentColor = tactical.onCriticalAccent
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(id = R.string.assistant_send_cd)
                )
            }
        }
    }
}

@Composable
private fun ChatMessageCard(
    message: TriageChatMessage,
    onOpenWidget: (RecommendedWidget) -> Unit
) {
    val tactical = LocalTacticalColors.current

    if (message.isUser) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, tactical.criticalAccent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(0.84f)
            ) {
                Text(
                    text = message.textUk,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        return
    }

    val borderColor = when {
        message.wasSafetyOverridden -> tactical.dangerCrimson
        message.tier == DispatchTier.TIER_1_REFLEX -> tactical.dangerCrimson.copy(alpha = 0.85f)
        message.tier == DispatchTier.TIER_2_VECTOR -> tactical.criticalAccent.copy(alpha = 0.7f)
        else -> tactical.glassBorder
    }

    TacticalGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentBorderColor = borderColor,
        contentPadding = PaddingValues(14.dp)
    ) {
        // Tier & Latency Telemetry Strip
        if (message.tier != null || message.wasSafetyOverridden) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                message.tier?.let { tier ->
                    val latencyLabel = message.latencyMs?.let { " • %.1f мс".format(it) }.orEmpty()
                    val scoreLabel = message.confidenceScore?.let { " • ${(it * 100).toInt()}%" }.orEmpty()
                    val (bg, fg) = when (tier) {
                        DispatchTier.TIER_1_REFLEX -> tactical.dangerCrimsonContainer to tactical.dangerCrimson
                        DispatchTier.TIER_2_VECTOR -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        DispatchTier.TIER_3_LLM -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    TacticalStatusPill(
                        text = "${tier.labelUk}$latencyLabel$scoreLabel",
                        containerColor = bg,
                        contentColor = fg
                    )
                }

                message.backendMode?.let { mode ->
                    TacticalStatusPill(
                        text = when (mode) {
                            InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM -> "MediaPipe LLM"
                            InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK -> "Локальний RAG-синтез"
                        },
                        containerColor = tactical.glassSurface,
                        contentColor = tactical.khakiAccent
                    )
                }

                if (message.wasSafetyOverridden) {
                    TacticalStatusPill(
                        text = "GATEKEEPER OVERRIDE",
                        containerColor = tactical.dangerCrimsonContainer,
                        contentColor = tactical.dangerCrimson
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        Text(
            text = if (message.isStreaming) "${message.textUk} ▌" else message.textUk,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (message.recommendedWidget != RecommendedWidget.NONE && !message.isStreaming) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onOpenWidget(message.recommendedWidget) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, tactical.criticalAccent)
            ) {
                Icon(
                    imageVector = if (message.tier == DispatchTier.TIER_1_REFLEX) Icons.Rounded.Warning else Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = tactical.criticalAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when (message.recommendedWidget) {
                        RecommendedWidget.TOURNIQUET_TIMER -> "Запустити таймер турнікета"
                        RecommendedWidget.CPR_METRONOME -> "Запустити метроном СЛР 110 уд/хв"
                        RecommendedWidget.PAIN_SLIDER -> "Відкрити шкалу болю та шлюз ліків"
                        RecommendedWidget.DD1380_SUMMARY -> "Відкрити картку DD Form 1380"
                        RecommendedWidget.NONE -> "Відкрити M.A.R.C.H."
                    },
                    color = tactical.criticalAccent
                )
            }
        }
    }
}

@Composable
private fun CasualtyCardsBottomSheetContent(
    cards: List<CasualtyCardEntity>,
    onDelete: (Long) -> Unit
) {
    val tactical = LocalTacticalColors.current
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = stringResource(id = R.string.assistant_dd1380_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (cards.isEmpty()) {
            TacticalGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(id = R.string.assistant_dd1380_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(cards, key = { it.id }) { card ->
                    TacticalGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentBorderColor = if (card.activeHemorrhage) tactical.dangerCrimson.copy(alpha = 0.6f) else tactical.glassBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${card.battleRosterNumber} • ${card.casualtyName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = timeFormatter.format(Instant.ofEpochMilli(card.timestampEpochMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDelete(card.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Видалити картку",
                                    tint = tactical.dangerCrimson
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Етап: ${card.marchStageReached} • AVPU: ${card.avpuLevel} • Біль: ${card.painScore}/10",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (card.tourniquetApplied) {
                            Text(
                                text = "Турнікет: ${card.tourniquetLocation ?: "накладено"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tactical.warningAmber
                            )
                        }
                        if (card.cprCyclesCompleted > 0) {
                            Text(
                                text = "Циклів СЛР (30:2): ${card.cprCyclesCompleted}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tactical.dangerCrimson
                            )
                        }
                        if (card.medicationsAdministered.isNotBlank()) {
                            Text(
                                text = "Препарати: ${card.medicationsAdministered}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tactical.safeGreen
                            )
                        }
                        if (card.blockedMedicationsLog.isNotBlank()) {
                            Text(
                                text = "Аудит Gatekeeper: ${card.blockedMedicationsLog}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tactical.dangerCrimson
                            )
                        }
                    }
                }
            }
        }
    }
}
