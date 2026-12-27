package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.wakeword.WakeWordStore
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

/**
 * Shared wake-word chooser shown in both Zero-Mic Mode and On-Device Custom Phrase Mode.
 * Users can pick from preset/saved wake words, add their own custom words, or remove extras.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomWakeWordsPickerCard(
    activePhrase: String,
    customPhrases: List<String>,
    onSelectPhrase: (String) -> Unit,
    onAddPhrase: (String) -> Unit,
    onRemovePhrase: (String) -> Unit,
    helperNote: String? = null,
) {
    var draft by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    // Keep the currently active phrase first so the user always sees their selection immediately
    val orderedPhrases = remember(customPhrases, activePhrase) {
        val active = customPhrases.firstOrNull { it.equals(activePhrase, ignoreCase = true) }
        if (active != null) {
            listOf(active) + customPhrases.filterNot { it.equals(activePhrase, ignoreCase = true) }
        } else {
            listOf(activePhrase) + customPhrases
        }
    }

    fun submitCustomWord() {
        val clean = draft.trim().replace(Regex("\\s+"), " ").take(WakeWordStore.MAX_PHRASE_LENGTH)
        if (clean.isEmpty()) {
            statusMessage = "Type a wake word or phrase first."
            return
        }
        onAddPhrase(clean)
        draft = ""
        statusMessage = "Selected \"$clean\" as your wake word."
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NeonSectionHeader(title = "Choose Wake Word", accent = HorizonCyan)
        NeonGlassCard(cornerRadius = 20.dp, accent = HorizonCyan) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Active word",
                        style = MaterialTheme.typography.labelMedium,
                        color = StarlightMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(SignalEmerald.copy(alpha = 0.14f))
                            .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = activePhrase,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SignalEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Selectable chips for all saved & preset wake words (selected moved first)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    orderedPhrases.forEachIndexed { idx, word ->
                        val isSelected = word.equals(activePhrase, ignoreCase = true)
                        val canDelete = orderedPhrases.size > 1
                        WakeWordChip(
                            label = word,
                            selected = isSelected,
                            showRemove = canDelete,
                            onClick = {
                                onSelectPhrase(word)
                                statusMessage = "Switched wake word to \"$word\"."
                            },
                            onRemove = {
                                onRemovePhrase(word)
                                statusMessage = "Removed \"$word\"."
                            },
                            testTag = "wake_word_chip_$idx",
                        )
                    }
                }

                // Add a brand-new custom word input + button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(WakeWordStore.MAX_PHRASE_LENGTH) },
                        label = { Text("Add custom word") },
                        placeholder = { Text("e.g. Hey Buddy") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = neonTextFieldColors(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCustomWord() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wake_word_phrase_input"),
                    )
                    Button(
                        onClick = { submitCustomWord() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HorizonCyan,
                            contentColor = DeepSpace,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .testTag("wake_word_save_phrase_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add custom wake word",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Use", fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }

                if (!helperNote.isNullOrBlank()) {
                    Text(
                        text = helperNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }

                AnimatedVisibility(visible = statusMessage != null) {
                    statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WakeWordChip(
    label: String,
    selected: Boolean,
    showRemove: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    testTag: String,
) {
    val accent = if (selected) SignalEmerald else HorizonCyan
    val bg = if (selected) accent.copy(alpha = 0.16f) else DeepSpace
    val borderColor = if (selected) accent.copy(alpha = 0.65f) else BorderSubtle.copy(alpha = 0.8f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = if (showRemove) 0.dp else 12.dp)
            .testTag(testTag),
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Selected",
                tint = SignalEmerald,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) StarlightWhite else StarlightMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showRemove) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("${testTag}_remove"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove $label",
                    tint = StarlightMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}
