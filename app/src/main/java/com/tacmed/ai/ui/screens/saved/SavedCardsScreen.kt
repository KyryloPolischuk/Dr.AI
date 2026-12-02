package com.tacmed.ai.ui.screens.saved

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacmed.ai.R
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.ui.components.DrAiLogoMark
import com.tacmed.ai.ui.components.DrAiScreenHeader
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.screens.assistant.AssistantViewModel
import com.tacmed.ai.ui.theme.LocalTacticalColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Dedicated "Збережені" tab displaying locally persisted TCCC Casualty Cards (DD Form 1380).
 * Tapping a card expands a structured patient summary inline with a primary "Відкрити діалог"
 * action that loads the full saved AI dialogue back into the Assistant tab.
 */
@Composable
fun SavedCardsScreen(
    assistantViewModel: AssistantViewModel,
    onNavigateToAssistant: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by assistantViewModel.uiState.collectAsStateWithLifecycle()
    val tactical = LocalTacticalColors.current
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("dd.MM.yyyy • HH:mm").withZone(ZoneId.systemDefault())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        DrAiScreenHeader(title = stringResource(id = R.string.saved_title))

        if (uiState.casualtyCards.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                TacticalGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(24.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        DrAiLogoMark(size = 44.dp)
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(id = R.string.saved_empty_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(id = R.string.saved_empty_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onNavigateToAssistant,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tactical.criticalAccent,
                                contentColor = tactical.onCriticalAccent
                            )
                        ) {
                            Text(
                                text = stringResource(id = R.string.saved_go_to_assistant),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)
            ) {
                items(uiState.casualtyCards, key = { it.id }) { card ->
                    SavedCasualtyCardItem(
                        card = card,
                        formattedDate = timeFormatter.format(Instant.ofEpochMilli(card.timestampEpochMs)),
                        onOpenChat = {
                            assistantViewModel.loadSavedSession(card)
                            onNavigateToAssistant()
                        },
                        onDelete = { assistantViewModel.deleteCasualtyCard(card.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedCasualtyCardItem(
    card: CasualtyCardEntity,
    formattedDate: String,
    onOpenChat: () -> Unit,
    onDelete: () -> Unit
) {
    val tactical = LocalTacticalColors.current
    var expanded by remember(card.id) { mutableStateOf(false) }

    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(24.dp),
        color = tactical.cardSurface,
        shadowElevation = if (tactical.isDark) 4.dp else 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                DrAiLogoMark(size = 28.dp, modifier = Modifier.padding(top = 2.dp))
                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.mechanismOfInjury,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${card.battleRosterNumber} • ${card.casualtyName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = tactical.khakiAccent
                    )
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TacticalStatusPill(
                    text = card.marchStageReached,
                    containerColor = if (card.activeHemorrhage) {
                        tactical.dangerCrimsonContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (card.activeHemorrhage) {
                        tactical.dangerCrimson
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
                TacticalStatusPill(
                    text = "Біль: ${card.painScore}/10",
                    containerColor = tactical.nestedCardSurface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }

            if (card.notes.isNotBlank() && !expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = card.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = tactical.cardBorder)
                    Spacer(modifier = Modifier.height(10.dp))

                    DetailRow(label = "Постраждалий / Позивний", value = "${card.casualtyName} (${card.battleRosterNumber})")
                    DetailRow(label = "Свідомість (AVPU)", value = card.avpuLevel)
                    DetailRow(label = "Локалізація", value = card.injuryLocation)
                    if (card.tourniquetApplied) {
                        DetailRow(
                            label = "Турнікет",
                            value = card.tourniquetLocation ?: "Накладено"
                        )
                    }
                    if (card.chestSealApplied) {
                        DetailRow(label = "Грудна клітка", value = "Наклеєно оклюзійну наліпку")
                    }
                    if (card.cprCyclesCompleted > 0) {
                        DetailRow(label = "Циклів СЛР (30:2)", value = card.cprCyclesCompleted.toString())
                    }
                    if (card.medicationsAdministered.isNotBlank()) {
                        DetailRow(label = "Препарати (CWMP/IFAK)", value = card.medicationsAdministered)
                    }
                    if (card.blockedMedicationsLog.isNotBlank()) {
                        DetailRow(label = "Блокування Gatekeeper", value = card.blockedMedicationsLog)
                    }
                    if (card.notes.isNotBlank()) {
                        DetailRow(label = "Журнал втручань", value = card.notes)
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onOpenChat,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tactical.criticalAccent,
                                contentColor = tactical.onCriticalAccent
                            )
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Chat,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.saved_open_chat),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Видалити картку",
                                tint = tactical.dangerCrimson,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
