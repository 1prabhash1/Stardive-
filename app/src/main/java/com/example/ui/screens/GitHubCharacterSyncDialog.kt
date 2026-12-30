package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GitHubAgentRepository
import com.example.data.GitHubAgentsState
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.launch

@Composable
internal fun GitHubCharacterSyncDialog(
    repoState: GitHubAgentsState,
    onDismiss: () -> Unit,
    onCharacterSynced: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var repoInput by remember(repoState.repoInput) { mutableStateOf(repoState.repoInput) }
    var showRepoGuide by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SolarPalette.CardSurfaceElevated,
        shape = RoundedCornerShape(SOLAR_SETTINGS_CARD_RADIUS),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SolarIconBadge(
                    icon = Icons.Rounded.CloudDownload,
                    accent = SolarPalette.SolarOrange,
                    size = 38.dp,
                    iconSize = 20.dp,
                )
                Column {
                    Text(
                        text = "GitHub Characters",
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = SolarPalette.TextWhite,
                    )
                    Text(
                        text = "Fetch 3D companion sprites from a repo",
                        style = MaterialTheme.typography.bodySmall,
                        color = SolarPalette.TextWarmMuted,
                    )
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = repoInput,
                    onValueChange = { repoInput = it },
                    singleLine = true,
                    label = { Text("GitHub repo or characters.json URL") },
                    placeholder = { Text("owner/repo or https://github.com/owner/repo") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SolarPalette.SolarOrange,
                        unfocusedBorderColor = SolarPalette.CardBorder,
                        focusedLabelColor = SolarPalette.AmberGlow,
                        unfocusedLabelColor = SolarPalette.TextWarmMuted,
                        focusedTextColor = SolarPalette.TextWhite,
                        unfocusedTextColor = SolarPalette.TextWhite,
                        cursorColor = SolarPalette.SolarOrange,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("github_repo_input"),
                )

                Button(
                    onClick = {
                        scope.launch {
                            val res = GitHubAgentRepository.syncFromGitHub(context, repoInput)
                            res.getOrNull()?.firstOrNull()?.let { firstSynced ->
                                onCharacterSynced(firstSynced.id)
                            }
                        }
                    },
                    enabled = !repoState.isSyncing && repoInput.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SolarPalette.SolarOrange,
                        contentColor = Color(0xFF0A0602),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("github_fetch_submit_button"),
                ) {
                    if (repoState.isSyncing) {
                        CircularProgressIndicator(
                            color = Color(0xFF0A0602),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Fetching…", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Fetch Characters", fontWeight = FontWeight.Bold)
                    }
                }

                if (!repoState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = repoState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = SolarPalette.CrimsonStop,
                    )
                } else if (!repoState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = repoState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = SolarPalette.ReadyGreen,
                    )
                }

                if (repoState.remoteAgents.isNotEmpty()) {
                    Text(
                        text = "Synced Characters (${repoState.remoteAgents.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = SolarPalette.AmberGlow,
                        fontWeight = FontWeight.SemiBold,
                    )
                    repoState.remoteAgents.forEach { agent ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(SolarPalette.VoidBlack.copy(alpha = 0.65f))
                                .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(14.dp))
                                .clickable {
                                    onCharacterSynced(agent.id)
                                    onDismiss()
                                }
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = agent.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SolarPalette.TextWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${agent.sourceRepo} · ${agent.downloadedMoods.size} poses",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SolarPalette.TextWarmMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { GitHubAgentRepository.removeAgent(context, agent.id) },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove ${agent.name}",
                                    tint = SolarPalette.TextDim,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showRepoGuide = !showRepoGuide }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = SolarPalette.AmberGlow,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (showRepoGuide) "Hide GitHub repo structure" else "Where to add files in your repo",
                        style = MaterialTheme.typography.labelMedium,
                        color = SolarPalette.AmberGlow,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (showRepoGuide) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SolarPalette.VoidBlack.copy(alpha = 0.8f))
                            .border(1.dp, SolarPalette.CardBorder, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = "your-repo/\n" +
                                "  characters.json\n" +
                                "  agents/\n" +
                                "    nova/\n" +
                                "      idle.png\n" +
                                "      listening.png\n" +
                                "      thinking.png\n" +
                                "      working_tasks.png\n" +
                                "      speaking.png\n" +
                                "      success.png\n" +
                                "      trying.png",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = SolarPalette.TextWarmMuted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = SolarPalette.SolarOrange, fontWeight = FontWeight.Bold)
            }
        },
    )
}
