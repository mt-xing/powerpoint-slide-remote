package com.example

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.protocol.ConnectionPhase
import com.example.ui.AppScreen
import com.example.ui.ConnectScreen
import com.example.ui.DeckListScreen
import com.example.ui.PresentationScreen
import com.example.ui.ProtocolLogScreen
import com.example.ui.RemoteViewModel
import com.example.ui.theme.SlideRemoteTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      SlideRemoteTheme {
        val vm: RemoteViewModel = viewModel()
        val uiState by vm.uiState.collectAsStateWithLifecycle()
        val logEntries by vm.protocolLog.entries.collectAsStateWithLifecycle()
        val errorCount by vm.protocolLog.errorCount.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current

        // Keep the screen on while a deck is open.
        DisposableEffect(uiState.keepScreenOn) {
          if (uiState.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
          } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
          }
          onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        // Refresh paired devices when returning from Bluetooth/App Settings.
        DisposableEffect(lifecycleOwner) {
          val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
              vm.refreshPairedDevices()
            } else if (event == Lifecycle.Event.ON_PAUSE) {
              vm.stopLaser()
            }
          }
          lifecycleOwner.lifecycle.addObserver(observer)
          onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val permissionLauncher =
          rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            vm.refreshPairedDevices()
          }

        val enableBluetoothLauncher =
          rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            vm.refreshPairedDevices()
          }

        when (uiState.currentScreen) {
          AppScreen.Connect -> {
            ConnectScreen(
              pairedResult = uiState.pairedResult,
              lastDeviceAddress = uiState.lastDeviceAddress,
              phase = uiState.session.phase,
              errorCount = errorCount,
              onSelectDevice = { vm.connectToDevice(it) },
              onRetryLast = { vm.retryLastDevice() },
              onCancelConnect = { vm.cancelConnectionAttempt() },
              onRefreshDevices = { vm.refreshPairedDevices() },
              onRequestPermission = { permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
              onOpenAppSettings = {
                val intent =
                  Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                  )
                context.startActivity(intent)
              },
              onOpenBluetoothSettings = {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
              },
              onEnableBluetooth = {
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
              },
              onOpenLog = { vm.openLog() },
            )
          }

          AppScreen.DeckList -> {
            val deviceName =
              (uiState.session.phase as? ConnectionPhase.Connected)?.deviceName.orEmpty()
            DeckListScreen(
              connectedDeviceName = deviceName,
              decks = uiState.session.decks,
              errorCount = errorCount,
              onSelectDeck = { vm.openDeck(it) },
              onDisconnect = { vm.disconnect() },
              onOpenLog = { vm.openLog() },
            )
          }

          AppScreen.Presentation -> {
            val openPres = uiState.session.openPresentation
            if (openPres != null) {
              PresentationScreen(
                presentation = openPres,
                notesFontSizeSp = uiState.notesFontSizeSp,
                errorCount = errorCount,
                showAllSlidesSheet = uiState.showAllSlidesSheet,
                onBackToDecks = { vm.returnToDeckList() },
                onOpenLog = { vm.openLog() },
                onPrevious = { vm.previousSlide() },
                onNext = { vm.nextSlide() },
                onFirstSlide = { vm.firstSlide() },
                onLastSlide = { vm.lastSlide() },
                onRefreshSlides = { vm.refreshSlides() },
                onStartShow = { vm.startShow() },
                onEndShow = { vm.endShow() },
                onGoToSlide = { vm.goToSlide(it) },
                onLaserMove = { x, y -> vm.updateLaser(x, y) },
                onLaserStop = { vm.stopLaser() },
                onSetAllSlidesSheet = { vm.setAllSlidesSheetVisible(it) },
                onAdjustNotesFontSize = { vm.adjustNotesFontSize(it) },
              )
            }
          }

          AppScreen.ProtocolLog -> {
            ProtocolLogScreen(
              entries = logEntries,
              shareTextProvider = { vm.protocolLog.formatForShare() },
              onClear = { vm.clearLog() },
              onBack = { vm.closeLog() },
            )
          }
        }
      }
    }
  }
}
