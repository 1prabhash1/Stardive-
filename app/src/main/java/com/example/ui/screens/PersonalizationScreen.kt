package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ContactPhone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.personalization.PersonalCategory
import com.example.core.personalization.PersonalInfoItem
import com.example.core.personalization.PersonalizationStore
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PersonalizationScreen(
    onBack: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onAddItem: (label: String, value: String, category: PersonalCategory) -> Unit,
    onUpdateItem: (id: String, label: String, value: String, category: PersonalCategory) -> Unit,
    onDeleteItem: (id: String) -> Unit,
    onClearAll: () -> Unit,
) {
    val context = LocalContext.current
    val config by PersonalizationStore.state.collectAsState()

    var showAddDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<PersonalInfoItem?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        PersonalizationStore.load(context)
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.personalization_screen_title),
                subtitle = if (config.enabled) {
                    "On · AI asks before using details"
                } else {
                    "Off · Nothing shared with AI"
                },
                onBack = onBack,
                backTestTag = "personalization_back_button",
                actions = {
                    IconButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("personalization_add_top_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add personal detail",
                            tint = HorizonCyan,
                        )
                    }
                },
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 600.dp)
                    .fillMaxWidth(),
            ) {
                // Master toggle card
                item {
                    val accent = if (config.enabled) SignalEmerald else HorizonCyan
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = accent,
                        highlighted = config.enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ScrollableRectMinHeight)
                                .clickable { onSetEnabled(!config.enabled) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(accent.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Use Personalization",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StarlightWhite,
                                )
                                Text(
                                    text = if (config.enabled) {
                                        "AI may reference saved info after asking you first."
                                    } else {
                                        "Off · Saved details are never sent to the AI."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (config.enabled) SignalEmerald else StarlightMuted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StardiveSliderSwitch(
                                checked = config.enabled,
                                onCheckedChange = onSetEnabled,
                                checkedAccent = SignalEmerald,
                                modifier = Modifier.testTag("personalization_master_switch"),
                            )
                        }
                    }
                }

                // Consent-first privacy note
                item {
                    NeonGlassCard(
                        cornerRadius = 18.dp,
                        accent = AuroraIndigo,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = AuroraIndigo,
                                modifier = Modifier.size(18.dp).padding(top = 2.dp),
                            )
                            Text(
                                text = "Saved strictly on this device. Whenever the AI wants to use your name or any detail for a task or form, it must ask for your permission first. You can view, edit, or delete anything here anytime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                            )
                        }
                    }
                }

                // Saved Details header + Clear action
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NeonSectionHeader(
                            title = "Saved Details (${config.items.size})",
                            accent = NeonBlue,
                        )
                        if (config.items.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearConfirm = true },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("personalization_clear_all_button"),
                            ) {
                                Text("Clear all", color = SignalCrimson)
                            }
                        }
                    }
                }

                if (config.items.isEmpty()) {
                    item {
                        NeonGlassCard(cornerRadius = 18.dp, accent = NeonBlue) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = StarlightMuted,
                                    modifier = Modifier.size(28.dp),
                                )
                                Text(
                                    text = "No personal details saved yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StarlightWhite,
                                )
                                Text(
                                    text = "Add your name, preferred language, city, email, or other details so Stardive can ask and fill them for future tasks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StarlightMuted,
                                )
                                Button(
                                    onClick = { showAddDialog = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = HorizonCyan,
                                        contentColor = DeepSpace,
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("personalization_add_empty_button"),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Detail", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                } else {
                    items(items = config.items, key = { it.id }) { item ->
                        PersonalDetailCard(
                            item = item,
                            onEdit = { editingItem = item },
                            onDelete = { onDeleteItem(item.id) },
                        )
                    }

                    item {
                        OutlinedButton(
                            onClick = { showAddDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = HorizonCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("personalization_add_bottom_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add another detail")
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        PersonalDetailEditorDialog(
            title = "Add Personal Detail",
            initialLabel = "",
            initialValue = "",
            initialCategory = PersonalCategory.IDENTITY,
            onDismiss = { showAddDialog = false },
            onSave = { label, value, cat ->
                onAddItem(label, value, cat)
                showAddDialog = false
            },
        )
    }

    editingItem?.let { item ->
        PersonalDetailEditorDialog(
            title = "Edit Personal Detail",
            initialLabel = item.label,
            initialValue = item.value,
            initialCategory = item.category,
            onDismiss = { editingItem = null },
            onSave = { label, value, cat ->
                onUpdateItem(item.id, label, value, cat)
                editingItem = null
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(18.dp),
            title = { Text("Delete all personal details?", color = StarlightWhite) },
            text = {
                Text(
                    "This removes all saved personalization items from this device.",
                    color = StarlightMuted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAll()
                        showClearConfirm = false
                    },
                    modifier = Modifier.testTag("personalization_confirm_clear_button"),
                ) {
                    Text("Delete all", color = SignalCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = StarlightMuted)
                }
            },
        )
    }
}

@Composable
private fun PersonalDetailCard(
    item: PersonalInfoItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val (icon, accent) = categoryStyle(item.category)
    val dateLabel = remember(item.updatedAtMs) {
        if (item.updatedAtMs <= 0L) "" else {
            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(item.updatedAtMs))
        }
    }

    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ScrollableRectMinHeight)
                .clickable(onClick = onEdit)
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                .testTag("personalization_item_${item.id}"),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(accent.copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (dateLabel.isNotEmpty()) "${item.label} · ${item.category.label} · $dateLabel"
                    else "${item.label} · ${item.category.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.value,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = StarlightWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.testTag("personalization_edit_${item.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit ${item.label}",
                    tint = HorizonCyan,
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("personalization_delete_${item.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete ${item.label}",
                    tint = SignalCrimson.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonalDetailEditorDialog(
    title: String,
    initialLabel: String,
    initialValue: String,
    initialCategory: PersonalCategory,
    onDismiss: () -> Unit,
    onSave: (label: String, value: String, category: PersonalCategory) -> Unit,
) {
    var label by remember { mutableStateOf(initialLabel) }
    var value by remember { mutableStateOf(initialValue) }
    var category by remember { mutableStateOf(initialCategory) }
    val canSave = label.trim().isNotEmpty() && value.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        shape = RoundedCornerShape(18.dp),
        title = { Text(title, color = StarlightWhite) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (initialLabel.isEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        PersonalizationStore.SUGGESTED_LABELS.forEach { (preset, presetCat) ->
                            SuggestedLabelChip(
                                preset = preset,
                                selected = label.equals(preset, ignoreCase = true),
                                onClick = {
                                    label = preset
                                    category = presetCat
                                },
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PersonalCategory.entries.forEach { cat ->
                        val active = category == cat
                        val (_, accent) = categoryStyle(cat)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) accent.copy(alpha = 0.2f) else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (active) accent else BorderSubtle,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { category = cat }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = cat.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) accent else StarlightMuted,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(PersonalizationStore.MAX_LABEL_LEN) },
                    label = { Text("Label") },
                    placeholder = { Text("e.g. Name, City, Email") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = neonTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personalization_label_input"),
                )

                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(PersonalizationStore.MAX_VALUE_LEN) },
                    label = { Text("Value") },
                    placeholder = { Text("What should Stardive remember?") },
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    colors = neonTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personalization_value_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(label.trim(), value.trim(), category) },
                enabled = canSave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = HorizonCyan,
                    contentColor = DeepSpace,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("personalization_save_dialog_button"),
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Cancel", color = StarlightMuted)
            }
        },
    )
}

private fun categoryStyle(category: PersonalCategory): Pair<ImageVector, Color> = when (category) {
    PersonalCategory.IDENTITY -> Icons.Rounded.Badge to HorizonCyan
    PersonalCategory.CONTACT -> Icons.Rounded.ContactPhone to NeonBlue
    PersonalCategory.PREFERENCE -> Icons.Rounded.Tune to AuroraIndigo
    PersonalCategory.OTHER -> Icons.Rounded.Person to SignalEmerald
}

@Composable
private fun SuggestedLabelChip(
    preset: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) HorizonCyan.copy(alpha = 0.2f) else Color.Transparent)
            .border(
                1.dp,
                if (selected) HorizonCyan else BorderSubtle,
                RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = preset,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) HorizonCyan else StarlightMuted,
        )
    }
}

