package com.pathtrace.tracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pathtrace.tracker.ui.MainViewModel
import com.pathtrace.tracker.ui.PathTraceRootScreen
import com.pathtrace.tracker.ui.theme.PathTraceTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PathTraceTheme {
                val vm: MainViewModel = viewModel()
                PathTraceRootScreen(viewModel = vm)
            }
        }
    }
}
