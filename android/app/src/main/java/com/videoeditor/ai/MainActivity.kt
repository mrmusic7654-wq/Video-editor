package com.videoeditor.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.videoeditor.ai.ui.AppTheme
import com.videoeditor.ai.ui.EditorViewModel
import com.videoeditor.ai.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                val vm: EditorViewModel = viewModel()
                MainScreen(vm)
            }
        }
    }
}
