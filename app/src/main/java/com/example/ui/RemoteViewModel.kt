package com.example.ui

import android.app.Application
import android.bluetooth.BluetoothSocket
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluetooth.BluetoothDeviceRepository
import com.example.bluetooth.PairedDevicesResult
import com.example.bluetooth.PairedPcDevice
import com.example.bluetooth.RemotePreferences
import com.example.protocol.ConnectionPhase
import com.example.protocol.DeckSummary
import com.example.protocol.DisconnectInfo
import com.example.protocol.ProtocolConstants
import com.example.protocol.ProtocolLog
import com.example.protocol.ProtocolSession
import com.example.protocol.SessionSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import officeremote.wire.DisconnectCode

sealed interface AppScreen {
  data object Connect : AppScreen
  data object DeckList : AppScreen
  data object Presentation : AppScreen
  data object ProtocolLog : AppScreen
}

data class RemoteUiState(
  val pairedResult: PairedDevicesResult = PairedDevicesResult.PermissionDenied,
  val lastDeviceAddress: String? = null,
  val session: SessionSnapshot = SessionSnapshot(),
  val showLog: Boolean = false,
  val notesFontSizeSp: Float = RemotePreferences.DEFAULT_NOTES_FONT_SP,
  val showAllSlidesSheet: Boolean = false,
) {
  val currentScreen: AppScreen
    get() =
      when {
        showLog -> AppScreen.ProtocolLog
        session.phase is ConnectionPhase.Connected && session.openPresentation != null ->
          AppScreen.Presentation
        session.phase is ConnectionPhase.Connected -> AppScreen.DeckList
        else -> AppScreen.Connect
      }

  val keepScreenOn: Boolean
    get() =
      session.phase is ConnectionPhase.Connected && session.openPresentation != null
}

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
  private val btRepo = BluetoothDeviceRepository(application.applicationContext)
  private val prefs = RemotePreferences(application.applicationContext)
  val protocolLog = ProtocolLog()

  private val laserToken: String = prefs.getOrCreateLaserToken()

  private val _uiState =
    MutableStateFlow(
      RemoteUiState(
        pairedResult = btRepo.loadPairedDevices(),
        lastDeviceAddress = prefs.getLastDeviceAddress(),
        notesFontSizeSp = prefs.getNotesFontSizeSp(),
      )
    )
  val uiState: StateFlow<RemoteUiState> = _uiState.asStateFlow()

  private var activeSession: ProtocolSession? = null
  private var sessionObserverJob: Job? = null
  private var connectJob: Job? = null
  private var pendingSocket: BluetoothSocket? = null
  private var lastAttemptedDevice: PairedPcDevice? = null

  init {
    protocolLog.logInfo("Laser pointer token initialized (${laserToken.take(8)}…)")
  }

  fun refreshPairedDevices() {
    _uiState.update {
      it.copy(
        pairedResult = btRepo.loadPairedDevices(),
        lastDeviceAddress = prefs.getLastDeviceAddress(),
      )
    }
  }

  fun connectToDevice(device: PairedPcDevice, attempt: Int = 1) {
    cancelConnectionAttempt(clearFailure = true)
    lastAttemptedDevice = device
    prefs.setLastDeviceAddress(device.address)
    _uiState.update {
      it.copy(
        lastDeviceAddress = device.address,
        showAllSlidesSheet = false,
        session = SessionSnapshot(phase = ConnectionPhase.Connecting(device.name)),
      )
    }

    connectJob =
      viewModelScope.launch {
        protocolLog.logInfo("Connecting RFCOMM to ${device.name} (${device.address}), attempt $attempt")
        val btConnection =
          try {
            btRepo.connectRfcomm(
              deviceAddress = device.address,
              onSocketCreated = { sock -> pendingSocket = sock },
            )
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            pendingSocket = null
            val message = e.message ?: e::class.java.simpleName
            protocolLog.logError("BT_CONNECT", "Failed to connect to ${device.name}: $message")
            _uiState.update {
              it.copy(
                session =
                  SessionSnapshot(
                    phase =
                      ConnectionPhase.Failed(
                        deviceName = device.name,
                        info =
                          DisconnectInfo(
                            code = DisconnectCode.NOT_SPECIFIED,
                            message =
                              "Could not connect over Bluetooth. Confirm Office Remote is turned on in PowerPoint and the PC is in range. ($message)",
                          ),
                      )
                  )
              )
            }
            return@launch
          }
        pendingSocket = null

        val session =
          ProtocolSession(
            deviceName = device.name,
            input = btConnection.inputStream,
            output = btConnection.outputStream,
            closeTransport = { btConnection.close() },
            laserToken = laserToken,
            protocolLog = protocolLog,
          )
        activeSession = session

        var handledCode3Retry = false
        sessionObserverJob?.cancel()
        sessionObserverJob =
          viewModelScope.launch {
            session.state.collect { snapshot ->
              val phase = snapshot.phase
              if (
                phase is ConnectionPhase.Failed &&
                  phase.info.code == DisconnectCode.USER_ALREADY_CONNECTED &&
                  attempt <= ProtocolConstants.MAX_CODE_3_RETRIES &&
                  !handledCode3Retry
              ) {
                handledCode3Retry = true
                activeSession = null
                scheduleCode3Retry(device, attempt + 1)
                return@collect
              }
              _uiState.update { state ->
                state.copy(
                  session = snapshot,
                  showAllSlidesSheet =
                    if (snapshot.openPresentation == null) false else state.showAllSlidesSheet,
                )
              }
            }
          }

        session.start()
      }
  }

  private fun scheduleCode3Retry(device: PairedPcDevice, nextAttempt: Int) {
    connectJob?.cancel()
    connectJob =
      viewModelScope.launch {
        val totalSeconds = (ProtocolConstants.RECONNECT_DELAY_CODE_3_MS / 1000L).toInt().coerceAtLeast(1)
        for (remaining in totalSeconds downTo 1) {
          protocolLog.logInfo(
            "PC reported code 3 (already connected); retrying in ${remaining}s ($nextAttempt/${ProtocolConstants.MAX_CODE_3_RETRIES + 1})"
          )
          _uiState.update {
            it.copy(
              session =
                SessionSnapshot(
                  phase =
                    ConnectionPhase.Retrying(
                      deviceName = device.name,
                      attempt = nextAttempt,
                      maxAttempts = ProtocolConstants.MAX_CODE_3_RETRIES + 1,
                      secondsRemaining = remaining,
                    )
                )
            )
          }
          delay(1000L)
        }
        connectToDevice(device, nextAttempt)
      }
  }

  fun retryLastDevice() {
    lastAttemptedDevice?.let { connectToDevice(it, attempt = 1) }
  }

  fun cancelConnectionAttempt(clearFailure: Boolean = false) {
    connectJob?.cancel()
    connectJob = null
    pendingSocket?.let { sock ->
      runCatching { sock.close() }
      pendingSocket = null
    }
    sessionObserverJob?.cancel()
    sessionObserverJob = null
    activeSession?.disconnect()
    activeSession = null
    if (clearFailure) {
      _uiState.update { it.copy(session = SessionSnapshot(), showAllSlidesSheet = false) }
    } else {
      _uiState.update {
        it.copy(
          session = SessionSnapshot(phase = ConnectionPhase.Disconnected),
          showAllSlidesSheet = false,
        )
      }
    }
  }

  fun disconnect() {
    cancelConnectionAttempt(clearFailure = false)
  }

  fun openDeck(deck: DeckSummary) {
    activeSession?.openDeck(deck)
  }

  fun returnToDeckList() {
    _uiState.update { it.copy(showAllSlidesSheet = false) }
    activeSession?.closeOpenDeck()
  }

  fun startShow() {
    activeSession?.startShow()
  }

  fun refreshSlides() {
    activeSession?.refreshSlideshowContent()
  }

  fun nextSlide() {
    activeSession?.nextSlide()
  }

  fun previousSlide() {
    activeSession?.previousSlide()
  }

  fun firstSlide() {
    activeSession?.firstSlide()
  }

  fun lastSlide() {
    activeSession?.lastSlide()
  }

  fun goToSlide(slideId: Int) {
    _uiState.update { it.copy(showAllSlidesSheet = false) }
    activeSession?.goToSlidePosition(slideId)
  }

  fun endShow() {
    activeSession?.endShow()
  }

  fun updateLaser(xFraction: Float, yFraction: Float) {
    activeSession?.updateLaser(xFraction, yFraction)
  }

  fun stopLaser() {
    activeSession?.stopLaser()
  }

  fun openLog() {
    activeSession?.stopLaser()
    _uiState.update { it.copy(showLog = true) }
  }

  fun closeLog() {
    _uiState.update { it.copy(showLog = false) }
  }

  fun clearLog() {
    protocolLog.clear()
  }

  fun setAllSlidesSheetVisible(visible: Boolean) {
    if (visible) activeSession?.stopLaser()
    _uiState.update { it.copy(showAllSlidesSheet = visible) }
  }

  fun adjustNotesFontSize(deltaSp: Float) {
    val updated = (_uiState.value.notesFontSizeSp + deltaSp).coerceIn(13f, 30f)
    prefs.setNotesFontSizeSp(updated)
    _uiState.update { it.copy(notesFontSizeSp = updated) }
  }

  override fun onCleared() {
    super.onCleared()
    cancelConnectionAttempt(clearFailure = false)
  }
}
