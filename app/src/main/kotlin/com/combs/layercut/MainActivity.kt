package com.combs.layercut

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.combs.layercut.ui.EditorScreen
import com.combs.layercut.ui.HomeScreen
import com.combs.layercut.ui.LayerCutTheme
import com.combs.layercut.ui.Palette

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val previousCrash = CrashReporter.takeLastCrash(applicationContext)
        setContent {
            LayerCutTheme {
                Surface(color = Palette.Canvas) {
                    var crash by remember { mutableStateOf(previousCrash) }
                    crash?.let { trace -> CrashDialog(trace, onDismiss = { crash = null }) }
                    val viewModel: EditorViewModel = viewModel()
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    if (state.inEditor) {
                        EditorScreen(viewModel)
                    } else {
                        HomeScreen(
                            projects = state.projects,
                            onNew = viewModel::newProject,
                            onOpen = viewModel::openProject,
                            onRename = viewModel::renameProject,
                            onDelete = viewModel::deleteProject,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CrashDialog(trace: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.crash_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.crash_body))
                SelectionContainer {
                    Text(trace, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("LayerCut crash", trace))
            }) { Text(stringResource(R.string.crash_copy)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.crash_dismiss)) } },
    )
}
