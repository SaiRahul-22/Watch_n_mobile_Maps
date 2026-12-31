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
            // Keep the watch screen on from the moment a destination is set until arrival
            // or until the phone cancels the route. Then the watch may sleep again.
            val live = state.state
            val destinationSet = live != null && !live.arrived &&
                (live.navActive || live.routeVersion != 0 || live.destinationLat != null || state.route != null)
            LaunchedEffect(destinationSet) {
                if (destinationSet) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    window.decorView.keepScreenOn = true
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    window.decorView.keepScreenOn = false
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
                    onViewportSize = viewModel::onViewportSize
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
        window.decorView.keepScreenOn = false
        viewModel.onUiHidden()
        super.onStop()
    }

    /** Swipe back or the watch back gesture must not close the app. Close with the watch button. */
    @Deprecated("Deprecated in Android, but it is the back handler on Wear OS 2 (targetSdk 28).")
    override fun onBackPressed() {
        // Ignore. The app closes only with the physical watch button.
    }
}
