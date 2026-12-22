package com.example.protocol

import com.google.protobuf.InvalidProtocolBufferException
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import officeremote.wire.Command
import officeremote.wire.DisconnectCode
import officeremote.wire.DisconnectReason
import officeremote.wire.DocumentListPayload
import officeremote.wire.DocumentPayload
import officeremote.wire.PayloadId
import officeremote.wire.SlidePayload
import officeremote.wire.SlideshowPayload
import officeremote.wire.VersionInfo

private sealed interface OutgoingFrame {
  data object Heartbeat : OutgoingFrame
  data class CommandFrame(val command: Command, val detail: String = "") : OutgoingFrame
}

/**
 * Transport-independent Office Remote protocol session operating on raw [InputStream] and
 * [OutputStream]. Ensures a single writer serializes all outgoing frames (including heartbeats)
 * and exact length-prefixed reads capped at 8 MB.
 */
class ProtocolSession(
  private val deviceName: String,
  private val input: InputStream,
  private val output: OutputStream,
  private val closeTransport: () -> Unit,
  private val laserToken: String,
  private val protocolLog: ProtocolLog,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val heartbeatIntervalMs: Long = ProtocolConstants.HEARTBEAT_INTERVAL_MS,
  private val laserIntervalMs: Long = ProtocolConstants.LASER_UPDATE_INTERVAL_MS,
  private val handshakeTimeoutMs: Long = ProtocolConstants.HANDSHAKE_TIMEOUT_MS,
) {
  private val sessionScope = CoroutineScope(SupervisorJob() + ioDispatcher)
  private val outgoing = Channel<OutgoingFrame>(Channel.UNLIMITED)

  private val _state = MutableStateFlow(SessionSnapshot(ConnectionPhase.Connecting(deviceName)))
  val state: StateFlow<SessionSnapshot> = _state.asStateFlow()

  private val closed = AtomicBoolean(false)
  private val serverDisconnectReceived = AtomicReference<DisconnectInfo?>(null)
  private val decksByNormalizedId = linkedMapOf<String, DeckSummary>()
  private val decksLock = Any()

  // Startup handshake waiters
  private val heloWaiter = CompletableDeferred<Command>()
  private val confirmedWaiter = CompletableDeferred<Command>()

  // Coroutine handles
  private var writerJob: Job? = null
  private var readerJob: Job? = null
  private var heartbeatJob: Job? = null

  // Laser state
  private val laserLock = Any()
  private var laserJob: Job? = null
  private var laserActiveDocId: String? = null
  @Volatile private var laserTargetX: Double = 0.0
  @Volatile private var laserTargetY: Double = 0.0

  // Per-deck presentation caches (so switching away and back retains already received slides)
  private val presentationCache = mutableMapOf<String, PresentationState>()
  private val presentationLock = Any()

  fun start(): Job {
    writerJob = sessionScope.launch { runWriterLoop() }
    readerJob = sessionScope.launch { runReaderLoop() }

    return sessionScope.launch {
      try {
        performStartupHandshake()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        protocolLog.logError("HANDSHAKE", e.message ?: e::class.java.simpleName)
        failAndClose(DisconnectInfo(DisconnectCode.NOT_SPECIFIED, e.message ?: "Handshake failed"))
      }
    }
  }

  private suspend fun performStartupHandshake() {
    protocolLog.logInfo("Starting handshake with $deviceName")

    // Step 1: Helo -> wait for Helo or Disconnect
    updatePhase(ConnectionPhase.Connecting(deviceName, "Sending Helo…"))
    enqueueCommand(CommandBuilder.helo(), "v${ProtocolConstants.CLIENT_PROTOCOL_VERSION}/${ProtocolConstants.CLIENT_BUILD_TAG}")
    val heloReply = withTimeoutOrNull(handshakeTimeoutMs) { heloWaiter.await() }
    if (heloReply == null) {
      protocolLog.logError("HANDSHAKE", "Timed out waiting for Helo reply")
      failAndClose(DisconnectInfo(DisconnectCode.TIMED_OUT_OR_CANCELLED, "Timed out waiting for Helo from PC"))
      return
    }
    if (heloReply.action == ProtocolConstants.ACTION_DISCONNECT) {
      val info = parseDisconnectInfo(heloReply)
      failAndClose(info)
      return
    }
    val remoteBuildTag =
      try {
        if (heloReply.hasPayload() && heloReply.payload.payloadId == PayloadId.VERSION_INFO.number) {
          val info = VersionInfo.parseFrom(heloReply.payload.messageBytes)
          listOf(info.protocolVersion, info.buildTag).filter { it.isNotBlank() }.joinToString(" / ")
        } else {
          ""
        }
      } catch (_: Exception) {
        ""
      }

    // Step 2: Register -> wait for Confirmed or Disconnect
    updatePhase(ConnectionPhase.Connecting(deviceName, "Registering controller…"))
    enqueueCommand(CommandBuilder.register())
    val confirmedReply = withTimeoutOrNull(handshakeTimeoutMs) { confirmedWaiter.await() }
    if (confirmedReply == null) {
      protocolLog.logError("HANDSHAKE", "Timed out waiting for Confirmed reply")
      failAndClose(DisconnectInfo(DisconnectCode.TIMED_OUT_OR_CANCELLED, "Timed out waiting for registration confirmation"))
      return
    }
    if (confirmedReply.action == ProtocolConstants.ACTION_DISCONNECT) {
      val info = parseDisconnectInfo(confirmedReply)
      failAndClose(info)
      return
    }

    // Step 3: AddRoleRequest
    updatePhase(ConnectionPhase.Connecting(deviceName, "Requesting Controller role…"))
    enqueueCommand(CommandBuilder.addRoleController(), ProtocolConstants.ROLE_CONTROLLER)

    // Step 4: Start heartbeat (every 1000 ms)
    startHeartbeat()

    // Step 5: GetAllOpenDocument
    updatePhase(ConnectionPhase.Connected(deviceName, remoteBuildTag))
    protocolLog.logInfo("Connected to $deviceName${if (remoteBuildTag.isNotEmpty()) " ($remoteBuildTag)" else ""}")
    enqueueCommand(CommandBuilder.getAllOpenDocuments())
  }

  private fun startHeartbeat() {
    heartbeatJob?.cancel()
    heartbeatJob =
      sessionScope.launch {
        while (isActive && !closed.get()) {
          outgoing.trySend(OutgoingFrame.Heartbeat)
          delay(heartbeatIntervalMs)
        }
      }
  }

  private suspend fun runWriterLoop() {
    try {
      for (frame in outgoing) {
        when (frame) {
          is OutgoingFrame.Heartbeat -> {
            if (closed.get()) break
            FrameCodec.writeHeartbeat(output)
            protocolLog.logHeartbeat(LogDirection.TX)
          }
          is OutgoingFrame.CommandFrame -> {
            val size = FrameCodec.writeCommand(output, frame.command)
            protocolLog.logCommand(LogDirection.TX, frame.command, size, frame.detail)
          }
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (!closed.get()) {
        protocolLog.logError("TX_ERROR", e.message ?: e::class.java.simpleName)
        failAndClose(DisconnectInfo(DisconnectCode.NOT_SPECIFIED, "Write error: ${e.message ?: "connection lost"}"))
      }
    }
  }

  private suspend fun runReaderLoop() {
    try {
      while (sessionScope.isActive && !closed.get()) {
        val result = FrameCodec.readFrame(input) ?: break
        when (result) {
          is FrameReadResult.Heartbeat -> {
            protocolLog.logHeartbeat(LogDirection.RX)
          }
          is FrameReadResult.CommandFrame -> {
            protocolLog.logCommand(LogDirection.RX, result.command, result.payloadSizeBytes)
            handleIncomingCommand(result.command)
          }
        }
      }
      if (!closed.get()) {
        val info =
          serverDisconnectReceived.get()
            ?: DisconnectInfo(DisconnectCode.NOT_SPECIFIED, "Connection closed by PC")
        failAndClose(info)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: InvalidFrameLengthException) {
      if (!closed.get()) {
        protocolLog.logError("RX_FRAME_LENGTH", e.message ?: "Invalid frame length")
        failAndClose(DisconnectInfo(DisconnectCode.PROTOCOL_VIOLATION, e.message ?: "Invalid frame length"))
      }
    } catch (e: InvalidProtocolBufferException) {
      if (!closed.get()) {
        protocolLog.logError("RX_PROTOBUF", e.message ?: "Malformed protobuf frame")
        failAndClose(DisconnectInfo(DisconnectCode.PROTOCOL_VIOLATION, "Malformed message from PC"))
      }
    } catch (e: EOFException) {
      if (!closed.get()) {
        val info =
          serverDisconnectReceived.get()
            ?: DisconnectInfo(DisconnectCode.NOT_SPECIFIED, "Connection closed unexpectedly")
        protocolLog.logError("RX_EOF", info.message)
        failAndClose(info)
      }
    } catch (e: IOException) {
      if (!closed.get()) {
        val info =
          serverDisconnectReceived.get()
            ?: DisconnectInfo(DisconnectCode.NOT_SPECIFIED, e.message ?: "Bluetooth connection lost")
        protocolLog.logError("RX_IO", info.message)
        failAndClose(info)
      }
    } catch (e: Exception) {
      if (!closed.get()) {
        protocolLog.logError("RX_ERROR", e.message ?: e::class.java.simpleName)
        failAndClose(DisconnectInfo(DisconnectCode.NOT_SPECIFIED, e.message ?: "Unexpected read error"))
      }
    }
  }

  private fun handleIncomingCommand(command: Command) {
    val action = if (command.hasAction()) command.action else return
    // Intentionally do NOT filter on target_uri (PC rewrites it, e.g. "blt[1]").
    when (action) {
      ProtocolConstants.ACTION_HELO -> {
        if (!heloWaiter.isCompleted) heloWaiter.complete(command)
      }
      ProtocolConstants.ACTION_CONFIRMED -> {
        if (!confirmedWaiter.isCompleted) confirmedWaiter.complete(command)
      }
      ProtocolConstants.ACTION_DISCONNECT -> {
        val info = parseDisconnectInfo(command)
        serverDisconnectReceived.compareAndSet(null, info)
        if (!heloWaiter.isCompleted) heloWaiter.complete(command)
        if (!confirmedWaiter.isCompleted) confirmedWaiter.complete(command)
        failAndClose(info)
      }
      ProtocolConstants.ACTION_GET_ALL_OPEN_DOCUMENT_RESPONSE -> handleDocumentList(command)
      ProtocolConstants.ACTION_DOCUMENT_REGISTER -> handleDocumentRegister(command)
      ProtocolConstants.ACTION_DOCUMENT_CLOSED -> handleDocumentClosed(command)
      ProtocolConstants.ACTION_SLIDESHOW_CONTENT -> handleSlideshowContent(command)
      ProtocolConstants.ACTION_SLIDE_CONTENT -> handleSlideContent(command)
      ProtocolConstants.ACTION_GO_TO_SLIDE -> handleGoToSlide(command)
      ProtocolConstants.ACTION_END_PRESENTATION -> handleEndPresentation(command)
      else -> {
        // Ignore unknown actions gracefully (already logged).
      }
    }
  }

  private fun parseDisconnectInfo(command: Command): DisconnectInfo {
    return try {
      if (command.hasPayload() && command.payload.payloadId == PayloadId.DISCONNECT_REASON.number) {
        val reason = DisconnectReason.parseFrom(command.payload.messageBytes)
        val code = if (reason.hasCode()) reason.code else DisconnectCode.NOT_SPECIFIED
        val param = if (reason.hasParam()) reason.param else ""
        val fallback =
          when (code) {
            DisconnectCode.USER_ALREADY_CONNECTED -> "Another controller is still connected."
            DisconnectCode.INCOMPATIBLE_VERSION -> "Incompatible protocol version."
            DisconnectCode.PROTOCOL_VIOLATION -> "Protocol violation reported by PC."
            DisconnectCode.SHUTTING_DOWN -> "Office Remote service is shutting down."
            DisconnectCode.TIMED_OUT_OR_CANCELLED -> "Connection timed out or was cancelled."
            DisconnectCode.NOT_SPECIFIED -> "Disconnected by PC."
          }
        DisconnectInfo(code = code, message = param.ifBlank { fallback }, fromServer = true)
      } else {
        DisconnectInfo(DisconnectCode.NOT_SPECIFIED, "Disconnected by PC.", fromServer = true)
      }
    } catch (e: Exception) {
      protocolLog.logError("PARSE_DISCONNECT", e.message ?: "Failed to parse DisconnectReason")
      DisconnectInfo(DisconnectCode.NOT_SPECIFIED, "Disconnected by PC.", fromServer = true)
    }
  }

  private fun handleDocumentList(command: Command) {
    if (!command.hasPayload() || command.payload.payloadId != PayloadId.DOCUMENT_LIST.number) return
    val list =
      try {
        DocumentListPayload.parseFrom(command.payload.messageBytes)
      } catch (e: Exception) {
        protocolLog.logError("PARSE_DOC_LIST", e.message ?: "Invalid DocumentListPayload")
        return
      }
    synchronized(decksLock) {
      decksByNormalizedId.clear()
      for (doc in list.documentsList) {
        val summary = doc.toPowerPointDeckSummary() ?: continue
        decksByNormalizedId[ProtocolConstants.normalizeDocId(summary.docId)] = summary
      }
    }
    publishDecks()
  }

  private fun handleDocumentRegister(command: Command) {
    if (!command.hasPayload() || command.payload.payloadId != PayloadId.DOCUMENT.number) return
    val doc =
      try {
        DocumentPayload.parseFrom(command.payload.messageBytes)
      } catch (e: Exception) {
        protocolLog.logError("PARSE_DOC_REG", e.message ?: "Invalid DocumentPayload")
        return
      }
    val summary = doc.toPowerPointDeckSummary() ?: return
    val normId = ProtocolConstants.normalizeDocId(summary.docId)
    synchronized(decksLock) {
      decksByNormalizedId[normId] = summary
    }
    synchronized(presentationLock) {
      presentationCache[normId]?.let { existing ->
        val updated = existing.copy(deckTitle = summary.title, docId = summary.docId)
        presentationCache[normId] = updated
        if (_state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) } == normId) {
          _state.update { it.copy(openPresentation = updated) }
        }
      }
    }
    publishDecks()
  }

  private fun handleDocumentClosed(command: Command) {
    if (!command.hasSourceUri()) return
    val normId = ProtocolConstants.normalizeDocId(command.sourceUri)
    synchronized(decksLock) {
      decksByNormalizedId.remove(normId)
    }
    synchronized(presentationLock) {
      presentationCache.remove(normId)
    }
    val openNormId = _state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) }
    if (openNormId == normId) {
      stopLaser()
      _state.update { it.copy(openPresentation = null) }
    }
    publishDecks()
  }

  private fun DocumentPayload.toPowerPointDeckSummary(): DeckSummary? {
    if (!hasDocId() || docId.isBlank()) return null
    val meta = if (hasMetadata()) metadata else return null
    val appUri = if (meta.hasAppUri()) meta.appUri else return null
    if (appUri != ProtocolConstants.POWERPOINT_APP_URI) return null
    val docUri = if (meta.hasDocUri()) meta.docUri else ""
    val rawTitle = if (meta.hasTitle()) meta.title else null
    return DeckSummary(
      docId = docId,
      title = ProtocolConstants.deriveDeckTitle(rawTitle, docUri, docId),
      docUri = docUri,
      appUri = appUri,
    )
  }

  private fun handleSlideshowContent(command: Command) {
    if (!command.hasSourceUri()) return
    if (!command.hasPayload() || command.payload.payloadId != PayloadId.SLIDESHOW.number) return
    val normId = ProtocolConstants.normalizeDocId(command.sourceUri)
    val openNorm = _state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) }
    if (openNorm != normId) return

    val payload =
      try {
        SlideshowPayload.parseFrom(command.payload.messageBytes)
      } catch (e: Exception) {
        protocolLog.logError("PARSE_SLIDESHOW", e.message ?: "Invalid SlideshowPayload")
        return
      }

    updatePresentation(normId) { current ->
      val newCount = if (payload.hasSlideCount() && payload.slideCount >= 0) payload.slideCount else current.slideCount
      val newTitle = if (payload.hasTitle() && payload.title.isNotBlank()) payload.title else current.deckTitle
      // Prune any pending notes that are now known to be out of range
      val filteredNotes =
        if (newCount > 0) current.pendingNotesByPosition.filterKeys { it in 1..newCount }
        else current.pendingNotesByPosition
      current.copy(
        deckTitle = newTitle,
        slideCount = newCount,
        pendingNotesByPosition = filteredNotes,
      )
    }
  }

  private fun handleSlideContent(command: Command) {
    if (!command.hasSourceUri()) return
    if (!command.hasPayload() || command.payload.payloadId != PayloadId.SLIDE.number) return
    val normId = ProtocolConstants.normalizeDocId(command.sourceUri)
    val openNorm = _state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) }
    if (openNorm != normId) return

    val payload =
      try {
        SlidePayload.parseFrom(command.payload.messageBytes)
      } catch (e: Exception) {
        protocolLog.logError("PARSE_SLIDE", e.message ?: "Invalid SlidePayload")
        return
      }

    val slideId = if (payload.hasSlideId()) payload.slideId else 0
    if (slideId < 1) return

    updatePresentation(normId) { current ->
      val slides = current.slides.toMutableMap()
      var model = slides[slideId] ?: SlideModel(position = slideId)
      var pendingNotes = current.pendingNotesByPosition

      // (a) Text payload: identified by presence of display_title (even if empty string "")
      if (payload.hasDisplayTitle()) {
        val printedNum = if (payload.hasSlideNumber()) payload.slideNumber else model.printedNumber
        model =
          model.copy(
            title = payload.displayTitle,
            printedNumber = printedNum,
            sectionName = if (payload.hasSectionName()) payload.sectionName else model.sectionName,
            isHidden = if (payload.hasIsHidden()) payload.isHidden else model.isHidden,
          )

        // Notes from SlideContent belong to position `slide_number` (PC add-in bug workaround).
        // Ignore positions <= 0 or > slideCount (when slideCount is known).
        if (payload.hasDisplayNotes() && payload.hasSlideNumber()) {
          val targetPos = payload.slideNumber
          val inRange = targetPos >= 1 && (current.slideCount == 0 || targetPos <= current.slideCount)
          if (inRange) {
            pendingNotes = pendingNotes.toMutableMap().apply { put(targetPos, payload.displayNotes) }
          }
        }
      }

      // (b) Thumbnail payload: keep ONLY the image bytes keyed by slide_id.
      // Its other fields (including is_hidden=false) are meaningless defaults.
      if (payload.hasThumbnail() && payload.thumbnail.size() > 0) {
        model = model.copy(thumbnailBytes = payload.thumbnail.toByteArray())
      }

      slides[slideId] = model
      current.copy(
        slides = slides,
        pendingNotesByPosition = pendingNotes,
      )
    }
  }

  private fun handleGoToSlide(command: Command) {
    if (!command.hasPayload() || command.payload.payloadId != PayloadId.SLIDE.number) {
      val actual = if (command.hasPayload()) command.payload.payloadId.toString() else "none"
      protocolLog.logInfo("Ignoring GoToSlide: unexpected payload_id=$actual")
      return
    }

    val payload =
      try {
        SlidePayload.parseFrom(command.payload.messageBytes)
      } catch (e: Exception) {
        protocolLog.logError("PARSE_GOTO", e.message ?: "Invalid SlidePayload in GoToSlide")
        return
      }

    val openPres = _state.value.openPresentation
    val currentOpenNorm = openPres?.let { ProtocolConstants.normalizeDocId(it.docId) }
    val rawSource = if (command.hasSourceUri()) command.sourceUri else ""

    // The PC add-in's AAction.Send falls back to "com.microsoft.office.glass.powerpoint"
    // if UriDocIDMap lookup returns null (e.g., after a path change). If a deck is open,
    // treat missing or app-URI source_uri as targeting the open deck.
    val isFallbackSource =
      rawSource.isBlank() ||
        rawSource.equals(ProtocolConstants.POWERPOINT_APP_URI, ignoreCase = true)

    val normId =
      if (isFallbackSource) {
        if (currentOpenNorm == null) {
          protocolLog.logInfo(
            "Ignoring GoToSlide: source_uri='${rawSource.ifBlank { "<missing>" }}' and no deck is open"
          )
          return
        }
        protocolLog.logInfo(
          "GoToSlide had fallback source_uri='${rawSource.ifBlank { "<missing>" }}'; applying to open deck ${openPres.docId}"
        )
        currentOpenNorm
      } else {
        ProtocolConstants.normalizeDocId(rawSource)
      }

    val switchedFromOtherDeck = currentOpenNorm != normId
    if (switchedFromOtherDeck) {
      val deck =
        synchronized(decksLock) {
          decksByNormalizedId[normId]
        }
      if (deck == null) {
        protocolLog.logInfo("Ignoring GoToSlide: unknown source_uri='$rawSource'")
        return
      }
      // Another known deck started presenting: release laser on old deck, switch,
      // and send ONLY GetSlideshowContent (NOT StartPresentation).
      stopLaser()
      protocolLog.logInfo("Following presenting deck: ${deck.title} (${deck.docId})")
      synchronized(presentationLock) {
        val base =
          presentationCache[normId]?.copy(deckTitle = deck.title, docId = deck.docId)
            ?: PresentationState(docId = deck.docId, deckTitle = deck.title)
        val updated = applyGoToSlide(base, payload, deck.docId)
        presentationCache[normId] = updated
        _state.update { it.copy(openPresentation = updated) }
      }
      enqueueCommand(
        CommandBuilder.getSlideshowContent(
          deck.docId,
          thumbHeight = ProtocolConstants.DEFAULT_THUMB_HEIGHT,
          cacheSequenceNumber = 0,
        )
      )
      return
    }

    updatePresentation(normId) { current -> applyGoToSlide(current, payload, current.docId) }
  }

  private fun applyGoToSlide(
    current: PresentationState,
    payload: SlidePayload,
    docId: String,
  ): PresentationState {
    val newCount =
      if (payload.hasSlideCount() && payload.slideCount >= 1) payload.slideCount else current.slideCount
    val newPos =
      when {
        payload.hasSlideId() && payload.slideId >= 1 -> payload.slideId
        payload.hasSlideNumber() &&
          payload.slideNumber >= 1 &&
          (newCount == 0 || payload.slideNumber <= newCount) -> {
          protocolLog.logInfo(
            "GoToSlide ($docId) missing valid slide_id; falling back to slide_number=${payload.slideNumber}"
          )
          payload.slideNumber
        }
        else -> {
          val idText = if (payload.hasSlideId()) payload.slideId.toString() else "none"
          val numText = if (payload.hasSlideNumber()) payload.slideNumber.toString() else "none"
          protocolLog.logInfo(
            "GoToSlide ($docId) had no valid slide_id ($idText) or slide_number ($numText); keeping position ${current.currentPosition}"
          )
          current.currentPosition
        }
      }
    val positionChanged = newPos != current.currentPosition

    val newTitleOverride =
      when {
        payload.hasDisplayTitle() -> payload.displayTitle
        positionChanged -> null
        else -> current.currentTitleOverride
      }

    // Authoritative notes from GoToSlide — never overwritten by SlideContent.
    val newAuthNotes =
      if (newPos >= 1 && payload.hasDisplayNotes()) {
        current.authoritativeNotesByPosition.toMutableMap().apply {
          put(newPos, payload.displayNotes)
        }
      } else {
        current.authoritativeNotesByPosition
      }

    val filteredPending =
      if (newCount > 0) current.pendingNotesByPosition.filterKeys { it in 1..newCount }
      else current.pendingNotesByPosition

    // Explicitly IGNORE payload.isHidden on GoToSlide.
    return current.copy(
      currentPosition = newPos,
      slideCount = newCount,
      currentTitleOverride = newTitleOverride,
      authoritativeNotesByPosition = newAuthNotes,
      pendingNotesByPosition = filteredPending,
      isShowing = true,
      showEnded = false,
    )
  }

  private fun handleEndPresentation(command: Command) {
    if (!command.hasSourceUri()) return
    val normId = ProtocolConstants.normalizeDocId(command.sourceUri)
    val openNorm = _state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) }
    if (openNorm != normId) return

    stopLaser()
    updatePresentation(normId) { current ->
      current.copy(isShowing = false, showEnded = true, laserActive = false)
    }
  }

  private fun updatePresentation(normId: String, transform: (PresentationState) -> PresentationState) {
    synchronized(presentationLock) {
      val current = presentationCache[normId] ?: return
      val updated = transform(current)
      presentationCache[normId] = updated
      if (_state.value.openPresentation?.let { ProtocolConstants.normalizeDocId(it.docId) } == normId) {
        _state.update { it.copy(openPresentation = updated) }
      }
    }
  }

  private fun publishDecks() {
    val sorted =
      synchronized(decksLock) {
        decksByNormalizedId.values.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
      }
    _state.update { it.copy(decks = sorted) }
  }

  private fun updatePhase(phase: ConnectionPhase) {
    _state.update { it.copy(phase = phase) }
  }

  // --- User Actions ---

  fun openDeck(deck: DeckSummary) {
    if (closed.get()) return
    stopLaser()
    val normId = ProtocolConstants.normalizeDocId(deck.docId)
    val state =
      synchronized(presentationLock) {
        val existing = presentationCache[normId]
        val next =
          existing?.copy(docId = deck.docId, deckTitle = deck.title)
            ?: PresentationState(docId = deck.docId, deckTitle = deck.title)
        presentationCache[normId] = next
        next
      }
    _state.update { it.copy(openPresentation = state) }
    enqueueCommand(CommandBuilder.startPresentation(deck.docId))
    enqueueCommand(
      CommandBuilder.getSlideshowContent(
        deck.docId,
        thumbHeight = ProtocolConstants.DEFAULT_THUMB_HEIGHT,
        cacheSequenceNumber = 0,
      )
    )
  }

  fun closeOpenDeck() {
    stopLaser()
    _state.update { it.copy(openPresentation = null) }
  }

  fun startShow() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.startPresentation(docId))
  }

  fun refreshSlideshowContent() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(
      CommandBuilder.getSlideshowContent(
        docId,
        thumbHeight = ProtocolConstants.DEFAULT_THUMB_HEIGHT,
        cacheSequenceNumber = 0,
      )
    )
  }

  fun nextSlide() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.pageDown(docId))
  }

  fun previousSlide() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.pageUp(docId))
  }

  fun firstSlide() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.goToFirstSlide(docId))
  }

  fun lastSlide() {
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.goToLastSlide(docId))
  }

  fun goToSlidePosition(slideId: Int) {
    if (slideId < 1) return
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.goToSlide(docId, slideId), "slide_id=$slideId")
  }

  fun endShow() {
    stopLaser()
    val docId = _state.value.openPresentation?.docId ?: return
    enqueueCommand(CommandBuilder.endPresentation(docId))
  }

  fun updateLaser(xFraction: Float, yFraction: Float) {
    if (closed.get()) return
    val pres = _state.value.openPresentation ?: return
    if (!pres.isShowing) return

    val clampedX = xFraction.coerceIn(0f, 1f)
    val clampedY = yFraction.coerceIn(0f, 1f)
    laserTargetX = clampedX.toDouble()
    laserTargetY = clampedY.toDouble()

    _state.update { snap ->
      val open = snap.openPresentation ?: return@update snap
      snap.copy(openPresentation = open.copy(laserActive = true, laserX = clampedX, laserY = clampedY))
    }

    synchronized(laserLock) {
      if (laserJob == null) {
        val docId = pres.docId
        laserActiveDocId = docId
        laserJob =
          sessionScope.launch {
            while (isActive && !closed.get()) {
              enqueueCommand(
                CommandBuilder.laserPointer(
                  docId = docId,
                  pointerOn = true,
                  xPos = laserTargetX,
                  yPos = laserTargetY,
                  token = laserToken,
                )
              )
              delay(laserIntervalMs)
            }
          }
      }
    }
  }

  fun stopLaser() {
    val docIdToRelease: String?
    synchronized(laserLock) {
      val job = laserJob
      laserJob = null
      docIdToRelease = laserActiveDocId
      laserActiveDocId = null
      job?.cancel()
    }
    if (docIdToRelease != null && !closed.get()) {
      enqueueCommand(
        CommandBuilder.laserPointer(
          docId = docIdToRelease,
          pointerOn = false,
          xPos = 0.0,
          yPos = 0.0,
          token = laserToken,
        )
      )
    }
    _state.update { snap ->
      val open = snap.openPresentation ?: return@update snap
      if (!open.laserActive) snap
      else snap.copy(openPresentation = open.copy(laserActive = false))
    }
  }

  private fun enqueueCommand(command: Command, detail: String = "") {
    if (closed.get()) return
    outgoing.trySend(OutgoingFrame.CommandFrame(command, detail))
  }

  fun disconnect() {
    if (closed.compareAndSet(false, true)) {
      val activeLaserDoc =
        synchronized(laserLock) {
          laserJob?.cancel()
          laserJob = null
          val id = laserActiveDocId
          laserActiveDocId = null
          id
        }
      if (activeLaserDoc != null) {
        // Enqueue through the single writer channel before closing it.
        outgoing.trySend(
          OutgoingFrame.CommandFrame(
            CommandBuilder.laserPointer(activeLaserDoc, false, 0.0, 0.0, laserToken)
          )
        )
      }
      heartbeatJob?.cancel()
      outgoing.close()
      val writer = writerJob
      heloWaiter.cancel()
      confirmedWaiter.cancel()
      _state.update { it.copy(phase = ConnectionPhase.Disconnected, openPresentation = null) }
      protocolLog.logInfo("Disconnected from $deviceName")
      sessionScope.launch {
        if (activeLaserDoc != null && writer != null) {
          withTimeoutOrNull(300L) { writer.join() }
        }
        try {
          closeTransport()
        } catch (_: Exception) {
        }
        sessionScope.cancel()
      }
    }
  }

  private fun failAndClose(info: DisconnectInfo) {
    if (closed.compareAndSet(false, true)) {
      synchronized(laserLock) {
        laserJob?.cancel()
        laserJob = null
        laserActiveDocId = null
      }
      heartbeatJob?.cancel()
      outgoing.close()
      try {
        closeTransport()
      } catch (_: Exception) {
      }
      heloWaiter.cancel()
      confirmedWaiter.cancel()
      _state.update {
        it.copy(
          phase = ConnectionPhase.Failed(deviceName, info),
          openPresentation = null,
        )
      }
      protocolLog.logError("DISCONNECT", "${info.code.name}: ${info.message}")
      sessionScope.cancel()
    }
  }
}
