package com.sairahul.watchmaps.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val viewModel: PhoneViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val granted = fine || coarse
        val permanentlyDenied = !granted &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_FINE_LOCATION) &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        viewModel.onLocationPermissionResult(granted, permanentlyDenied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        setContent {
            val state by viewModel.ui.collectAsStateWithLifecycle()
            LaunchedEffect(state.darkMode) {
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !state.darkMode
            }
            WatchMapsTheme(dark = state.darkMode) {
                LaunchedEffect(Unit) { viewModel.maybeAskPermissionOnFirstRun() }
                PhoneRoot(
                    state = state,
                    onOpenSearch = viewModel::openSearch,
                    onCloseSearch = viewModel::closeSearch,
                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                    onSearchSubmit = viewModel::submitSearch,
                    onSelectPlace = { place, originFallback -> viewModel.selectPlace(place, originFallback) },
                    onToggleSaved = viewModel::toggleSaved,
                    onMyLocation = viewModel::myLocation,
                    onToggleDarkMode = viewModel::toggleDarkMode,
                    onSelectMode = viewModel::setMode,
                    onUserPanned = viewModel::onUserMapPanned,
                    onUserZoomed = viewModel::onUserMapZoomed,
                    onStartNavigation = viewModel::startNavigation,
                    onStopNavigation = viewModel::stopNavigation,
                    onRetryRoute = viewModel::retryRoute,
                    onClearMessage = viewModel::clearMessage,
                    onPermissionAllow = { launchPermissionRequest() },
                    onPermissionDismiss = viewModel::dismissPermissionDialog,
                    onOpenSettings = { openAppSettings() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setLocationPermission(hasLocationPermission())
        viewModel.onUiVisible()
    }

    override fun onStop() {
        viewModel.onUiHidden()
        super.onStop()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun launchPermissionRequest() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}
