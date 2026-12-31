package com.sairahul.watchmaps.phone

import android.Manifest
import android.content.Intent
import android.os.Build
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

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Bluetooth link starts on the next heartbeat when allowed. */ }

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
                    onSelectMapStyle = viewModel::setMapStyle,
                    onSelectMode = viewModel::setMode,
                    onUserPanned = viewModel::onUserMapPanned,
                    onUserZoomed = viewModel::onUserMapZoomed,
                    onMapLongPress = viewModel::onMapLongPress,
                    onPinNameChange = viewModel::onPinNameChanged,
                    onPinSave = viewModel::savePin,
                    onPinDismiss = viewModel::dismissPinDialog,
                    onOpenLinkConverter = viewModel::openLinkConverter,
                    onCloseLinkConverter = viewModel::closeLinkConverter,
                    onLinkInputChange = viewModel::onLinkInputChanged,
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
        askBluetoothPermissionOnce()
    }

    /** Asks once for Nearby devices on Android 12+, needed for the direct Bluetooth link to the watch. */
    private fun askBluetoothPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("watchmaps_phone", MODE_PRIVATE)
        if (prefs.getBoolean("asked_bluetooth", false)) return
        prefs.edit().putBoolean("asked_bluetooth", true).apply()
        bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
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
