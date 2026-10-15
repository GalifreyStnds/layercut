package com.combs.layercut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.combs.layercut.ui.EditorScreen
import com.combs.layercut.ui.HomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(color = MaterialTheme.colorScheme.background) {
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
