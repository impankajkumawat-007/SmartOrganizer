package com.smartorganizer.agent.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.smartorganizer.agent.bridge.HttpBridgeConfig
import com.smartorganizer.agent.bridge.lanIpv4Address
import com.smartorganizer.agent.data.OrganizerFolder
import com.smartorganizer.agent.llm.ModelCatalog
import com.smartorganizer.agent.llm.OrganizerModel
import com.smartorganizer.agent.runtime.OrganizerUiState
import com.smartorganizer.agent.ui.theme.Danger
import com.smartorganizer.agent.ui.theme.Gold
import com.smartorganizer.agent.ui.theme.Ink
import com.smartorganizer.agent.ui.theme.Moss

@Composable
fun HomeRoute(viewModel: OrganizerViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.setWatchFolder(uri)
        }
    }

    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importModel(uri)
    }

    var sampleUri by remember { mutableStateOf<Uri?>(null) }
    var sampleName by remember { mutableStateOf<String?>(null) }
    val samplePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            sampleUri = uri
            sampleName = DocumentFile.fromSingleUri(context, uri)?.name ?: "Selected file"
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshModel()
        if (Build.VERSION.SDK_INT >= 33) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = HomeDestination,
        modifier = Modifier.fillMaxSize(),
    ) {
        composable(HomeDestination) {
            HomeScreen(
        state = state,
        onSelectModel = viewModel::setSelectedModel,
        onTokenChange = viewModel::setHuggingFaceToken,
        onDownload = viewModel::startDownload,
        onCancelDownload = viewModel::cancelDownload,
        onImportModel = { modelPicker.launch(arrayOf("*/*")) },
        onPickFolder = {
            val initial = state.watchFolderUri?.let { Uri.parse(it) }
            folderPicker.launch(initial)
        },
        onToggleWatch = {
            if (state.watching) viewModel.stopWatching() else viewModel.startWatching()
        },
        onToggleHttpBridge = viewModel::setHttpBridgeEnabled,
        onToggleHttpBridgeLan = viewModel::setHttpBridgeAllowLan,
        onCopyHttpBridgeToken = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Smart Organizer bridge token", state.httpBridgeToken))
            viewModel.markHttpBridgeTokenCopied()
        },
        onRotateHttpBridgeToken = viewModel::rotateHttpBridgeToken,
        onAddFolder = viewModel::addFolder,
        onRemoveFolder = viewModel::removeFolder,
        onResetFolders = viewModel::resetFolders,
        sampleFileName = sampleName,
        onPickSample = { samplePicker.launch(arrayOf("*/*")) },
        onCreateCategoryFromSample = { name, hint ->
            val uri = sampleUri
            if (uri != null) {
                viewModel.createCategoryFromSample(uri, name, hint)
                sampleUri = null
                sampleName = null
            }
        },
        onExportTraining = viewModel::exportTrainingData,
        onOpenRecent = { navController.navigate(RecentDestination) },
            )
        }
        composable(RecentDestination) {
            RecentlySortedScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onCorrectFolder = viewModel::correctFolder,
                onCreateCategory = viewModel::createCategoryFromSorted,
            )
        }
    }
}

private const val HomeDestination = "home"
private const val RecentDestination = "recent"

