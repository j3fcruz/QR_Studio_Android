@file:OptIn(ExperimentalMaterial3Api::class)

package com.patronhubdevs.qrstudio.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.feature.common.LocalShieldBridge
import com.patronhubdevs.qrstudio.feature.common.PayloadSheetContent
import com.patronhubdevs.qrstudio.feature.common.VerdictBadge
import com.patronhubdevs.qrstudio.feature.common.rememberReputationController
import com.patronhubdevs.qrstudio.ui.components.EmptyState
import com.patronhubdevs.qrstudio.ui.components.ErrorState
import com.patronhubdevs.qrstudio.ui.components.LoadingState
import com.patronhubdevs.qrstudio.ui.components.icon
import java.text.DateFormat
import java.util.Date

class LibraryActions(
    val onQuery: (String) -> Unit,
    val onKind: (ItemKind?) -> Unit,
    val onFavoritesOnly: (Boolean) -> Unit,
    val onCategory: (PayloadType?) -> Unit,
    val onFolder: (String?) -> Unit,
    val onClearFilters: () -> Unit,
    val onOpen: (LibraryItem) -> Unit,
    val onToggleFavorite: (LibraryItem) -> Unit,
    val onRename: (String, String) -> Unit,
    val onDuplicate: (String) -> Unit,
    val onDelete: (String) -> Unit,
    val onMove: (String, String?) -> Unit,
    val onEdit: (String) -> Unit,
    val onCreateFolder: (String) -> Unit,
    val onRenameFolder: (String, String) -> Unit,
    val onDeleteFolder: (String) -> Unit,
)

@Composable
fun LibraryRoute(vm: LibraryViewModel, reputationProvider: ReputationProvider, onEdit: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val reputation = rememberReputationController(reputationProvider)
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }
    val actions = remember(vm) {
        LibraryActions(
            vm::setQuery, vm::setKind, vm::setFavoritesOnly, vm::setCategory, vm::setFolder, vm::clearFilters,
            { vm.select(it.id) }, vm::toggleFavorite, vm::rename, vm::duplicate, vm::delete, vm::moveToFolder,
            { id -> vm.select(null); onEdit(id) }, vm::createFolder, vm::renameFolder, vm::deleteFolder,
        )
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        LibraryContent(state, actions)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
    state.selected?.let { item ->
        DetailSheet(item, state.folders, reputation, actions, onDismiss = { vm.select(null) })
    }
}

@Composable
fun LibraryContent(state: LibraryUiState, actions: LibraryActions, modifier: Modifier = Modifier) {
    var folderDialog by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().testTag("library_content")) {
        OutlinedTextField(
            value = state.filter.query, onValueChange = actions.onQuery, singleLine = true, label = { Text("Search your library") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (state.filter.query.isNotEmpty()) ({ IconButton(onClick = { actions.onQuery("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear search") } }) else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("library_search"),
        )
        FilterRow(state, actions, onManageFolders = { folderDialog = true })
        HorizontalDivider()
        when {
            state.loading -> LoadingState("Loading your library…")
            state.loadError != null -> ErrorState(state.loadError)
            state.items.isEmpty() && state.isFiltered -> EmptyState(Icons.Rounded.Search, "Nothing matches", "Try a different search or clear the filters.") {
                OutlinedButton(onClick = actions.onClearFilters) { Text("Clear filters") }
            }
            state.items.isEmpty() -> EmptyState(Icons.Rounded.Folder, "Your library is empty", "Codes you scan or create show up here, with favorites, folders and search.")
            else -> LazyColumn(Modifier.fillMaxSize().testTag("library_list")) {
                items(state.items, key = { it.id }) { item -> ItemRow(item, actions) }
            }
        }
    }
    if (folderDialog) ManageFoldersDialog(state.folders, actions, onDismiss = { folderDialog = false })
}

@Composable
private fun FilterRow(state: LibraryUiState, actions: LibraryActions, onManageFolders: () -> Unit) {
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp).testTag("library_filters")) {
        item { FilterChip(selected = state.filter.kind == null, onClick = { actions.onKind(null) }, label = { Text("All") }) }
        item { FilterChip(selected = state.filter.kind == ItemKind.SCANNED, onClick = { actions.onKind(ItemKind.SCANNED) }, label = { Text("Scanned") }) }
        item { FilterChip(selected = state.filter.kind == ItemKind.GENERATED, onClick = { actions.onKind(ItemKind.GENERATED) }, label = { Text("Created") }) }
        item {
            FilterChip(selected = state.filter.favoritesOnly, onClick = { actions.onFavoritesOnly(!state.filter.favoritesOnly) }, label = { Text("Favorites") },
                leadingIcon = { Icon(if (state.filter.favoritesOnly) Icons.Rounded.Star else Icons.Rounded.StarBorder, contentDescription = null) })
        }
        item {
            var open by remember { mutableStateOf(false) }
            Column {
                FilterChip(selected = state.filter.category != null, onClick = { open = true }, label = { Text(state.filter.category?.label ?: "Category") })
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("All categories") }, onClick = { actions.onCategory(null); open = false })
                    PayloadType.values().forEach { t -> DropdownMenuItem(text = { Text(t.label) }, leadingIcon = { Icon(t.icon(), contentDescription = null) }, onClick = { actions.onCategory(t); open = false }) }
                }
            }
        }
        item {
            var open by remember { mutableStateOf(false) }
            Column {
                FilterChip(selected = state.filter.folderId != null, onClick = { open = true }, label = { Text(state.folders.firstOrNull { it.id == state.filter.folderId }?.name ?: "Folder") },
                    leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null) })
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("All folders") }, onClick = { actions.onFolder(null); open = false })
                    state.folders.forEach { f -> DropdownMenuItem(text = { Text(f.name) }, onClick = { actions.onFolder(f.id); open = false }) }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Manage folders…") }, onClick = { open = false; onManageFolders() })
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: LibraryItem, actions: LibraryActions) {
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val date = remember(item.createdAt) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.createdAt)) }
    val bridge = LocalShieldBridge.current
    val verdict = remember(item.id, item.content, bridge) { if (bridge != null && item.payloadType == PayloadType.URL && !item.unreadable) bridge.quickAssess(item.content).verdict else null }
    ListItem(
        overlineContent = verdict?.let { v -> { VerdictBadge(v) } },
        headlineContent = { Text(item.title, maxLines = 1) },
        supportingContent = { Text("${if (item.sensitive) "Encrypted · " else ""}${if (item.kind == ItemKind.GENERATED) "Created" else "Scanned"} · ${item.payloadType.label} · $date", maxLines = 1) },
        leadingContent = { Icon(item.payloadType.icon(), contentDescription = item.payloadType.label) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.onToggleFavorite(item) }, modifier = Modifier.testTag("favorite_${item.id}")) {
                    Icon(if (item.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, contentDescription = if (item.favorite) "Remove ${item.title} from favorites" else "Add ${item.title} to favorites")
                }
                Column {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More actions for ${item.title}") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; actions.onEdit(item.id) })
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; rename = true })
                        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; actions.onDuplicate(item.id) })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
        },
        modifier = Modifier.clickable { actions.onOpen(item) }.testTag("item_${item.id}"),
    )
    if (rename) TextPromptDialog("Rename", "Title", item.title, onDismiss = { rename = false }) { actions.onRename(item.id, it); rename = false }
    if (confirmDelete) ConfirmDeleteDialog(item.title, onDismiss = { confirmDelete = false }) { actions.onDelete(item.id); confirmDelete = false }
}

