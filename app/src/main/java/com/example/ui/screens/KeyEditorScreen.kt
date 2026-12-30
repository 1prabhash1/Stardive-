package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.actionmodels.ActionChoice
import com.example.core.live.GEMINI_4_LIVE_MODEL
import com.example.core.live.GeminiModelCategory
import com.example.core.live.LiveAuthMode
import com.example.core.live.WorkCompletionVerifier
import com.example.data.ActionCatalog
import com.example.data.KeyProvider
import com.example.ui.components.GeminiModelSelectorCard
import com.example.ui.components.NeonGlassBackground
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGlassDivider
import com.example.ui.components.NeonGlassOutlinedButton
import com.example.ui.components.NeonGlassTopBar
import com.example.ui.components.NeonPrimaryButton
import com.example.ui.components.NeonSectionHeader
import com.example.ui.components.OpenRouterModelSelectorCard
import com.example.ui.components.ScrollableRectMinHeight
import com.example.ui.components.neonTextFieldColors
import com.example.ui.theme.HorizonCyan
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StarlightMuted
import com.example.ui.theme.StarlightWhite
import com.example.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch

@Composable
fun KeyEditorScreen(
    provider: KeyProvider,
    initiallySaved: Boolean,
    readExistingKey: () -> String?,
    onSaveKey: (String) -> Boolean,
    onRemoveKey: () -> Boolean,
    onBack: () -> Unit,
    liveAuthMode: LiveAuthMode = LiveAuthMode.FIREBASE_NO_KEY,
    firebaseLiveAvailable: Boolean = false,
    firebaseUnavailableReason: String = "",
    liveBackendUrl: String = "",
    onSelectLiveAuthMode: (LiveAuthMode) -> Unit = {},
    onSaveLiveBackend: (url: String, bearerToken: String?) -> Unit = { _, _ -> },
    onTestLiveBackend: suspend (url: String) -> Pair<Boolean, String> = { false to "" },
    geminiModelCategory: GeminiModelCategory = GeminiModelCategory.LIVE,
    geminiLiveModel: String = GEMINI_4_LIVE_MODEL,
    geminiStaticModel: String = WorkCompletionVerifier.MODEL_GEMINI_4_HYDROGEN,
    onSelectGeminiModelCategory: (GeminiModelCategory) -> Unit = {},
    onSelectGeminiLiveModel: (String) -> Unit = {},
    onSelectGeminiStaticModel: (String) -> Unit = {},
    catalog: ActionCatalog? = null,
    currentActionChoice: ActionChoice = ActionChoice.DEFAULT,
    onSelectActionChoice: (ActionChoice) -> Unit = {},
    onOpenProviderPicker: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var saved by remember { mutableStateOf(initiallySaved) }
    var draft by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<KeyProvider.Check?>(null) }
    var confirmingRemove by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf<String?>(null) }
    var editingBackend by remember { mutableStateOf(false) }

    val editing = !saved || replacing
    val cleanedInput = KeyProvider.cleaned(draft)

    NeonGlassBackground {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding(),
        ) {
            NeonGlassTopBar(
                title = provider.displayName,
                subtitle = when {
                    saved -> "Saved securely in Keystore"
                    provider == KeyProvider.GEMINI && firebaseLiveAvailable -> "No API Key available · Optional key"
                    else -> "API key configuration"
                },
                subtitleColor = if (saved || (provider == KeyProvider.GEMINI && firebaseLiveAvailable)) SignalEmerald else StarlightMuted,
                onBack = onBack,
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                NeonGlassCard(
                    cornerRadius = 18.dp,
                    accent = if (!editing) SignalEmerald else HorizonCyan,
                    highlighted = !editing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        NeonSectionHeader(
                            title = "API Key",
                            accent = if (!editing) SignalEmerald else HorizonCyan,
                        )

                        if (editing) {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = {
                                    draft = it
                                    checkResult = null
                                    storageError = null
                                },
                                label = { Text(if (replacing) "New API key" else "Paste API key") },
                                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                                trailingIcon = {
                                    IconButton(onClick = { reveal = !reveal }) {
                                        Icon(
                                            imageVector = if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = if (reveal) "Hide key" else "Show key",
                                        )
                                    }
                                },
                                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                                singleLine = true,
                                isError = draft.isNotEmpty() && cleanedInput == null,
                                shape = RoundedCornerShape(16.dp),
                                colors = neonTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("key_input"),
                            )
                            if (draft.isNotEmpty() && cleanedInput == null) {
                                Text(
                                    text = "Enter a single key without spaces.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalCrimson,
                                )
                            }
                            NeonPrimaryButton(
                                onClick = {
                                    val value = cleanedInput ?: return@NeonPrimaryButton
                                    if (onSaveKey(value)) {
                                        saved = true
                                        draft = ""
                                        replacing = false
                                        checkResult = null
                                    } else {
                                        storageError = "Couldn’t save the key securely. Try again."
                                    }
                                },
                                enabled = cleanedInput != null && checkResult != KeyProvider.Check.REJECTED && !testing,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("save_key_button"),
                            ) {
                                Text(
                                    if (replacing) "Save Replacement" else "Save Key",
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (replacing) {
                                TextButton(
                                    onClick = {
                                        draft = ""
                                        replacing = false
                                        checkResult = null
                                    },
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                ) {
                                    Text("Cancel Replacement", color = StarlightMuted)
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SignalEmerald)
                                Text(
                                    "Saved in Android Keystore",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SignalEmerald,
                                )
                            }
                            NeonGlassOutlinedButton(
                                onClick = {
                                    checkResult = null
                                    replacing = true
                                },
                                accent = HorizonCyan,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Replace Key", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (provider == KeyProvider.GEMINI) {
                    GeminiModelSelectorCard(
                        selectedCategory = geminiModelCategory,
                        selectedLiveModelId = geminiLiveModel,
                        selectedStaticModelId = geminiStaticModel,
                        readActiveApiKey = {
                            if (editing && !cleanedInput.isNullOrBlank()) {
                                cleanedInput
                            } else if (saved) {
                                readExistingKey()
                            } else {
                                cleanedInput
                            }
                        },
                        onSelectCategory = onSelectGeminiModelCategory,
                        onSelectModel = { option ->
                            if (option.category == GeminiModelCategory.LIVE) {
                                onSelectGeminiLiveModel(option.id)
                            } else {
                                onSelectGeminiStaticModel(option.id)
                            }
                        },
                    )
                } else if (provider == KeyProvider.OPEN_ROUTER && catalog != null) {
                    OpenRouterModelSelectorCard(
                        catalog = catalog,
                        currentChoice = currentActionChoice,
                        onSelectChoice = onSelectActionChoice,
                        readActiveApiKey = {
                            if (editing && !cleanedInput.isNullOrBlank()) {
                                cleanedInput
                            } else if (saved) {
                                readExistingKey()
                            } else {
                                cleanedInput
                            }
                        },
                        onOpenProviderPicker = onOpenProviderPicker,
                    )
                }

                // Test Connection
                NeonGlassCard(
                    cornerRadius = 18.dp,
                    accent = when (checkResult?.ok) {
                        true -> SignalEmerald
                        false -> SignalAmber
                        null -> NeonBlue
                    },
                    highlighted = checkResult != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(enabled = !testing && (!editing || cleanedInput != null)) {
                                    val keyToTest = if (editing) cleanedInput else readExistingKey()
                                    if (keyToTest.isNullOrBlank()) {
                                        storageError = "Couldn’t read the saved key. Try again."
                                        return@clickable
                                    }
                                    checkResult = null
                                    testing = true
                                    scope.launch {
                                        checkResult = provider.check(keyToTest)
                                        testing = false
                                    }
                                }
                                .testTag("test_key_button"),
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = HorizonCyan)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Test Connection",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = StarlightWhite,
                                modifier = Modifier.weight(1f),
                            )
                            if (testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = HorizonCyan,
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = checkResult != null,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            checkResult?.let { result ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = if (result.ok) SignalEmerald else SignalAmber,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = result.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (result.ok) SignalEmerald else SignalAmber,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Checks the key with ${provider.displayName} without sending audio or screenshots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StarlightMuted,
                        )
                    }
                }

                // Links & Removal
                NeonGlassCard(
                    cornerRadius = 18.dp,
                    accent = HorizonCyan,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ScrollableRectMinHeight)
                                .clickable {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.dashboardUrl)))
                                }
                                .padding(horizontal = 18.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = HorizonCyan,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Get API key from ${provider.displayName}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = HorizonCyan,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        if (provider == KeyProvider.GEMINI) {
                            NeonGlassDivider(modifier = Modifier.padding(start = 50.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ScrollableRectMinHeight)
                                    .clickable { editingBackend = true }
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                                    .testTag("live_backend_row"),
                            ) {
                                Icon(
                                    Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = if (liveBackendUrl.isNotBlank()) SignalEmerald else HorizonCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Live Token Backend",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = StarlightWhite,
                                    )
                                    Text(
                                        text = liveBackendUrl.ifBlank { "Optional self-hosted relay server URL" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StarlightMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = StarlightMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        if (!editing) {
                            NeonGlassDivider(modifier = Modifier.padding(start = 50.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ScrollableRectMinHeight)
                                    .clickable { confirmingRemove = true }
                                    .padding(horizontal = 18.dp)
                                    .testTag("remove_key_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = null,
                                    tint = SignalCrimson,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "Remove Key",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = SignalCrimson,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                storageError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = SignalCrimson)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (editingBackend) {
        var urlDraft by remember(liveBackendUrl) { mutableStateOf(liveBackendUrl) }
        var tokenDraft by remember { mutableStateOf("") }
        var testingBackend by remember { mutableStateOf(false) }
        var backendTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

        AlertDialog(
            onDismissRequest = { editingBackend = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(18.dp),
            title = { Text("Live Token Backend", color = StarlightWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Enter your self-hosted relay server base URL (HTTPS or localhost). Used only when Custom Token Backend is selected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StarlightMuted,
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = {
                            urlDraft = it
                            backendTestResult = null
                        },
                        label = { Text("Backend URL") },
                        placeholder = { Text("https://relay.example.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = neonTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_backend_url_input"),
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("Optional Bearer Token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        colors = neonTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NeonGlassOutlinedButton(
                        onClick = {
                            val candidate = urlDraft.trim()
                            if (candidate.isBlank()) return@NeonGlassOutlinedButton
                            testingBackend = true
                            backendTestResult = null
                            scope.launch {
                                backendTestResult = onTestLiveBackend(candidate)
                                testingBackend = false
                            }
                        },
                        enabled = !testingBackend && urlDraft.isNotBlank(),
                        accent = HorizonCyan,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (testingBackend) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = HorizonCyan,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Test Backend Connection")
                    }
                    backendTestResult?.let { (ok, msg) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (ok) SignalEmerald else SignalAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) SignalEmerald else SignalAmber,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                NeonPrimaryButton(
                    onClick = {
                        onSaveLiveBackend(
                            urlDraft.trim(),
                            tokenDraft.trim().takeIf { it.isNotEmpty() },
                        )
                        editingBackend = false
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBackend = false }) {
                    Text("Cancel", color = StarlightMuted)
                }
            },
        )
    }

    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(18.dp),
            title = { Text("Remove ${provider.displayName} key?", color = StarlightWhite) },
            text = {
                Text(
                    "This deletes the key from this device. It won’t revoke it at ${provider.displayName}.",
                    color = StarlightMuted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingRemove = false
                        if (onRemoveKey()) {
                            saved = false
                            draft = ""
                            replacing = false
                            checkResult = null
                        } else {
                            storageError = "Couldn’t remove the key. Try again."
                        }
                    },
                ) {
                    Text("Remove", color = SignalCrimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = false }) {
                    Text("Cancel", color = StarlightWhite)
                }
            },
        )
    }
}
