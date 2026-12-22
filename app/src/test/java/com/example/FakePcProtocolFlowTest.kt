package com.example

import com.example.protocol.ConnectionPhase
import com.example.protocol.FrameCodec
import com.example.protocol.FrameReadResult
import com.example.protocol.ProtocolConstants
import com.example.protocol.ProtocolLog
import com.example.protocol.ProtocolSession
import com.google.protobuf.ByteString
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import officeremote.wire.Command
import officeremote.wire.DisconnectCode
import officeremote.wire.DisconnectReason
import officeremote.wire.DocumentListPayload
import officeremote.wire.DocumentMetadata
import officeremote.wire.DocumentPayload
import officeremote.wire.LaserPointerPayload
import officeremote.wire.PayloadId
import officeremote.wire.PayloadStore
import officeremote.wire.SlideNumber
import officeremote.wire.SlidePayload
import officeremote.wire.SlideshowPayload
import officeremote.wire.SlideshowRequest
import officeremote.wire.StringValue
import officeremote.wire.VersionInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePcHarness(
  val laserToken: String = "11111111-2222-3333-4444-555555555555",
  private val autoReplyHandshake: Boolean = true,
  private val rejectRegisterWithCode3: Boolean = false,
) {
  private val phoneToPcOut = PipedOutputStream()
  private val phoneToPcIn = PipedInputStream(phoneToPcOut, 64 * 1024)
  private val pcToPhoneOut = PipedOutputStream()
  private val pcToPhoneIn = PipedInputStream(pcToPhoneOut, 64 * 1024)

  val log = ProtocolLog()
  val receivedCommands = CopyOnWriteArrayList<Command>()
  val receivedHeartbeats = AtomicInteger(0)

  val session =
    ProtocolSession(
      deviceName = "TEST-PC",
      input = pcToPhoneIn,
      output = phoneToPcOut,
      closeTransport = { close() },
      laserToken = laserToken,
      protocolLog = log,
      ioDispatcher = Dispatchers.IO,
      heartbeatIntervalMs = 80L,
      laserIntervalMs = 20L,
      handshakeTimeoutMs = 3_000L,
    )

  private val pcReaderThread =
    Thread {
      try {
        while (true) {
          val frame = FrameCodec.readFrame(phoneToPcIn) ?: break
          when (frame) {
            is FrameReadResult.Heartbeat -> receivedHeartbeats.incrementAndGet()
            is FrameReadResult.CommandFrame -> {
              receivedCommands.add(frame.command)
              if (autoReplyHandshake) {
                when (frame.command.action) {
                  "Helo" -> {
                    sendPcCommand(
                      Command.newBuilder()
                        .setSourceUri(ProtocolConstants.SERVICE_ID)
                        .setAction("Helo")
                        .setPayload(
                          payloadStore(
                            PayloadId.VERSION_INFO,
                            VersionInfo.newBuilder()
                              .setProtocolVersion("1.0.27.0")
                              .setBuildTag("1.1.3.0")
                              .build()
                              .toByteArray(),
                          )
                        )
                        .build()
                    )
                    // Also send an unknown command ("ProcessId") to verify it's ignored safely
                    sendPcCommand(
                      Command.newBuilder()
                        .setSourceUri(ProtocolConstants.SERVICE_ID)
                        .setTargetUri("blt[1]")
                        .setAction("ProcessId")
                        .build()
                    )
                  }
                  "Register" -> {
                    if (rejectRegisterWithCode3) {
                      sendPcCommand(
                        Command.newBuilder()
                          .setAction("Disconnect")
                          .setPayload(
                            payloadStore(
                              PayloadId.DISCONNECT_REASON,
                              DisconnectReason.newBuilder()
                                .setCode(DisconnectCode.USER_ALREADY_CONNECTED)
                                .setParam("Another user is already connected")
                                .build()
                                .toByteArray(),
                            )
                          )
                          .build()
                      )
                      runCatching { pcToPhoneOut.close() }
                    } else {
                      sendPcCommand(
                        Command.newBuilder()
                          .setSourceUri(ProtocolConstants.SERVICE_ID)
                          .setAction("Confirmed")
                          .build()
                      )
                    }
                  }
                }
              }
            }
          }
        }
      } catch (_: Exception) {
      }
    }.apply { isDaemon = true }

  fun start() {
    pcReaderThread.start()
    session.start()
  }

  @Synchronized
  fun sendPcCommand(command: Command) {
    FrameCodec.writeCommand(pcToPhoneOut, command)
  }

  @Synchronized
  fun sendPcHeartbeat() {
    FrameCodec.writeHeartbeat(pcToPhoneOut)
  }

  fun close() {
    runCatching { pcToPhoneOut.close() }
    runCatching { phoneToPcOut.close() }
    runCatching { pcToPhoneIn.close() }
    runCatching { phoneToPcIn.close() }
  }

  companion object {
    fun payloadStore(id: PayloadId, bytes: ByteArray): PayloadStore =
      PayloadStore.newBuilder()
        .setPayloadId(id.number)
        .setMessageBytes(ByteString.copyFrom(bytes))
        .build()
  }
}