@Composable
private fun DetailSheet(item: LibraryItem, folders: List<Folder>, reputation: com.patronhubdevs.qrstudio.feature.common.ReputationController, actions: LibraryActions, onDismiss: () -> Unit) {
    val payload = remember(item.content) { PayloadParser.parse(item.content) }
    var rename by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(item.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp).testTag("detail_title"))
        if (item.unreadable) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This item is encrypted with a key that is not available on this device (for example after a restore, a new phone or a reinstall), or it was modified. It cannot be opened, but you can still rename, move or delete it.",
                    modifier = Modifier.testTag("unreadable_note"), style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { rename = true }) { Text("Rename") }
                OutlinedButton(onClick = { move = true }) { Text("Move to folder") }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("unreadable_delete")) { Text("Delete") }
            }
        }
        else PayloadSheetContent(payload, item.content, item.format.label, reputation, sensitive = item.sensitive, sensitiveNote = if (item.sensitive) "Stored encrypted on this device (Android Keystore)." else null, extraActions = {
            OutlinedButton(onClick = { actions.onToggleFavorite(item) }) { Text(if (item.favorite) "Unfavorite" else "Favorite") }
            OutlinedButton(onClick = { actions.onEdit(item.id) }) { Text(if (item.kind == ItemKind.GENERATED) "Edit" else "Create QR from this") }
            OutlinedButton(onClick = { rename = true }) { Text("Rename") }
            OutlinedButton(onClick = { actions.onDuplicate(item.id) }) { Text("Duplicate") }
            OutlinedButton(onClick = { move = true }) { Text("Move to folder") }
            OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
        })
    }
    if (rename) TextPromptDialog("Rename", "Title", item.title, onDismiss = { rename = false }) { actions.onRename(item.id, it); rename = false }
    if (confirmDelete) ConfirmDeleteDialog(item.title, onDismiss = { confirmDelete = false }) { actions.onDelete(item.id); confirmDelete = false }
    if (move) {
        AlertDialog(
            onDismissRequest = { move = false }, title = { Text("Move to folder") },
            text = {
                Column {
                    TextButton(onClick = { actions.onMove(item.id, null); move = false }) { Text("No folder") }
                    folders.forEach { f -> TextButton(onClick = { actions.onMove(item.id, f.id); move = false }) { Text(f.name) } }
                    if (folders.isEmpty()) Text("Create a folder first from the Folder filter above.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { move = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ManageFoldersDialog(folders: List<Folder>, actions: LibraryActions, onDismiss: () -> Unit) {
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Folder?>(null) }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Folders") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it.take(60) }, label = { Text("New folder name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("new_folder_name"))
                OutlinedButton(onClick = { actions.onCreateFolder(newName); newName = "" }, enabled = newName.isNotBlank(), modifier = Modifier.testTag("create_folder")) { Text("Create folder") }
                folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = { renaming = f }) { Text("Rename") }
                        TextButton(onClick = { deleting = f }) { Text("Delete") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
    renaming?.let { f -> TextPromptDialog("Rename folder", "Name", f.name, onDismiss = { renaming = null }) { actions.onRenameFolder(f.id, it); renaming = null } }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Delete folder “${f.name}”?") },
            text = { Text("The codes inside are kept; they just move out of the folder.") },
            confirmButton = { TextButton(onClick = { actions.onDeleteFolder(f.id); deleting = null }) { Text("Delete folder") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TextPromptDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(200) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("prompt_input")) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDeleteDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Delete “$title”?") }, text = { Text("This removes it from your library. It cannot be undone.") },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm_delete")) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
