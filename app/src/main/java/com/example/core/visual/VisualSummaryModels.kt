package com.example.core.visual

data class VisualTimelineItem(
    val year: String,
    val headline: String,
    val points: Int? = null,
    val url: String? = null,
)

data class VisualSourceItem(
    val title: String,
    val url: String,
    val domain: String = "web",
)

data class VisualSummary(
    val topic: String,
    val subtitle: String,
    val imageUrl: String?,
    val imageFileTitle: String?,
    val wikidataId: String?,
    val slide1Extract: String,
    val timeline: List<VisualTimelineItem>,
    val closerLookBody: String,
    val closerLookHighlights: List<String> = emptyList(),
    val hnPoints: Int? = null,
    val hnHeadline: String? = null,
    val newsHeadlines: List<String> = emptyList(),
    val sources: List<VisualSourceItem> = emptyList(),
    val fullTextResponse: String,
    val timestampFormatted: String,
)
