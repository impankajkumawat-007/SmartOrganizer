package com.smartorganizer.agent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartorganizer.agent.data.OrganizedFile
import com.smartorganizer.agent.data.OrganizerFolder
import com.smartorganizer.agent.runtime.OrganizerUiState
import com.smartorganizer.agent.ui.theme.Danger
import com.smartorganizer.agent.ui.theme.Ink
import com.smartorganizer.agent.ui.theme.Moss
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentlySortedScreen(
    state: OrganizerUiState,
    onBack: () -> Unit,
    onCorrectFolder: (Long, String) -> Unit,
    onCreateCategory: (Long, String, String) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Recently sorted", color = Ink) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.errorMessage != null) {
                item { FailureBanner(state) }
            }
            if (state.recentFiles.isEmpty()) {
                item {
                    Text("Nothing sorted yet. Add a PDF or photo to the inbox after watching starts.")
                }
            } else {
                items(state.recentFiles, key = { it.id }) { file ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            HistoryRow(file, state.folders, onCorrectFolder, onCreateCategory)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryRow(
    file: OrganizedFile,
    folders: List<OrganizerFolder>,
    onCorrectFolder: (Long, String) -> Unit,
    onCreateCategory: (Long, String, String) -> Unit,
) {
    var expanded by remember(file.id) { mutableStateOf(false) }
    var editingCategory by remember(file.id) { mutableStateOf(false) }
    var categoryName by remember(file.id) { mutableStateOf("") }
    var categoryHint by remember(file.id) { mutableStateOf("") }
    val choices = remember(folders) {
        (folders.map { it.name } + OrganizerFolder.REVIEW).distinct()
    }
    val canBecomeCategory = file.destinationFolder.equals(OrganizerFolder.OTHER, ignoreCase = true) ||
        file.destinationFolder.equals(OrganizerFolder.REVIEW, ignoreCase = true)
    val categoryReady = folderNameAllowed(categoryName)
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(file.originalName, fontWeight = FontWeight.SemiBold)
        Text(
            "${file.destinationFolder}  ·  ${(file.confidence * 100).toInt()}%  ·  ${
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(file.organizedAt))
            }",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (file.reason.isNotBlank()) {
            Text(file.reason, style = MaterialTheme.typography.bodyMedium)
        }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
        ) {
            OutlinedTextField(
                value = file.destinationFolder,
                onValueChange = {},
                readOnly = true,
                label = { Text("Correct folder") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { folder ->
                    DropdownMenuItem(
                        text = { Text(folder) },
                        onClick = {
                            expanded = false
                            if (!folder.equals(file.destinationFolder, ignoreCase = true)) {
                                onCorrectFolder(file.id, folder)
                            }
                        },
                    )
                }
            }
        }
        Text(
            "Changing the folder moves the file and saves a training example for later LoRA export.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (canBecomeCategory) {
            Text(
                "This file can be a new category. Edit it to name the folder it should move into.",
                style = MaterialTheme.typography.bodyMedium,
                color = Moss,
                fontWeight = FontWeight.Medium,
            )
            if (!editingCategory) {
                OutlinedButton(onClick = { editingCategory = true }) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("Edit")
                }
            } else {
                OutlinedTextField(
                    value = categoryName,
                    onValueChange = { categoryName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New folder name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = categoryHint,
                    onValueChange = { categoryHint = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Short hint for the model (optional)") },
                    singleLine = true,
                )
                if (categoryName.isNotBlank() && !categoryReady) {
                    Text(
                        "Other and Review are reserved. Pick a new folder name.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Danger,
                    )
                }
                Text(
                    "Leave the hint blank to use text from this file as the example.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onCreateCategory(file.id, categoryName, categoryHint)
                            editingCategory = false
                            categoryName = ""
                            categoryHint = ""
                        },
                        enabled = categoryReady,
                    ) { Text("Save as new category") }
                    OutlinedButton(onClick = { editingCategory = false }) { Text("Cancel") }
                }
            }
        }
    }
}

internal fun folderNameAllowed(name: String): Boolean {
    if (name.isBlank()) return false
    val safe = OrganizerFolder.sanitize(name)
    return !safe.equals(OrganizerFolder.OTHER, ignoreCase = true) &&
        !safe.equals(OrganizerFolder.REVIEW, ignoreCase = true)
}
