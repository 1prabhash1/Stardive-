package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.actionmodels.ActionChoice
import com.example.data.ActionCatalog
import com.example.data.ProviderEndpoint
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.NeonSelectedCheckmark
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

@Composable
fun ProviderPickerScreen(
    catalog: ActionCatalog,
    choice: ActionChoice,
    onBack: () -> Unit,
) {
    val routing by catalog.routing.collectAsState()
    val overrides by catalog.providerOverrides.collectAsState()
    val selectedTag = overrides[choice.primaryId]

    var endpoints by remember { mutableStateOf<List<ProviderEndpoint>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        loading = true
        endpoints = catalog.fetchEndpoints(choice.primaryId)
        loading = false
    }

    LaunchedEffect(choice.primaryId) { load() }

    val visible = endpoints.filter {
        query.isBlank() || "${it.name} ${it.id} ${it.tier}".contains(query, ignoreCase = true)
    }

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Provider",
                subtitle = if (loading) "Loading endpoints…" else "${endpoints.size} endpoint(s)",
                onBack = onBack,
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search providers or tiers") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = neonTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    EndpointRow(
                        title = "Use routing preference",
                        detail = routing.title,
                        tier = "default",
                        selected = selectedTag == null,
                        onClick = {
                            catalog.setProvider(null, choice)
                            onBack()
                        },
                    )
                }
                item {
                    Text(
                        text = "Choosing a provider overrides routing for this model. Rates are USD per 1M tokens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }

                if (loading) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = HorizonCyan,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                            ) {
                                CircularProgressIndicator(color = HorizonCyan)
                                Spacer(Modifier.width(12.dp))
                                Text("Loading providers…", color = StarlightMuted)
                            }
                        }
                    }
                } else if (visible.isEmpty()) {
                    item {
                        TextButton(onClick = { scope.launch { load() } }) {
                            Text("Providers unavailable. Retry", color = HorizonCyan, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    items(visible, key = { it.id }) { ep ->
                        EndpointRow(
                            title = ep.name,
                            detail = "${ep.id}  ·  ${ep.rates}",
                            tier = ep.tier,
                            selected = selectedTag == ep.id,
                            onClick = {
                                catalog.setProvider(ep.id, choice)
                                onBack()
                            },
                        )
                    }
                }
                item { Spacer(Modifier.height(10.dp)) }
            }
        }
    }
}

@Composable
private fun EndpointRow(
    title: String,
    detail: String,
    tier: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val accent by animateColorAsState(
        targetValue = if (selected) SignalEmerald else NeonBlue,
        animationSpec = tween(200),
        label = "endpoint_row_accent",
    )
    NeonGlassCard(
        cornerRadius = 18.dp,
        accent = accent,
        secondaryAccent = if (selected) HorizonCyan else AuroraIndigo,
        highlighted = selected,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ScrollableRectMinHeight)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = StarlightWhite,
                    )
                    if (tier != "default") {
                        NeonGlowBadge(
                            text = tier.replaceFirstChar { it.uppercase() },
                            accent = SignalAmber,
                        )
                    }
                }
                Text(detail, style = MaterialTheme.typography.labelSmall, color = StarlightMuted)
            }
            if (selected) {
                NeonSelectedCheckmark(contentDescription = "Selected")
            }
        }
    }
}
