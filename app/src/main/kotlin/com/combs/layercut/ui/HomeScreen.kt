package com.combs.layercut.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.combs.layercut.R
import com.combs.layercut.core.ProjectSummary
import com.combs.layercut.core.formatTimecode

private const val GRID_COLUMNS = 2
private const val COVER_ASPECT = 0.8f
private const val COVER_PX = 480

/** Lists saved projects as a grid of covers and lets the user start, open, rename, or delete one. */
@Composable
fun HomeScreen(
    projects: List<ProjectSummary>,
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var renaming by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleting by remember { mutableStateOf<ProjectSummary?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Canvas)
            .safeDrawingPadding()
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(top = 20.dp, bottom = 16.dp),
        )
        Button(
            onClick = onNew,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            Icon(EditorIcons.Add, contentDescription = null)
            Text(
                stringResource(R.string.new_project),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            text = stringResource(R.string.home_title),
            style = MaterialTheme.typography.titleSmall,
            color = Palette.TextSecondary,
            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
        )
        if (projects.isEmpty()) {
            Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLUMNS),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(projects, key = { it.id }) { project ->
                ProjectCard(
                    project = project,
                    onOpen = { onOpen(project.id) },
                    onRename = { renaming = project },
                    onDelete = { deleting = project },
                )
            }
        }
    }

    renaming?.let { target ->
        RenameDialog(
            initialName = target.name,
            onConfirm = { name ->
                onRename(target.id, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body, target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(target.id)
                    deleting = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ProjectCard(project: ProjectSummary, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val edited = DateUtils.getRelativeTimeSpanString(project.updatedAtMs).toString()
    var menuOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(COVER_ASPECT)
                .clip(MaterialTheme.shapes.medium)
                .background(Palette.PanelRaised)
                .clickable(onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            Cover(project.cover)
            Text(
                text = formatTimecode(project.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(edited, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1)
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(EditorIcons.More, contentDescription = stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(EditorIcons.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        leadingIcon = { Icon(EditorIcons.Delete, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

/** The project's first picture, or a film icon when it has none yet. */
@Composable
private fun Cover(cover: ProjectSummary.Cover?) {
    val bitmap by rememberThumbnail(cover?.uri.orEmpty(), cover?.isVideo == true, cover?.atMs ?: 0L, COVER_PX)
    val picture = bitmap
    if (picture != null) {
        val description = stringResource(R.string.project_cover)
        Image(
            bitmap = picture,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Icon(EditorIcons.Film, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(36.dp))
    }
}

@Composable
private fun RenameDialog(initialName: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.project_name_label)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
