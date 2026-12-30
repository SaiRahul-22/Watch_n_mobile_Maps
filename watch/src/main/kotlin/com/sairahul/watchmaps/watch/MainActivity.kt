package com.sairahul.watchmaps.watch

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.MaterialTheme

class MainActivity : ComponentActivity() {
    private val viewModel: WatchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        setContent {
            val state by viewModel.ui.collectAsStateWithLifecycle()
            // Keep the watch screen on only during live navigation, not in preview,
            // so a set destination does not drain the watch battery.
            val keepAwake = state.state?.let { it.navActive && !it.arrived } == true
            LaunchedEffect(keepAwake) {
                if (keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            MaterialTheme {
                WatchScreen(
                    state = state,
                    onZoomIn = viewModel::zoomIn,
                    onZoomOut = viewModel::zoomOut,
                    onRecenter = viewModel::recenter,
                    onDrag = viewModel::onDrag,
                    onVisibleTiles = viewModel::onVisibleTiles,
                    onExit = { finish() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onUiVisible()
    }

    override fun onStop() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        viewModel.onUiHidden()
        super.onStop()
    }
}
