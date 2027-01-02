package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.example.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.visual.VisualSummary
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite

private val CardBackground = Color(0xFF221633)
private val CardBorderColor = Color(0xFF452B5F)
private val CoralAccent = Color(0xFFF48FB1)
private val CoralGlow = Color(0xFFFF80AB)
private val DividerColor = Color(0xFF38234B)

@Composable
fun VisualTopicSlidesCard(
    summary: VisualSummary,
    onDismiss: () -> Unit,
    onSpeakSlide: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var currentSlide by remember { mutableIntStateOf(0) }
    var showSources by remember { mutableStateOf(false) }
    var selectedTimelineIndex by remember { mutableIntStateOf(0) }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = CardBackground,
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("visual_topic_slides_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF28173D), Color(0xFF1E122E)),
                    ),
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            // Header: App Name • 01 / 04, dark/light icon, TTS play icon, close icon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = CoralAccent,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(8.dp))
                val slideNumberFormatted = String.format("%02d", currentSlide + 1)
                Text(
                    text = "${stringResource(R.string.app_name)} • $slideNumberFormatted / 04",
                    color = StarlightWhite,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = { /* Contrast / theme toggle */ },
                    modifier = Modifier.testTag("visual_card_contrast_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrightnessMedium,
                        contentDescription = "Theme mode",
                        tint = StarlightWhite,
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(
                    onClick = {
                        val textToSpeak = when (currentSlide) {
                            0 -> summary.slide1Extract
                            1 -> summary.timeline.getOrNull(selectedTimelineIndex)?.headline ?: summary.topic
                            2 -> summary.closerLookBody
                            else -> summary.hnHeadline ?: summary.fullTextResponse
                        }
                        onSpeakSlide(textToSpeak)
                    },
                    modifier = Modifier.testTag("visual_card_tts_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Speak slide",
                        tint = StarlightWhite,
                        modifier = Modifier.size(22.dp),
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("visual_card_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close summary",
                        tint = StarlightWhite,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            AnimatedContent(
                targetState = showSources,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "sources_content_toggle",
            ) { isSources ->
                if (isSources) {
                    // Sources View (Screenshot 5)
                    SourcesSlideView(
                        summary = summary,
                        onOpenUrl = { url ->
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            }
                        },
                        onBack = { showSources = false },
                    )
                } else {
                    // 4 Slides View
                    AnimatedContent(
                        targetState = currentSlide,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "slide_transition",
                    ) { slide ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            when (slide) {
                                0 -> Slide01Main(summary = summary)
                                1 -> Slide02Milestones(
                                    summary = summary,
                                    selectedIndex = selectedTimelineIndex,
                                    onSelectYear = { selectedTimelineIndex = it },
                                )
                                2 -> Slide03CloserLook(summary = summary)
                                else -> Slide04CloserLookDiscussion(summary = summary)
                            }

                            Spacer(Modifier.height(14.dp))

                            // Metadata footer: "Saved · Wikipedia · DuckDuckGo · Wikidata · Google News +1" + Time
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSources = true }
                                    .padding(vertical = 4.dp),
                            ) {
                                Text(
                                    text = "Saved · Wikipedia · DuckDuckGo · Wikidata · Google News +1",
                                    color = StarlightMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = summary.timestampFormatted,
                                    color = StarlightMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = DividerColor, thickness = 1.dp)
                            Spacer(Modifier.height(10.dp))

                            // Bottom Navigation: [←]  [01 02 03 04]  [ⓘ]  [Action Button]
                            BottomSlidesNav(
                                currentSlide = currentSlide,
                                onSlideSelect = { currentSlide = it },
                                onPrev = { if (currentSlide > 0) currentSlide-- },
                                onInfo = { showSources = true },
                                onNext = {
                                    if (currentSlide < 3) {
                                        currentSlide++
                                    } else {
                                        onDismiss()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Slide01Main(summary: VisualSummary) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = summary.topic.uppercase(),
                color = StarlightWhite,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                fontStyle = FontStyle.Italic,
                letterSpacing = 0.5.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = summary.subtitle,
                color = CoralAccent,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.width(12.dp))

        // Circular portrait image with neon coral ring border
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(Color(0xFF321A47))
                .border(2.dp, CoralAccent, CircleShape),
        ) {
            if (!summary.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(summary.imageUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = summary.topic,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = CoralAccent,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }

    Spacer(Modifier.height(14.dp))

    Text(
        text = summary.slide1Extract,
        color = StarlightWhite,
        style = MaterialTheme.typography.bodyLarge,
        lineHeight = 22.sp,
    )
}

@Composable
private fun Slide02Milestones(
    summary: VisualSummary,
    selectedIndex: Int,
    onSelectYear: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "MILESTONES",
            color = CoralAccent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = summary.topic,
            color = StarlightWhite,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Spacer(Modifier.height(16.dp))

        // Horizontal timeline slider track
        val timeline = summary.timeline
        if (timeline.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Background timeline track line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(Color(0xFF5B3979)),
                )

                // Milestone node dots along the track
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    timeline.forEachIndexed { idx, item ->
                        val isSelected = idx == selectedIndex
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 18.dp else 12.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) CoralAccent else Color(0xFF8659A5))
                                .border(
                                    width = if (isSelected) 2.dp else 0.dp,
                                    color = if (isSelected) StarlightWhite else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { onSelectYear(idx) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Year labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                timeline.forEachIndexed { idx, item ->
                    val isSelected = idx == selectedIndex
                    Text(
                        text = item.year,
                        color = if (isSelected) CoralAccent else StarlightWhite,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .clickable { onSelectYear(idx) }
                            .padding(4.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Headline snippet for selected milestone
            val activeItem = timeline.getOrNull(selectedIndex) ?: timeline.first()
            val textWithPoints = buildAnnotatedString {
                val full = activeItem.headline
                val pointsTag = activeItem.points?.toString() ?: ""
                if (pointsTag.isNotEmpty() && full.contains(pointsTag)) {
                    val parts = full.split(pointsTag)
                    append(parts[0])
                    withStyle(SpanStyle(color = CoralAccent, fontWeight = FontWeight.Bold)) {
                        append(pointsTag)
                    }
                    if (parts.size > 1) {
                        append(parts[1])
                    }
                } else {
                    append(full)
                }
            }

            Text(
                text = textWithPoints,
                color = StarlightWhite,
                style = MaterialTheme.typography.bodyLarge,
                lineHeight = 22.sp,
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Tap a year to see what changed.",
                color = StarlightMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Slide03CloserLook(summary: VisualSummary) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "A CLOSER LOOK",
            color = CoralAccent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = summary.topic,
            color = StarlightWhite,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Spacer(Modifier.height(12.dp))

        // Body text with numbers / years highlighted in Coral
        val bodyAnnotated = buildAnnotatedString {
            val text = summary.closerLookBody
            val regex = Regex("\\b(\\$\\d+(?:\\.\\d+)?(?:\\s*billion|\\s*trillion|B|T)?|\\d{4})\\b")
            var lastIdx = 0
            for (match in regex.findAll(text)) {
                append(text.substring(lastIdx, match.range.first))
                withStyle(SpanStyle(color = CoralAccent, fontWeight = FontWeight.Bold)) {
                    append(match.value)
                }
                lastIdx = match.range.last + 1
            }
            if (lastIdx < text.length) {
                append(text.substring(lastIdx))
            }
        }

        Text(
            text = bodyAnnotated,
            color = StarlightWhite,
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 22.sp,
        )

        if (summary.newsHeadlines.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            summary.newsHeadlines.take(2).forEach { headline ->
                Text(
                    text = headline,
                    color = StarlightWhite,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun Slide04CloserLookDiscussion(summary: VisualSummary) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "A CLOSER LOOK",
            color = CoralAccent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = summary.topic,
            color = StarlightWhite,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Spacer(Modifier.height(14.dp))

        val discussionHeadline = summary.hnHeadline
            ?: "Discussion: ${summary.topic} comprehensive review and notable milestones."
        val pointsStr = summary.hnPoints?.toString() ?: ""

        val discussionAnnotated = buildAnnotatedString {
            if (pointsStr.isNotEmpty() && discussionHeadline.contains(pointsStr)) {
                val parts = discussionHeadline.split(pointsStr)
                append(parts[0])
                withStyle(SpanStyle(color = CoralAccent, fontWeight = FontWeight.Bold)) {
                    append(pointsStr)
                }
                if (parts.size > 1) {
                    val rest = parts[1]
                    val priceMatch = Regex("(\\\$\\d+[A-Za-z]*)").find(rest)
                    if (priceMatch != null) {
                        append(rest.substring(0, priceMatch.range.first))
                        withStyle(SpanStyle(color = CoralAccent, fontWeight = FontWeight.Bold)) {
                            append(priceMatch.value)
                        }
                        append(rest.substring(priceMatch.range.last + 1))
                    } else {
                        append(rest)
                    }
                }
            } else {
                append(discussionHeadline)
            }
        }

        Text(
            text = discussionAnnotated,
            color = StarlightWhite,
            style = MaterialTheme.typography.bodyLarge,
            lineHeight = 24.sp,
        )
    }
}

@Composable
private fun SourcesSlideView(
    summary: VisualSummary,
    onOpenUrl: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Sources",
                color = StarlightWhite,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "Back to summary",
                color = CoralAccent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(8.dp),
            )
        }

        Spacer(Modifier.height(12.dp))

        summary.sources.forEach { source ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenUrl(source.url) }
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    text = source.title,
                    color = CoralAccent,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = TextDecoration.Underline,
                    lineHeight = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = "Open link",
                    tint = CoralAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
            HorizontalDivider(color = DividerColor, thickness = 0.5.dp)
        }
    }
}

@Composable
private fun BottomSlidesNav(
    currentSlide: Int,
    onSlideSelect: (Int) -> Unit,
    onPrev: () -> Unit,
    onInfo: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Back arrow button
        IconButton(
            onClick = onPrev,
            enabled = currentSlide > 0,
            modifier = Modifier.testTag("visual_card_prev_button"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Previous slide",
                tint = if (currentSlide > 0) StarlightWhite else StarlightMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(Modifier.weight(0.5f))

        // Slide numbers: 01 02 03 04 with active underline indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(0, 1, 2, 3).forEach { index ->
                val isCurrent = index == currentSlide
                val label = String.format("%02d", index + 1)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { onSlideSelect(index) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = label,
                        color = if (isCurrent) StarlightWhite else StarlightMuted,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    )
                    Spacer(Modifier.height(2.dp))
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(2.dp)
                                .background(CoralAccent, RoundedCornerShape(1.dp)),
                        )
                    } else {
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }

        Spacer(Modifier.weight(0.5f))

        // Info icon button to open Sources
        IconButton(
            onClick = onInfo,
            modifier = Modifier.testTag("visual_card_info_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = "View sources",
                tint = StarlightWhite,
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(Modifier.width(8.dp))

        // Action step label button
        val nextActionLabel = when (currentSlide) {
            0 -> "Timeline"
            1 -> "A closer look"
            2 -> "More"
            else -> "Done"
        }

        Text(
            text = nextActionLabel,
            color = CoralAccent,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clickable { onNext() }
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("visual_card_next_action_button"),
        )
    }
}
