package com.combs.layercut.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.combs.layercut.R

private const val MAX_TEXT_LENGTH = 200
private const val STICKER_CELL_DP = 56
private const val STICKER_FONT_SP = 30
private val STICKER_HEIGHT = 280.dp

/** The emoji offered as stickers. Each is rendered like a title, so any emoji the phone can draw works. */
val STICKERS = listOf(
    "😀", "😂", "😍", "😎", "🤩", "😭", "🤔", "😡",
    "👍", "👏", "🙌", "💪", "👋", "🙏", "❤️", "💔",
    "🔥", "⭐", "✨", "🎉", "🎊", "🏆", "💥", "💯",
    "✅", "❌", "⚡", "🌈", "☀️", "🌙", "🎵", "📸",
    "🌟", "💡", "🚀", "💰", "👑", "🍀", "🌿", "🐾",
)

@Composable
fun AddTextDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_text)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_TEXT_LENGTH) },
                label = { Text(stringResource(R.string.text_content)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun StickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val label = stringResource(R.string.sticker_item)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_sticker)) },
        text = {
            LazyVerticalGrid(columns = GridCells.Adaptive(STICKER_CELL_DP.dp), modifier = Modifier.heightIn(max = STICKER_HEIGHT)) {
                items(STICKERS) { emoji ->
                    Text(
                        text = emoji,
                        fontSize = STICKER_FONT_SP.sp,
                        modifier = Modifier
                            .padding(4.dp)
                            .semantics { contentDescription = "$label $emoji" }
                            .clickable(role = Role.Button) { onPick(emoji) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
