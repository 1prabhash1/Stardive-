package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

@Composable
fun RecentTapsScreen(
    taps: List<String>,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = stringResource(R.string.label_recent_taps),
                subtitle = "${taps.size} recorded event(s)",
                onBack = onBack,
                actions = {
                    if (taps.isNotEmpty()) {
                        TextButton(onClick = onClear) {
                            Text(
                                stringResource(R.string.recent_taps_clear),
                                color = SignalCrimson,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (taps.isEmpty()) {
                    item {
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = HorizonCyan,
                            secondaryAccent = AuroraIndigo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ScrollableRectMinHeight),
                        ) {
                            Text(
                                text = stringResource(R.string.recent_taps_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = StarlightMuted,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                } else {
                    items(taps) { entry ->
                        NeonGlassCard(
                            cornerRadius = 18.dp,
                            accent = NeonBlue,
                            secondaryAccent = AuroraIndigo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ScrollableRectMinHeight),
                        ) {
                            Text(
                                text = entry,
                                style = MaterialTheme.typography.labelSmall,
                                color = StarlightWhite,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                    }
                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.recent_taps_footer),
                                style = MaterialTheme.typography.bodySmall,
                                color = StarlightMuted,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(10.dp)) }
            }
        }
    }
}
