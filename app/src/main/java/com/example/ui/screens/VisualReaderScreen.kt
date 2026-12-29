package com.example.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NavigateBefore
import androidx.compose.material.icons.rounded.NavigateNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.reader.PdfBookReaderEngine
import com.example.core.visual.VisualRequestOverlay
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

/**
 * Visual Request & Book/PDF Reader studio matching the sleek floating card reference:
 *  - Opens PDFs or plain-text books offline via SAF (`OpenDocument`)
 *  - Renders crisp pages via Android's built-in PdfRenderer
 *  - Displays structured explanations in English or Hindi with a Light/Dark contrast toggle
 *  - Pops out into the live draggable floating VisualRequestOverlay over any app
 */
@Composable
fun VisualReaderScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val book by PdfBookReaderEngine.state.collectAsState()
    val card by VisualRequestOverlay.cardState.collectAsState()
    var darkCard by remember(card.darkSurface) { mutableStateOf(card.darkSurface) }

    LaunchedEffect(context) {
        VisualRequestOverlay.onNavigatePdfPage = { delta ->
            scope.launch {
                val cur = PdfBookReaderEngine.state.value
                PdfBookReaderEngine.goToPage(context, cur.pageIndex + delta, showFloating = true)
            }
        }
        VisualRequestOverlay.onExplainCurrentPage = {
            val cur = PdfBookReaderEngine.state.value
            val summary = PdfBookReaderEngine.buildStructuredExplanation(cur.bookTitle, cur.pageIndex, cur.currentPageText)
            PdfBookReaderEngine.setExplanation(context, summary, showFloating = true)
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch { PdfBookReaderEngine.openDocument(context, uri) }
        }
    }

    val activeTitle = if (book.pageCount > 0) {
        "${book.bookTitle} · Page ${book.pageIndex + 1}"
    } else {
        card.title.ifBlank { "Visual Request Preview" }
    }
    val activeBody = if (book.pageCount > 0) {
        book.explanation
    } else {
        card.explanation.ifBlank {
            "Ask Stardive to explain any topic, book chapter, or PDF page visually. It renders the visual on top with structured English or Hindi takeaways below — plus a one-tap floating card over any app."
        }
    }
    val previewBmp = remember(book.currentPageImageBytes, card.imageBitmapBytes) {
        val bytes = book.currentPageImageBytes ?: card.imageBitmapBytes
        bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
    }

    val surfaceBg = if (darkCard) Color(0xFF0A1424) else Color(0xFFF8FAFC)
    val primaryTxt = if (darkCard) Color(0xFFF1F5F9) else Color(0xFF0F172A)
    val bodyTxt = if (darkCard) Color(0xFFCBD5E1) else Color(0xFF334155)
    val accent = if (darkCard) HorizonCyan else Color(0xFF0284C7)

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            NeonGlassTopBar(
                title = "Visual Request & PDF Reader",
                subtitle = if (book.pageCount > 0) "${book.bookTitle} (${book.pageIndex + 1}/${book.pageCount})" else "Explain books, PDFs & topics visually",
                onBack = onBack,
                backTestTag = "visual_reader_back_button",
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { openDocLauncher.launch(arrayOf("application/pdf", "text/plain", "text/markdown")) },
                        colors = ButtonDefaults.buttonColors(containerColor = HorizonCyan, contentColor = DeepSpace),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_pdf_book_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Book / PDF", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    NeonGlassOutlinedButton(
                        onClick = {
                            VisualRequestOverlay.show(
                                context = context,
                                title = activeTitle,
                                explanation = activeBody,
                                imageBytes = book.currentPageImageBytes ?: card.imageBitmapBytes,
                                sourceLabel = if (book.pageCount > 0) "BOOK READER" else "STARDIVE",
                                pageIndex = book.pageIndex,
                                pageCount = book.pageCount,
                                isPdfPage = book.pageCount > 0,
                                darkSurface = darkCard,
                                popFloatingOverlay = true,
                            )
                        },
                        accent = SignalEmerald,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pop_visual_overlay_button"),
                    ) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pop Card", color = StarlightWhite)
                    }
                }

                book.errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = Color(0xFFEF4444))
                }

                // Live Visual Request Card matching the user's reference screenshot
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(surfaceBg)
                        .border(1.5.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                        .padding(16.dp)
                        .testTag("visual_request_preview_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = (if (book.pageCount > 0) "BOOK READER" else card.sourceLabel.ifBlank { "STARDIVE" }) + " •",
                            color = primaryTxt,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                darkCard = !darkCard
                                VisualRequestOverlay.toggleContrast(context)
                            },
                            modifier = Modifier.testTag("visual_card_contrast_toggle"),
                        ) {
                            Icon(Icons.Rounded.Contrast, contentDescription = "Toggle card light/dark mode", tint = primaryTxt)
                        }
                        IconButton(
                            onClick = { VisualRequestOverlay.dismiss() },
                            modifier = Modifier.testTag("visual_card_close_button"),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss floating card", tint = primaryTxt)
                        }
                    }

                    if (previewBmp != null) {
                        Spacer(Modifier.height(8.dp))
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = activeTitle,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 380.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White),
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = activeTitle,
                        color = primaryTxt,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = activeBody,
                        color = bodyTxt,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                    )

                    if (book.pageCount > 0) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            NeonGlassOutlinedButton(
                                onClick = { scope.launch { PdfBookReaderEngine.goToPage(context, book.pageIndex - 1, showFloating = false) } },
                                accent = accent,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_prev_button"),
                            ) {
                                Icon(Icons.Rounded.NavigateBefore, contentDescription = "Previous page", tint = primaryTxt)
                            }
                            Text(
                                text = "Page ${book.pageIndex + 1} / ${book.pageCount}",
                                color = accent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            NeonGlassOutlinedButton(
                                onClick = { scope.launch { PdfBookReaderEngine.goToPage(context, book.pageIndex + 1, showFloating = false) } },
                                accent = accent,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_next_button"),
                            ) {
                                Icon(Icons.Rounded.NavigateNext, contentDescription = "Next page", tint = primaryTxt)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val summary = PdfBookReaderEngine.buildStructuredExplanation(book.bookTitle, book.pageIndex, book.currentPageText)
                                PdfBookReaderEngine.setExplanation(context, summary, showFloating = true)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SignalEmerald, contentColor = DeepSpace),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pdf_explain_page_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Explain This Page", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
