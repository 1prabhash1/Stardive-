package com.example.ui.screens

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.appcontrol.AppIconAiAdvisor
import com.example.core.overlay.FloatingCharacter3D
import com.example.core.overlay.FloatingStopStyle
import com.example.core.overlay.FloatingStopStyleStore
import com.example.core.permissions.OptionalPermissionsHelper
import com.example.core.updates.OtaPackageManager
import com.example.service.StardiveSessionService
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlowBadge
import com.example.ui.components.StardiveSliderSwitch
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.DeepSpace
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import kotlinx.coroutines.launch

/**
 * Custom Gallery App Icon card using the zero-permission Android Photo Picker (`PickVisualMedia`).
 * Runs on-device AI contrast/sharpness/vibrancy heuristics and pairs the launcher theme ring.
 */
@Composable
fun CustomGalleryIconCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val iconState by AppIconAiAdvisor.state.collectAsState()

    LaunchedEffect(context) {
        AppIconAiAdvisor.ensureLoaded(context)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch { AppIconAiAdvisor.analyzeAndSaveFromUri(context, uri) }
        }
    }

    val previewBitmap = remember(iconState.customIconPath) {
        iconState.customIconPath?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }

    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = HorizonCyan,
        modifier = modifier.fillMaxWidth().testTag("custom_gallery_icon_card"),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(DeepSpace)
                        .border(1.dp, HorizonCyan.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "Selected custom app icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = HorizonCyan,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Gallery App Icon (AI Assisted)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = iconState.assessment?.summary
                            ?: "Pick any image privately via Photo Picker; AI rates contrast & frames it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                iconState.assessment?.let { a ->
                    NeonGlowBadge(text = "${a.score}/100", accent = if (a.score >= 75) SignalEmerald else SignalAmber)
                }
            }

            iconState.assessment?.let { a ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricChip("Contrast ${a.contrastRatioScore}", HorizonCyan, Modifier.weight(1f))
                    MetricChip("Color ${a.vibrancyScore}", AuroraIndigo, Modifier.weight(1f))
                    MetricChip("Sharp ${a.sharpnessScore}", SignalEmerald, Modifier.weight(1f))
                }
            }

            iconState.statusNote?.let { note ->
                Text(note, style = MaterialTheme.typography.bodySmall, color = HorizonCyan)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !iconState.isAnalyzing,
                    colors = ButtonDefaults.buttonColors(containerColor = HorizonCyan, contentColor = DeepSpace),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pick_gallery_icon_button"),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (iconState.isAnalyzing) "Analyzing…" else "Pick Photo", maxLines = 1, fontWeight = FontWeight.Bold)
                }
                if (iconState.customIconPath != null) {
                    NeonGlassOutlinedButton(
                        onClick = { AppIconAiAdvisor.pinCustomShortcutToHome(context) },
                        accent = SignalEmerald,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pin_custom_icon_button"),
                    ) {
                        Icon(Icons.Rounded.PushPin, contentDescription = "Pin to home screen", tint = SignalEmerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pin", color = StarlightWhite)
                    }
                    TextButton(
                        onClick = { AppIconAiAdvisor.clearCustomIcon(context) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("reset_custom_icon_button"),
                    ) {
                        Text("Reset", color = SignalAmber)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricChip(label: String, accent: Color, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.14f))
            .padding(vertical = 5.dp, horizontal = 4.dp),
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
    }
}

/**
 * GitHub Release & Data-Only Small Package Updater card.
 * Defaults to `https://github.com/1prabhash1/Stardive-.git` and blocks executable DCL payloads.
 */
@Composable
fun OtaUpdatesCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val otaState by OtaPackageManager.state.collectAsState()
    var urlDraft by remember(otaState.manifestUrl) { mutableStateOf(otaState.manifestUrl) }

    LaunchedEffect(context) {
        OtaPackageManager.ensureLoaded(context)
    }

    val jsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val raw = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    OtaPackageManager.importAndApplyRawJson(context, raw)
                }
            }
        }
    }

    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = SignalEmerald,
        modifier = modifier.fillMaxWidth().testTag("ota_updates_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GitHub & Small Package Updates",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = StarlightWhite,
                    )
                    Text(
                        text = "Or say: \"Check whether you have any update\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                }
                NeonGlowBadge(
                    text = "v${otaState.installedPack?.version ?: com.example.BuildConfig.VERSION_NAME}",
                    accent = SignalEmerald,
                )
            }

            OutlinedTextField(
                value = urlDraft,
                onValueChange = {
                    urlDraft = it
                    OtaPackageManager.setManifestUrl(context, it)
                },
                label = { Text("GitHub Repo or HTTPS JSON URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("ota_repo_url_input"),
            )

            if (otaState.isChecking || otaState.isApplying) {
                LinearProgressIndicator(
                    progress = { otaState.progress.coerceIn(0.05f, 1f) },
                    color = HorizonCyan,
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
            }

            otaState.latestRelease?.let { rel ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DeepSpace.copy(alpha = 0.72f))
                        .border(1.dp, (if (rel.updateAvailable) SignalAmber else SignalEmerald).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = if (rel.updateAvailable) {
                            "Update Found: v${rel.latestVersion} (Current v${rel.currentVersion})"
                        } else {
                            "Up to date: v${rel.currentVersion} · ${rel.repoSlug}"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (rel.updateAvailable) SignalAmber else SignalEmerald,
                    )
                    if (rel.releaseNotes.isNotBlank()) {
                        Text(rel.releaseNotes, style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Text(otaState.statusNote, style = MaterialTheme.typography.bodySmall, color = HorizonCyan)
            otaState.errorMessage?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = SignalCrimson)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { scope.launch { OtaPackageManager.checkForUpdates(context) } },
                    enabled = !otaState.isChecking && !otaState.isApplying,
                    colors = ButtonDefaults.buttonColors(containerColor = SignalEmerald, contentColor = DeepSpace),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ota_check_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check GitHub", fontWeight = FontWeight.Bold, maxLines = 1)
                }
                if (otaState.availablePack != null) {
                    Button(
                        onClick = { scope.launch { OtaPackageManager.applyAvailableUpdate(context) } },
                        colors = ButtonDefaults.buttonColors(containerColor = SignalAmber, contentColor = DeepSpace),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ota_apply_button"),
                    ) {
                        Text("Apply Pack", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                NeonGlassOutlinedButton(
                    onClick = { jsonPicker.launch(arrayOf("application/json", "*/*")) },
                    accent = HorizonCyan,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ota_import_json_button"),
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import JSON", color = StarlightWhite, maxLines = 1)
                }
                NeonGlassOutlinedButton(
                    onClick = { scope.launch { OtaPackageManager.buildAndApplySampleFeaturePack(context) } },
                    accent = AuroraIndigo,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ota_sample_pack_button"),
                ) {
                    Text("Test Patch", color = StarlightWhite, maxLines = 1)
                }
                if (otaState.canRollback) {
                    TextButton(
                        onClick = { OtaPackageManager.rollback(context) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("ota_rollback_button"),
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = "Rollback pack", tint = SignalAmber, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/**
 * Floating stop button style selector:
 *  Option 1: Classic Stop Pill
 *  Option 2: 3D Character orb picker (Aero 3D, Nova 3D, Lumi 3D) matching user reference picture.
 */
@Composable
fun FloatingStopStyleCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val styleState by FloatingStopStyleStore.state.collectAsState()

    LaunchedEffect(context) {
        FloatingStopStyleStore.ensureLoaded(context)
    }

    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = HorizonCyan,
        modifier = modifier.fillMaxWidth().testTag("floating_stop_style_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Floating Stop Button Style",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = StarlightWhite,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StyleChoiceChip(
                    label = "Classic Pill",
                    selected = styleState.style == FloatingStopStyle.CLASSIC,
                    onClick = {
                        FloatingStopStyleStore.setStyle(context, FloatingStopStyle.CLASSIC)
                        StardiveSessionService.refreshStopStyle(context)
                    },
                    modifier = Modifier.weight(1f).testTag("stop_style_classic"),
                )
                StyleChoiceChip(
                    label = "3D Character",
                    selected = styleState.style == FloatingStopStyle.CHARACTER_3D,
                    onClick = {
                        FloatingStopStyleStore.setStyle(context, FloatingStopStyle.CHARACTER_3D)
                        StardiveSessionService.refreshStopStyle(context)
                    },
                    modifier = Modifier.weight(1f).testTag("stop_style_3d"),
                )
            }

            if (styleState.style == FloatingStopStyle.CHARACTER_3D) {
                Text(
                    text = "Choose a character",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StarlightWhite,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FloatingCharacter3D.entries.forEach { ch ->
                        val selected = styleState.character == ch
                        val borderCol = if (selected) HorizonCyan else StarlightMuted.copy(alpha = 0.25f)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(DeepSpace.copy(alpha = if (selected) 0.9f else 0.6f))
                                .border(if (selected) 2.dp else 1.dp, borderCol, RoundedCornerShape(18.dp))
                                .clickable {
                                    FloatingStopStyleStore.setCharacter(context, ch)
                                    StardiveSessionService.refreshStopStyle(context)
                                }
                                .padding(vertical = 12.dp, horizontal = 6.dp)
                                .testTag("character_3d_${ch.wire}"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = Color(ch.ringColorHex).copy(alpha = if (selected) 0.95f else 0.35f),
                                        shape = CircleShape,
                                    )
                                    .padding(4.dp),
                            ) {
                                Image(
                                    painter = painterResource(ch.drawableRes),
                                    contentDescription = ch.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.aspectRatio(1f).clip(CircleShape),
                                )
                            }
                            Text(
                                text = ch.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = StarlightWhite,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = ch.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = StarlightMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) HorizonCyan.copy(alpha = 0.2f) else DeepSpace.copy(alpha = 0.65f))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) HorizonCyan else StarlightMuted.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) HorizonCyan else StarlightWhite, maxLines = 1)
    }
}

/**
 * Play-Policy-Compliant Optional Permissions card:
 *  - Direct SMS (`SEND_SMS` opt-in runtime grant)
 *  - Contact Lookup (`READ_CONTACTS` opt-in runtime grant)
 *  - Find & Share Media (ZERO broad storage permissions; uses SAF folder grant `OpenDocumentTree`)
 */
@Composable
fun OptionalPermissionsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val opt by OptionalPermissionsHelper.state.collectAsState()

    LaunchedEffect(context) {
        OptionalPermissionsHelper.refresh(context)
    }

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        OptionalPermissionsHelper.setDirectSmsEnabled(context, granted)
    }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        OptionalPermissionsHelper.setContactLookupEnabled(context, granted)
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            OptionalPermissionsHelper.saveMediaFolderTree(context, uri)
        }
    }

    NeonGlassCard(
        cornerRadius = 20.dp,
        accent = AuroraIndigo,
        modifier = modifier.fillMaxWidth().testTag("optional_permissions_card"),
    ) {
        Column {
            OptionalPermRow(
                icon = Icons.Rounded.Sms,
                title = "Direct Message (SMS)",
                subtitle = if (opt.directSmsEnabled && opt.directSmsGranted) {
                    "Allowed · Sends SMS directly after confirm"
                } else {
                    "Optional · Off uses safe Messages draft"
                },
                checked = opt.directSmsEnabled && opt.directSmsGranted,
                onToggle = { want ->
                    if (!want) {
                        OptionalPermissionsHelper.setDirectSmsEnabled(context, false)
                    } else if (OptionalPermissionsHelper.hasSendSmsPermission(context)) {
                        OptionalPermissionsHelper.setDirectSmsEnabled(context, true)
                    } else {
                        smsLauncher.launch(Manifest.permission.SEND_SMS)
                    }
                },
                testTag = "opt_perm_direct_sms",
            )
            NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
            OptionalPermRow(
                icon = Icons.Rounded.Contacts,
                title = "Contact Lookup",
                subtitle = if (opt.contactLookupEnabled && opt.contactLookupGranted) {
                    "Allowed · Look up names & numbers on-device"
                } else {
                    "Optional · Helps dial or message by name"
                },
                checked = opt.contactLookupEnabled && opt.contactLookupGranted,
                onToggle = { want ->
                    if (!want) {
                        OptionalPermissionsHelper.setContactLookupEnabled(context, false)
                    } else if (OptionalPermissionsHelper.hasReadContactsPermission(context)) {
                        OptionalPermissionsHelper.setContactLookupEnabled(context, true)
                    } else {
                        contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
                testTag = "opt_perm_contacts",
            )
            NeonGlassDivider(modifier = Modifier.padding(start = 56.dp))
            OptionalPermRow(
                icon = Icons.Rounded.PermMedia,
                title = "Find & Share Media",
                subtitle = opt.mediaFolderLabel?.let { "Folder ready: $it (no broad storage)" }
                    ?: "Optional · Choose a folder securely via SAF",
                checked = opt.mediaShareEnabled && opt.mediaFolderUri != null,
                onToggle = { want ->
                    if (!want) {
                        OptionalPermissionsHelper.clearMediaFolderTree(context)
                    } else {
                        folderLauncher.launch(null)
                    }
                },
                testTag = "opt_perm_media_share",
            )
            if (opt.mediaFolderUri == null) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    TextButton(
                        onClick = { folderLauncher.launch(null) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("opt_perm_pick_folder_button"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = HorizonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Media Folder", color = HorizonCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionalPermRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    testTag: String,
) {
    val tint = if (checked) SignalEmerald else StarlightMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.16f)),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = StarlightWhite)
                if (checked) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Enabled", tint = SignalEmerald, modifier = Modifier.size(15.dp))
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StarlightMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        StardiveSliderSwitch(
            checked = checked,
            onCheckedChange = onToggle,
            checkedAccent = SignalEmerald,
            modifier = Modifier.testTag("${testTag}_switch"),
        )
    }
}
