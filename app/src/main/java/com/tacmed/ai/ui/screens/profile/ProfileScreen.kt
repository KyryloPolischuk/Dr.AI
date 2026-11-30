package com.tacmed.ai.ui.screens.profile

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacmed.ai.R
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.ReminderCommandEntity
import com.tacmed.ai.ui.components.DrAiScreenHeader
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors

private val STANDARD_BLOOD_TYPES = listOf(
    "O(I) Rh+",
    "O(I) Rh-",
    "A(II) Rh+",
    "A(II) Rh-",
    "B(III) Rh+",
    "B(III) Rh-",
    "AB(IV) Rh+",
    "AB(IV) Rh-"
)

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tactical = LocalTacticalColors.current
    val context = LocalContext.current

    var showEditProfileDialog by remember { mutableStateOf(false) }
    var editingReminder by remember { mutableStateOf<ReminderCommandEntity?>(null) }
    var showAddReminderDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        DrAiScreenHeader(
            title = stringResource(id = R.string.profile_title),
            trailingAction = {
                Surface(
                    onClick = { showEditProfileDialog = true },
                    shape = CircleShape,
                    color = tactical.navGlassSurface,
                    border = BorderStroke(1.dp, tactical.navGlassRim),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(id = R.string.profile_edit),
                            tint = tactical.onCanvasPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        )

        uiState.statusMessageUk?.let { statusUk ->
            TacticalGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorderColor = tactical.safeGreen.copy(alpha = 0.65f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusUk,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearStatusMessage) {
                        Text(text = "ОК", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Personal Medical Passport Card
        MedicalPassportCard(profile = uiState.profile)

        // Routine Push Notifications Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Alarm,
                    contentDescription = null,
                    tint = tactical.onCanvasPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.profile_reminders_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tactical.onCanvasPrimary
                )
            }

            Button(
                onClick = { showAddReminderDialog = true },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tactical.criticalAccent,
                    contentColor = tactical.onCriticalAccent
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(id = R.string.profile_add_reminder),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (uiState.reminders.isEmpty()) {
            TacticalGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Немає активних нагадувань. Додайте команду (наприклад, «Вколоти інсулін» або «Випити вітаміни»).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            uiState.reminders.forEach { reminder ->
                ReminderCommandCard(
                    reminder = reminder,
                    onToggle = { enabled -> viewModel.toggleReminder(reminder, enabled) },
                    onEdit = { editingReminder = reminder },
                    onDelete = { viewModel.deleteReminder(reminder) },
                    onTestNotify = { viewModel.triggerTestNotification(context, reminder) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showEditProfileDialog) {
        EditMedicalProfileDialog(
            profile = uiState.profile,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, age, height, weight, blood, allergies, diagnoses, notes ->
                viewModel.saveProfile(name, age, height, weight, blood, allergies, diagnoses, notes)
                showEditProfileDialog = false
            }
        )
    }

    if (showAddReminderDialog || editingReminder != null) {
        ReminderEditorDialog(
            existing = editingReminder,
            onDismiss = {
                showAddReminderDialog = false
                editingReminder = null
            },
            onSave = { title, dosage, hour, minute, repeatDaily ->
                viewModel.saveReminder(
                    existingId = editingReminder?.id,
                    title = title,
                    dosageNote = dosage,
                    hour = hour,
                    minute = minute,
                    repeatDaily = repeatDaily
                )
                showAddReminderDialog = false
                editingReminder = null
            }
        )
    }
}

@Composable
private fun MedicalPassportCard(profile: MedicalProfileEntity) {
    val tactical = LocalTacticalColors.current

    TacticalGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.fullName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Медичний паспорт",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TacticalStatusPill(
                text = profile.bloodType,
                containerColor = tactical.dangerCrimsonContainer,
                contentColor = tactical.dangerCrimson
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BiometricChip(label = "Вік", value = "${profile.age} р.", modifier = Modifier.weight(1f))
            BiometricChip(label = "Зріст", value = "${profile.heightCm} см", modifier = Modifier.weight(1f))
            BiometricChip(label = "Вага", value = "${profile.weightKg} кг", modifier = Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Алергії",
            style = MaterialTheme.typography.labelMedium,
            color = tactical.dangerCrimson
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = profile.allergies.ifBlank { "Алергій не зафіксовано" },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Особливі діагнози",
            style = MaterialTheme.typography.labelMedium,
            color = tactical.warningAmber
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = profile.specialDiagnoses.ifBlank { "Особливих діагнозів не вказано" },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (profile.emergencyNotes.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Примітки для медика",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = profile.emergencyNotes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BiometricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = tactical.nestedCardSurface,
        border = BorderStroke(1.dp, tactical.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ReminderCommandCard(
    reminder: ReminderCommandEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTestNotify: () -> Unit
) {
    val tactical = LocalTacticalColors.current

    TacticalGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentBorderColor = if (reminder.isEnabled) tactical.criticalAccent.copy(alpha = 0.45f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = reminder.formattedTime(),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (reminder.isEnabled) tactical.criticalAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TacticalStatusPill(
                        text = if (reminder.repeatDaily) "ЩОДНЯ" else "РАЗОВО",
                        containerColor = tactical.nestedCardSurface,
                        contentColor = tactical.khakiAccent
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = reminder.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (reminder.dosageNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = reminder.dosageNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Switch(
                checked = reminder.isEnabled,
                onCheckedChange = onToggle
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onTestNotify) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = "Тест", style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Редагувати",
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Видалити",
                    tint = tactical.dangerCrimson,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditMedicalProfileDialog(
    profile: MedicalProfileEntity,
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int, String, String, String, String) -> Unit
) {
    val tactical = LocalTacticalColors.current

    var fullName by remember { mutableStateOf(profile.fullName) }
    var ageText by remember { mutableStateOf(profile.age.toString()) }
    var heightText by remember { mutableStateOf(profile.heightCm.toString()) }
    var weightText by remember { mutableStateOf(profile.weightKg.toString()) }
    var selectedBloodType by remember {
        mutableStateOf(
            if (profile.bloodType in STANDARD_BLOOD_TYPES) profile.bloodType else STANDARD_BLOOD_TYPES.first()
        )
    }
    var bloodMenuExpanded by remember { mutableStateOf(false) }
    var allergies by remember { mutableStateOf(profile.allergies) }
    var diagnoses by remember { mutableStateOf(profile.specialDiagnoses) }
    var notes by remember { mutableStateOf(profile.emergencyNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tactical.dialogSurface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                text = "Редагування профілю",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("ПІБ", maxLines = 1) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Compact single-line numeric fields with strict numeric keyboard
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = ageText,
                        onValueChange = { ageText = it.filter(Char::isDigit).take(3) },
                        label = {
                            Text(
                                text = "Вік",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.84f),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it.filter(Char::isDigit).take(3) },
                        label = {
                            Text(
                                text = "Зріст, см",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.12f),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter(Char::isDigit).take(3) },
                        label = {
                            Text(
                                text = "Вага, кг",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.04f),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                // Material 3 ExposedDropdownMenuBox for standard blood types
                ExposedDropdownMenuBox(
                    expanded = bloodMenuExpanded,
                    onExpandedChange = { bloodMenuExpanded = !bloodMenuExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = selectedBloodType,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Група крові та Rh", maxLines = 1) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = bloodMenuExpanded)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = bloodMenuExpanded,
                        onDismissRequest = { bloodMenuExpanded = false },
                        containerColor = tactical.dialogSurface
                    ) {
                        STANDARD_BLOOD_TYPES.forEach { bloodOption ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = bloodOption,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    selectedBloodType = bloodOption
                                    bloodMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = allergies,
                    onValueChange = { allergies = it },
                    label = { Text("Алергії (через кому)", maxLines = 1) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = diagnoses,
                    onValueChange = { diagnoses = it },
                    label = { Text("Особливі діагнози", maxLines = 1) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Екстрені примітки", maxLines = 1) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        fullName,
                        ageText.toIntOrNull() ?: profile.age,
                        heightText.toIntOrNull() ?: profile.heightCm,
                        weightText.toIntOrNull() ?: profile.weightKg,
                        selectedBloodType,
                        allergies,
                        diagnoses,
                        notes
                    )
                },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderEditorDialog(
    existing: ReminderCommandEntity?,
    onDismiss: () -> Unit,
    onSave: (title: String, dosageNote: String, hour: Int, minute: Int, repeatDaily: Boolean) -> Unit
) {
    val tactical = LocalTacticalColors.current

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var dosageNote by remember { mutableStateOf(existing?.dosageNote ?: "") }
    var hour by remember { mutableIntStateOf(existing?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(existing?.minute ?: 0) }
    var repeatDaily by remember { mutableStateOf(existing?.repeatDaily ?: true) }
    var showTimePickerDialog by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tactical.dialogSurface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                text = if (existing == null) "Нове нагадування" else "Редагувати нагадування",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Назва нагадування", maxLines = 1) },
                    placeholder = { Text("Напр. «Вколоти інсулін»") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dosageNote,
                    onValueChange = { dosageNote = it },
                    label = { Text("Дозування / примітка", maxLines = 1) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Styled tappable time field opening the standard Material 3 24-hour TimePicker
                Surface(
                    onClick = { showTimePickerDialog = true },
                    shape = RoundedCornerShape(16.dp),
                    color = tactical.nestedCardSurface,
                    border = BorderStroke(1.dp, tactical.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = tactical.criticalAccent,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Час сповіщення",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "%02d:%02d".format(hour, minute),
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        TacticalStatusPill(
                            text = "Змінити",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Повторювати щодня",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Switch(checked = repeatDaily, onCheckedChange = { repeatDaily = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, dosageNote, hour, minute, repeatDaily) },
                enabled = title.isNotBlank(),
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

    if (showTimePickerDialog) {
        val timePickerState = rememberTimePickerState(
            initialHour = hour,
            initialMinute = minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            containerColor = tactical.dialogSurface,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(26.dp),
            title = {
                Text(
                    text = "Оберіть час (24 год)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(
                        state = timePickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = tactical.nestedCardSurface,
                            clockDialSelectedContentColor = tactical.onCriticalAccent,
                            clockDialUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                            selectorColor = tactical.criticalAccent,
                            containerColor = tactical.dialogSurface,
                            timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            timeSelectorUnselectedContainerColor = tactical.nestedCardSurface,
                            timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        hour = timePickerState.hour
                        minute = timePickerState.minute
                        showTimePickerDialog = false
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tactical.criticalAccent,
                        contentColor = tactical.onCriticalAccent
                    )
                ) {
                    Text(text = "Обрати", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) {
                    Text(stringResource(id = R.string.profile_cancel))
                }
            }
        )
    }
}