class FakePcProtocolFlowTest {
  private suspend fun waitFor(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
      while (!predicate()) {
        delay(10L)
      }
    }
  }

  @Test
  fun `full presentation flow with out-of-order, duplicate, hidden slides, notes bug, deck switching, laser, and end show`() =
    runBlocking {
      val pc = FakePcHarness()
      try {
        pc.start()

        // 1. Wait for startup handshake to complete and GetAllOpenDocument to be sent
        waitFor { pc.session.state.value.phase is ConnectionPhase.Connected }
        waitFor { pc.receivedCommands.size >= 4 }

        val firstFour = pc.receivedCommands.take(4)
        assertEquals(listOf("Helo", "Register", "AddRoleRequest", "GetAllOpenDocument"), firstFour.map { it.action })
        assertFalse(firstFour[0].hasSourceUri())
        assertFalse(firstFour[1].hasSourceUri())
        assertFalse(firstFour[2].hasSourceUri())
        assertEquals(ProtocolConstants.PHONE_ID, firstFour[3].sourceUri)
        val role = StringValue.parseFrom(firstFour[2].payload.messageBytes)
        assertEquals("Role.Controller", role.value)

        // Heartbeats flow and incoming heartbeat is ignored cleanly
        pc.sendPcHeartbeat()
        waitFor { pc.receivedHeartbeats.get() >= 2 }

        // 2. Send open documents (PowerPoint x2 + Word + Excel). Target URI is "blt[1]" (rewritten by PC).
        val docs =
          DocumentListPayload.newBuilder()
            .addDocuments(
              DocumentPayload.newBuilder()
                .setDocId("D0")
                .setMetadata(
                  DocumentMetadata.newBuilder()
                    .setAppUri(ProtocolConstants.POWERPOINT_APP_URI)
                    .setTitle("Keynote")
                    .setDocUri("C:\\Talks\\Keynote.pptx")
                )
            )
            .addDocuments(
              DocumentPayload.newBuilder()
                .setDocId("D1")
                .setMetadata(
                  DocumentMetadata.newBuilder()
                    .setAppUri(ProtocolConstants.POWERPOINT_APP_URI)
                    .setTitle("") // Empty title -> URL-decoded filename fallback
                    .setDocUri("C:\\Talks\\Backup%20Deck.pptx")
                )
            )
            .addDocuments(
              DocumentPayload.newBuilder()
                .setDocId("W0")
                .setMetadata(
                  DocumentMetadata.newBuilder()
                    .setAppUri("com.microsoft.office.glass.word")
                    .setTitle("Notes.docx")
                )
            )
            .build()
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri(ProtocolConstants.SERVICE_ID)
            .setTargetUri("blt[1]")
            .setAction("GetAllOpenDocumentResponse")
            .setPayload(FakePcHarness.payloadStore(PayloadId.DOCUMENT_LIST, docs.toByteArray()))
            .build()
        )

        waitFor { pc.session.state.value.decks.size == 2 }
        assertEquals(listOf("Backup Deck.pptx", "Keynote"), pc.session.state.value.decks.map { it.title })

        // 3. Open deck D0 -> StartPresentation then GetSlideshowContent(384, 0)
        val commandsBeforeOpen = pc.receivedCommands.size
        val deck0 = pc.session.state.value.decks.first { it.docId == "D0" }
        pc.session.openDeck(deck0)
        waitFor { pc.receivedCommands.size >= commandsBeforeOpen + 2 }
        val openCmds = pc.receivedCommands.drop(commandsBeforeOpen).take(2)
        assertEquals("StartPresentation", openCmds[0].action)
        assertEquals("D0", openCmds[0].targetUri)
        assertEquals("GetSlideshowContent", openCmds[1].action)
        assertEquals("D0", openCmds[1].targetUri)
        val contentReq = SlideshowRequest.parseFrom(openCmds[1].payload.messageBytes)
        assertEquals(384, contentReq.thumbHeight)
        assertEquals(0, contentReq.cacheSequenceNumber)

        // 4. Out-of-order & DUPLICATE GoToSlide BEFORE SlideshowContent or SlideContent!
        // Also has is_hidden=true (must be IGNORED) and authoritative display_notes.
        val goto1 =
          SlidePayload.newBuilder()
            .setSlideId(1)
            .setSlideCount(4)
            .setDisplayTitle("Welcome")
            .setDisplayNotes("Authoritative note for slide 1")
            .setIsHidden(true)
            .build()
        val gotoCmd =
          Command.newBuilder()
            .setSourceUri("d0") // lowercase to verify case-insensitive matching
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(FakePcHarness.payloadStore(PayloadId.SLIDE, goto1.toByteArray()))
            .build()
        pc.sendPcCommand(gotoCmd)
        pc.sendPcCommand(gotoCmd) // duplicate

        waitFor { pc.session.state.value.openPresentation?.currentPosition == 1 }
        assertEquals("Authoritative note for slide 1", pc.session.state.value.openPresentation?.effectiveCurrentNotes)
        assertEquals(4, pc.session.state.value.openPresentation?.slideCount)

        // 5. Send SlideContent text with PC add-in bug: deck starts numbering at 2!
        // slide_id=1 has slide_number=2 (so its notes belong to position 2!)
        // slide_id=4 has slide_number=5 (out of range for 4-slide deck -> ignore notes!)
        // Also slide 2 & 3 are hidden so "Next" from slide 1 must jump to slide 4!
        val textSlides =
          listOf(
            SlidePayload.newBuilder()
              .setSlideId(1)
              .setSlideNumber(2)
              .setDisplayTitle("Welcome")
              .setDisplayNotes("Note belonging to pos 2")
              .setSectionName("Opening")
              .setIsHidden(false)
              .build(),
            SlidePayload.newBuilder()
              .setSlideId(2)
              .setSlideNumber(3)
              .setDisplayTitle("Hidden A")
              .setDisplayNotes("Note belonging to pos 3")
              .setIsHidden(true)
              .build(),
            SlidePayload.newBuilder()
              .setSlideId(3)
              .setSlideNumber(1) // intentionally try to overwrite authoritative note 1!
              .setDisplayTitle("Hidden B")
              .setDisplayNotes("STALE NOTE FOR POS 1")
              .setIsHidden(true)
              .build(),
            SlidePayload.newBuilder()
              .setSlideId(4)
              .setSlideNumber(5) // out of range!
              .setDisplayTitle("") // empty string MUST still count as text payload!
              .setDisplayNotes("Out of range note")
              .setIsHidden(false)
              .build(),
          )
        for (slide in textSlides) {
          pc.sendPcCommand(
            Command.newBuilder()
              .setSourceUri("D0")
              .setTargetUri("blt[1]")
              .setAction("SlideContent")
              .setPayload(FakePcHarness.payloadStore(PayloadId.SLIDE, slide.toByteArray()))
              .build()
          )
        }

        // Send SlideshowContent late
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("blt[1]")
            .setAction("SlideshowContent")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDESHOW,
                SlideshowPayload.newBuilder().setTitle("Keynote Updated").setSlideCount(4).build().toByteArray(),
              )
            )
            .build()
        )

        // Send thumbnail for hidden slide 2 with bogus is_hidden=false (must NOT clear isHidden!)
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("blt[1]")
            .setAction("SlideContent")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder()
                  .setSlideId(2)
                  .setSlideNumber(2)
                  .setThumbnail(ByteString.copyFrom(fakeJpeg))
                  .setIsHidden(false) // bogus default on thumb!
                  .build()
                  .toByteArray(),
              )
            )
            .build()
        )

        waitFor {
          val p = pc.session.state.value.openPresentation
          p?.deckTitle == "Keynote Updated" && p.slides[2]?.thumbnailBytes != null && p.slides[4] != null
        }
        val pres = pc.session.state.value.openPresentation!!
        assertEquals("Authoritative note for slide 1", pres.effectiveCurrentNotes)
        assertTrue("Thumbnail frame must NOT overwrite isHidden=true", pres.slides[2]!!.isHidden)
        assertArrayEquals(fakeJpeg, pres.slides[2]!!.thumbnailBytes)
        assertEquals("Hidden A", pres.slides[2]!!.title)
        assertEquals("Opening", pres.currentSectionName)
        // Next visible slide from position 1 must skip hidden slides 2 and 3 and land on 4!
        assertEquals(4, pres.nextVisibleSlide?.position)
        // Out-of-range note at pos 5 must be ignored
        assertFalse(pres.pendingNotesByPosition.containsKey(5))
        // Pos 2 received slide 1's note (add-in bug workaround)
        assertEquals("Note belonging to pos 2", pres.pendingNotesByPosition[2])

        // 6. Move to slide 4 -> Next visible slide must be null ("End of show")
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder().setSlideId(4).setSlideCount(4).build().toByteArray(),
              )
            )
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.currentPosition == 4 }
        assertNull(pc.session.state.value.openPresentation?.nextVisibleSlide)

        // 7. GoToSlide command from phone sends slide_id (position 2), not printed slide_number (3)!
        val beforeJump = pc.receivedCommands.size
        pc.session.goToSlidePosition(2)
        waitFor { pc.receivedCommands.size > beforeJump }
        val jumpCmd = pc.receivedCommands.last { it.action == "GoToSlide" }
        assertEquals(2, SlideNumber.parseFrom(jumpCmd.payload.messageBytes).slideNumber)

        // 8. Laser pointer: clamp coords, send every ~20 ms while stationary, send single off on stop
        val beforeLaser = pc.receivedCommands.size
        pc.session.updateLaser(-0.5f, 1.8f)
        delay(85L)
        pc.session.stopLaser()
        pc.session.stopLaser() // duplicate stop must NOT send extra off frame
        delay(40L)

        val laserCmds = pc.receivedCommands.drop(beforeLaser).filter { it.action == "LaserPointer" }
        val laserOn = laserCmds.map { LaserPointerPayload.parseFrom(it.payload.messageBytes) }.filter { it.pointerOn }
        val laserOff = laserCmds.map { LaserPointerPayload.parseFrom(it.payload.messageBytes) }.filter { !it.pointerOn }
        assertTrue("Expected repeated laser-on frames every 20ms, got ${laserOn.size}", laserOn.size >= 3)
        assertTrue(laserOn.all { it.xPos == 0.0 && it.yPos == 1.0 && it.token == pc.laserToken })
        assertEquals("Expected exactly one laser-off frame", 1, laserOff.size)
        assertEquals(0.0, laserOff[0].xPos, 0.0)
        assertEquals(0.0, laserOff[0].yPos, 0.0)
        assertEquals(pc.laserToken, laserOff[0].token)

        // 9. EndPresentation keeps deck open with showEnded=true, no automatic StartPresentation
        val beforeEnd = pc.receivedCommands.count { it.action == "StartPresentation" }
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("Role.Controller")
            .setAction("EndPresentation")
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.showEnded == true }
        assertNotNull(pc.session.state.value.openPresentation)
        assertFalse(pc.session.state.value.openPresentation!!.isShowing)
        delay(50L)
        assertEquals(beforeEnd, pc.receivedCommands.count { it.action == "StartPresentation" })

        // Later GoToSlide resumes the show automatically
        pc.sendPcCommand(gotoCmd)
        waitFor { pc.session.state.value.openPresentation?.isShowing == true }
        assertFalse(pc.session.state.value.openPresentation!!.showEnded)

        // 10. GoToSlide from another known deck ("d1") switches deck and sends ONLY GetSlideshowContent!
        val beforeSwitch = pc.receivedCommands.size
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("d1")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder().setSlideId(1).setSlideCount(2).setDisplayTitle("Backup").build().toByteArray(),
              )
            )
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.docId == "D1" }
        delay(50L)
        val switchCmds = pc.receivedCommands.drop(beforeSwitch)
        assertTrue(switchCmds.any { it.action == "GetSlideshowContent" && it.targetUri == "D1" })
        assertFalse("Must NOT send StartPresentation when following another presenting deck", switchCmds.any { it.action == "StartPresentation" })

        // 11. DocumentClosed removes deck and returns to deck list if it was open
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("d1")
            .setTargetUri("Role.Controller")
            .setAction("DocumentClosed")
            .build()
        )
        waitFor { pc.session.state.value.openPresentation == null && pc.session.state.value.decks.size == 1 }

        // 12. Protocol log must never contain raw JPEG bytes in formatted share text
        val logText = pc.log.formatForShare()
        assertTrue(logText.contains("GetAllOpenDocument"))
        assertTrue(logText.contains("SlideContent"))
        assertFalse(logText.contains("ffd80102ffd9"))
      } finally {
        pc.session.disconnect()
        pc.close()
      }
    }

  @Test
  fun `disconnect code 3 is preserved after socket close`() = runBlocking {
    val pc = FakePcHarness(rejectRegisterWithCode3 = true)
    try {
      pc.start()
      waitFor { pc.session.state.value.phase is ConnectionPhase.Failed }
      val failed = pc.session.state.value.phase as ConnectionPhase.Failed
      assertEquals(DisconnectCode.USER_ALREADY_CONNECTED, failed.info.code)
      assertTrue(failed.info.message.contains("already connected", ignoreCase = true))
    } finally {
      pc.session.disconnect()
      pc.close()
    }
  }

  @Test
  fun `pc-initiated GoToSlide handles auto-advance, fallback source_uri, missing slide_id, and logs diagnostics`() =
    runBlocking {
      val pc = FakePcHarness()
      try {
        pc.start()
        waitFor { pc.session.state.value.phase is ConnectionPhase.Connected }

        val docs =
          DocumentListPayload.newBuilder()
            .addDocuments(
              DocumentPayload.newBuilder()
                .setDocId("D0")
                .setMetadata(
                  DocumentMetadata.newBuilder()
                    .setAppUri(ProtocolConstants.POWERPOINT_APP_URI)
                    .setTitle("Long Talk")
                    .setDocUri("C:\\Talks\\LongTalk.pptx")
                )
            )
            .build()
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri(ProtocolConstants.SERVICE_ID)
            .setTargetUri("blt[1]")
            .setAction("GetAllOpenDocumentResponse")
            .setPayload(FakePcHarness.payloadStore(PayloadId.DOCUMENT_LIST, docs.toByteArray()))
            .build()
        )
        waitFor { pc.session.state.value.decks.size == 1 }

        val deck0 = pc.session.state.value.decks.first()
        pc.session.openDeck(deck0)

        // Simulate PC-initiated auto-advance deep in a 20-slide deck
        for (pos in listOf(12, 13, 14)) {
          pc.sendPcCommand(
            Command.newBuilder()
              .setSourceUri("D0")
              .setTargetUri("Role.Controller")
              .setAction("GoToSlide")
              .setPayload(
                FakePcHarness.payloadStore(
                  PayloadId.SLIDE,
                  SlidePayload.newBuilder()
                    .setSlideId(pos)
                    .setSlideNumber(pos)
                    .setSlideCount(20)
                    .setShowDuration(100 + pos)
                    .setDisplayTitle("Secret Slide Title $pos")
                    .setDisplayNotes("Private speaker notes $pos")
                    .setMediaCount13(0)
                    .build()
                    .toByteArray(),
                )
              )
              .build()
          )
          waitFor { pc.session.state.value.openPresentation?.currentPosition == pos }
          assertEquals(pos + 1, pc.session.state.value.openPresentation?.nextVisibleSlide?.position)
        }

        // Fallback source_uri ("com.microsoft.office.glass.powerpoint") updates open deck
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri(ProtocolConstants.POWERPOINT_APP_URI)
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder()
                  .setSlideId(15)
                  .setSlideNumber(15)
                  .setSlideCount(20)
                  .build()
                  .toByteArray(),
              )
            )
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.currentPosition == 15 }

        // Missing source_uri also updates open deck
        pc.sendPcCommand(
          Command.newBuilder()
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder()
                  .setSlideId(16)
                  .setSlideNumber(16)
                  .setSlideCount(20)
                  .build()
                  .toByteArray(),
              )
            )
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.currentPosition == 16 }

        // Missing slide_id falls back to valid slide_number
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder()
                  .setSlideNumber(17)
                  .setSlideCount(20)
                  .build()
                  .toByteArray(),
              )
            )
            .build()
        )
        waitFor { pc.session.state.value.openPresentation?.currentPosition == 17 }

        // Out-of-range slide_number with no slide_id keeps position 17 and logs
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder()
                  .setSlideNumber(99)
                  .setSlideCount(20)
                  .build()
                  .toByteArray(),
              )
            )
            .build()
        )

        // Unknown deck and wrong payload_id must log explicit ignore entries
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D999")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.SLIDE,
                SlidePayload.newBuilder().setSlideId(1).setSlideCount(20).build().toByteArray(),
              )
            )
            .build()
        )
        pc.sendPcCommand(
          Command.newBuilder()
            .setSourceUri("D0")
            .setTargetUri("Role.Controller")
            .setAction("GoToSlide")
            .setPayload(
              FakePcHarness.payloadStore(
                PayloadId.STRING,
                StringValue.newBuilder().setValue("bad").build().toByteArray(),
              )
            )
            .build()
        )

        waitFor {
          val text = pc.log.formatForShare()
          text.contains("unexpected payload_id=11") && text.contains("unknown source_uri='D999'")
        }
        assertEquals(17, pc.session.state.value.openPresentation?.currentPosition)

        val logText = pc.log.formatForShare()
        assertTrue(logText.contains("id=14 num=14 count=20 dur=114s"))
        assertTrue(logText.contains("fallback source_uri='${ProtocolConstants.POWERPOINT_APP_URI}'"))
        assertTrue(logText.contains("fallback source_uri='<missing>'"))
        assertTrue(logText.contains("falling back to slide_number=17"))
        assertTrue(logText.contains("no valid slide_id (none) or slide_number (99)"))
        // Must NOT leak private title/notes text into shareable log
        assertFalse(logText.contains("Secret Slide Title 14"))
        assertFalse(logText.contains("Private speaker notes 14"))
      } finally {
        pc.session.disconnect()
        pc.close()
      }
    }
}