@Composable
private fun HomeScreen(
    state: OrganizerUiState,
    onSelectModel: (OrganizerModel) -> Unit,
    onTokenChange: (String) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onImportModel: () -> Unit,
    onPickFolder: () -> Unit,
    onToggleWatch: () -> Unit,
    onToggleHttpBridge: (Boolean) -> Unit,
    onToggleHttpBridgeLan: (Boolean) -> Unit,
    onCopyHttpBridgeToken: () -> Unit,
    onRotateHttpBridgeToken: () -> Unit,
    onAddFolder: (String, String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onResetFolders: () -> Unit,
    sampleFileName: String?,
    onPickSample: () -> Unit,
    onCreateCategoryFromSample: (String, String) -> Unit,
    onExportTraining: () -> Unit,
    onOpenRecent: () -> Unit,
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text("Smart Organizer", style = MaterialTheme.typography.headlineLarge, color = Ink)
                Text(
                    "Drop files into one folder. ML Kit reads text; the selected model files them into your folders.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FailureBanner(state)
            ModelCard(state, onSelectModel, onTokenChange, onDownload, onCancelDownload, onImportModel)
            FolderCard(state, onPickFolder, onToggleWatch)
            HttpBridgeCard(
                state,
                onToggleHttpBridge,
                onToggleHttpBridgeLan,
                onCopyHttpBridgeToken,
                onRotateHttpBridgeToken,
            )
            CategoriesCard(
                state,
                onAddFolder,
                onRemoveFolder,
                onResetFolders,
                onExportTraining,
                sampleFileName,
                onPickSample,
                onCreateCategoryFromSample,
            )
            Button(
                onClick = onOpenRecent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    if (state.recentFiles.isEmpty()) {
                        "Recently sorted"
                    } else {
                        "Recently sorted (${state.recentFiles.size})"
                    },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelCard(
    state: OrganizerUiState,
    onSelectModel: (OrganizerModel) -> Unit,
    onTokenChange: (String) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onImportModel: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val model = state.selectedModel
    SectionCard(icon = Icons.Outlined.Memory, title = "On-device model") {
        Text(
            "ML Kit OCR runs on every image and PDF. Pick a model, then download it once like before.",
            style = MaterialTheme.typography.bodyMedium,
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { if (!state.downloading && !state.watching) expanded = it },
        ) {
            OutlinedTextField(
                value = "${model.displayName}  ·  ${model.displaySize}",
                onValueChange = {},
                readOnly = true,
                enabled = !state.downloading && !state.watching,
                label = { Text("Selected model") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !state.downloading && !state.watching)
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                ModelCatalog.all.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("${option.displayName}  ·  ${option.displaySize}")
                                Text(
                                    if (option.supportsVision) "Vision + OCR" else "OCR text only",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = {
                            onSelectModel(option)
                            expanded = false
                        },
                    )
                }
            }
        }
        Text(model.summary, style = MaterialTheme.typography.bodyMedium)
        if (state.modelReady) {
            StatusRow("${model.displayName} ready", Moss)
        }
        if (state.engineReady) {
            StatusRow("Loaded in memory", Moss)
        }
        Text(state.statusMessage, style = MaterialTheme.typography.bodyMedium)
        if (state.downloading) {
            LinearProgressIndicator(
                progress = { state.downloadFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = Gold,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (!state.modelReady) {
            OutlinedTextField(
                value = state.huggingFaceToken,
                onValueChange = onTokenChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Hugging Face token (if the model is gated)") },
                singleLine = true,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.modelReady && !state.downloading) {
                Button(onClick = onDownload) { Text("Download once") }
                OutlinedButton(onClick = onImportModel) { Text("Import file") }
            }
            if (state.downloading) {
                OutlinedButton(onClick = onCancelDownload) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun FolderCard(
    state: OrganizerUiState,
    onPickFolder: () -> Unit,
    onToggleWatch: () -> Unit,
) {
    SectionCard(icon = Icons.Outlined.FolderOpen, title = "Inbox folder") {
        Text(
            "Pick the parent folder to watch. Category folders (Grocery, Application, …) are created inside it.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            state.watchFolderName ?: "No folder selected",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "On Android 16+, Gemini can scan this same folder and sort files without opening the app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.processingName != null) {
            Text("Sorting ${state.processingName}", color = Moss, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickFolder) { Text("Choose folder") }
            Button(
                onClick = onToggleWatch,
                enabled = state.watching || (state.modelReady && !state.watchFolderUri.isNullOrBlank()),
            ) {
                Icon(
                    imageVector = if (state.watching) Icons.Outlined.PauseCircle else Icons.Outlined.PlayCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(if (state.watching) "Stop watching" else "Start watching")
            }
        }
    }
}

@Composable
private fun HttpBridgeCard(
    state: OrganizerUiState,
    onToggleHttpBridge: (Boolean) -> Unit,
    onToggleHttpBridgeLan: (Boolean) -> Unit,
    onCopyHttpBridgeToken: () -> Unit,
    onRotateHttpBridgeToken: () -> Unit,
) {
    val loopbackUrl = "http://${HttpBridgeConfig.LOOPBACK_HOST}:${state.httpBridgePort}"
    val lanIp = lanIpv4Address()
    val lanUrl = lanIp?.let { "http://$it:${state.httpBridgePort}" }
    val tokenPreview = if (state.httpBridgeToken.isBlank()) {
        "A token is created when you turn the bridge on."
    } else {
        state.httpBridgeToken
    }
    SectionCard(icon = Icons.Outlined.Link, title = "HTTP bridge") {
        Text(
            "Let Cursor on a Mac or another app on this phone call inbox status, organize, and watch over HTTP. Off by default.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Enable bridge", style = MaterialTheme.typography.titleMedium)
            Switch(
                checked = state.httpBridgeEnabled,
                onCheckedChange = onToggleHttpBridge,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Allow Wi‑Fi clients", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Off: only this phone and adb forward from a Mac. On: any device on the same Wi‑Fi with the token.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.httpBridgeAllowLan,
                onCheckedChange = onToggleHttpBridgeLan,
                enabled = state.httpBridgeEnabled,
            )
        }
        if (state.httpBridgeEnabled) {
            StatusRow(
                text = state.httpBridgeListening?.let { "Listening on $it" } ?: "Starting…",
                color = Moss,
            )
            Text("Loopback (Mac via adb forward)", style = MaterialTheme.typography.titleMedium)
            Text(loopbackUrl, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "adb forward tcp:${state.httpBridgePort} tcp:${state.httpBridgePort}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.httpBridgeAllowLan) {
                Text("Wi‑Fi URL", style = MaterialTheme.typography.titleMedium)
                Text(
                    lanUrl ?: "No IPv4 address yet. Join Wi‑Fi and toggle the bridge.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Text("Bearer token", style = MaterialTheme.typography.titleMedium)
        Text(
            tokenPreview,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onCopyHttpBridgeToken,
                enabled = state.httpBridgeToken.isNotBlank(),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Copy token")
            }
            IconButton(
                onClick = onRotateHttpBridgeToken,
                enabled = state.httpBridgeToken.isNotBlank(),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Replace token")
            }
        }
        Text(
            "curl -H \"Authorization: Bearer <token>\" $loopbackUrl/v1/inbox/status",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoriesCard(
    state: OrganizerUiState,
    onAddFolder: (String, String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onResetFolders: () -> Unit,
    onExportTraining: () -> Unit,
    sampleFileName: String?,
    onPickSample: () -> Unit,
    onCreateCategoryFromSample: (String, String) -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var newHint by remember { mutableStateOf("") }
    var sampleFolder by remember { mutableStateOf("") }
    var sampleHint by remember { mutableStateOf("") }
    val sampleFolderReady = folderNameAllowed(sampleFolder)
    val inboxReady = !state.watchFolderUri.isNullOrBlank()
    SectionCard(icon = Icons.Outlined.CreateNewFolder, title = "Folders") {
        Text(
            "The model must pick one of these names. Add Grocery, Application, or any custom folder. Low confidence goes to Review.",
            style = MaterialTheme.typography.bodyMedium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.folders.forEach { folder ->
                FilterChip(
                    selected = true,
                    onClick = {
                        if (!folder.name.equals(OrganizerFolder.OTHER, ignoreCase = true)) {
                            onRemoveFolder(folder.name)
                        }
                    },
                    label = { Text(folder.name) },
                )
            }
        }
        Text(
            "Tap a chip to remove it (Other stays). Add new folders below.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = newName,
            onValueChange = { newName = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("New folder name") },
            singleLine = true,
        )
        OutlinedTextField(
            value = newHint,
            onValueChange = { newHint = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Short hint for the model (optional)") },
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (newName.isNotBlank()) {
                        onAddFolder(newName, newHint)
                        newName = ""
                        newHint = ""
                    }
                },
                enabled = newName.isNotBlank(),
            ) { Text("Add folder") }
            OutlinedButton(onClick = onResetFolders) { Text("Reset defaults") }
        }
        Text("New category from a sample", style = MaterialTheme.typography.titleMedium)
        Text(
            "Pick one example file and the folder name it should move into. The file is filed under your inbox, and that folder is used for later sorting.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = onPickSample) {
            Text(if (sampleFileName == null) "Choose sample file" else "Change sample file")
        }
        if (sampleFileName != null) {
            Text(
                "Sample: $sampleFileName",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        OutlinedTextField(
            value = sampleFolder,
            onValueChange = { sampleFolder = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Folder name") },
            singleLine = true,
        )
        OutlinedTextField(
            value = sampleHint,
            onValueChange = { sampleHint = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Short hint for the model (optional)") },
            singleLine = true,
        )
        if (sampleFolder.isNotBlank() && !sampleFolderReady) {
            Text(
                "Other and Review are reserved. Pick a new folder name.",
                style = MaterialTheme.typography.bodyMedium,
                color = Danger,
            )
        }
        if (!inboxReady) {
            Text(
                "Choose an inbox folder first so the sample has somewhere to move.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "Leave the hint blank to use text from the sample as the example.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                onCreateCategoryFromSample(sampleFolder, sampleHint)
                sampleFolder = ""
                sampleHint = ""
            },
            enabled = sampleFileName != null && sampleFolderReady && inboxReady,
        ) { Text("Create category and move file") }
        Text(
            "Training corrections saved: ${state.trainingExampleCount}",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
            onClick = onExportTraining,
            enabled = state.trainingExampleCount > 0,
        ) {
            Text("Export training JSONL")
        }
        state.lastExportPath?.let { path ->
            Text(path, style = MaterialTheme.typography.bodyMedium, color = Moss)
        }
    }
}

@Composable
internal fun FailureBanner(state: OrganizerUiState) {
    val message = state.errorMessage ?: return
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFECEC)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = Danger)
                Text("Error", style = MaterialTheme.typography.titleLarge, color = Danger)
            }
            Text(
                text = message,
                color = Danger,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null, tint = Gold)
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun StatusRow(text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, color = color, fontWeight = FontWeight.Medium)
    }
}
