package com.combs.layercut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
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
        setContent {
            LayerCutTheme {
                Surface(color = Palette.Canvas) {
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
