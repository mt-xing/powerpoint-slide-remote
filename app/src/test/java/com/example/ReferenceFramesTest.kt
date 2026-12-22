package com.example

import com.example.protocol.CommandBuilder
import com.example.protocol.FrameCodec
import com.example.protocol.FrameReadResult
import com.example.protocol.InvalidFrameLengthException
import com.example.protocol.ProtocolConstants
import com.google.protobuf.ByteString
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.FilterInputStream
import officeremote.wire.Command
import officeremote.wire.DisconnectCode
import officeremote.wire.DisconnectReason
import officeremote.wire.DocumentListPayload
import officeremote.wire.DocumentPayload
import officeremote.wire.MediaAction
import officeremote.wire.MediaActionType
import officeremote.wire.PayloadId
import officeremote.wire.PayloadStore
import officeremote.wire.SlidePayload
import officeremote.wire.SlideshowPayload
import officeremote.wire.VersionInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceFramesTest {
  private fun loadReferenceFrames(): Map<String, ByteArray> {
    val stream =
      checkNotNull(javaClass.classLoader?.getResourceAsStream("reference_frames.txt")) {
        "reference_frames.txt missing from test resources"
      }
    val map = linkedMapOf<String, ByteArray>()
    stream.bufferedReader().useLines { lines ->
      for (raw in lines) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        val parts = line.split(Regex("\\s+"), limit = 2)
        require(parts.size == 2) { "Malformed reference line: $line" }
        map[parts[0]] = hexToBytes(parts[1])
      }
    }
    return map
  }

  private fun hexToBytes(hex: String): ByteArray {
    require(hex.length % 2 == 0) { "Odd hex length: ${hex.length}" }
    return ByteArray(hex.length / 2) { i ->
      hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
  }

  private fun bytesToHex(bytes: ByteArray): String =
    bytes.joinToString("") { "%02x".format(it) }

  private fun controlMediaTestFrame(docId: String, shapeId: String, action: MediaActionType): Command {
    val media = MediaAction.newBuilder().setShapeId(shapeId).setAction(action).build()
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(ProtocolConstants.ACTION_CONTROL_MEDIA)
      .setPayload(
        PayloadStore.newBuilder()
          .setPayloadId(PayloadId.MEDIA_ACTION.number)
          .setMessageBytes(ByteString.copyFrom(media.toByteArray()))
          .build()
      )
      .build()
  }

  @Test
  fun `all outgoing phone reference frames match byte for byte`() {
    val frames = loadReferenceFrames()
    val expectedBuilders: Map<String, () -> ByteArray> =
      mapOf(
        "heartbeat" to { FrameCodec.encodeHeartbeat() },
        "helo" to { FrameCodec.encodeCommand(CommandBuilder.helo("1.0.27.0", "1.2.0.0")) },
        "register" to { FrameCodec.encodeCommand(CommandBuilder.register()) },
        "add_role" to { FrameCodec.encodeCommand(CommandBuilder.addRoleController()) },
        "get_docs" to { FrameCodec.encodeCommand(CommandBuilder.getAllOpenDocuments()) },
        "start" to { FrameCodec.encodeCommand(CommandBuilder.startPresentation("doc-1")) },
        "get_content" to {
          FrameCodec.encodeCommand(CommandBuilder.getSlideshowContent("doc-1", 384, 0))
        },
        "next" to { FrameCodec.encodeCommand(CommandBuilder.pageDown("doc-1")) },
        "goto" to { FrameCodec.encodeCommand(CommandBuilder.goToSlide("doc-1", 7)) },
        "laser_on" to {
          FrameCodec.encodeCommand(CommandBuilder.laserPointer("doc-1", true, 0.5, 0.25, "t"))
        },
        "laser_off" to {
          FrameCodec.encodeCommand(CommandBuilder.laserPointer("doc-1", false, 0.0, 0.0, "t"))
        },
        "media" to {
          FrameCodec.encodeCommand(controlMediaTestFrame("doc-1", "4", MediaActionType.PLAY_PAUSE))
        },
      )

    val outgoingNames = frames.keys.filter { !it.startsWith("pc_") }.toSet()
    assertEquals("Every non-pc frame must be tested", outgoingNames, expectedBuilders.keys)

    for ((name, builder) in expectedBuilders) {
      val expected = checkNotNull(frames[name]) { "Missing reference frame: $name" }
      val actual = builder()
      assertEquals("Frame '$name' hex mismatch", bytesToHex(expected), bytesToHex(actual))
    }
  }

  @Test
  fun `all incoming pc reference frames parse with expected fields`() {
    val frames = loadReferenceFrames()
    val pcFrames = frames.filterKeys { it.startsWith("pc_") }
    assertTrue("Expected pc_ frames", pcFrames.size >= 11)

    // pc_helo
    val pcHelo = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_helo"))) as FrameReadResult.CommandFrame
    assertEquals(ProtocolConstants.SERVICE_ID, pcHelo.command.sourceUri)
    assertFalse(pcHelo.command.hasTargetUri())
    assertEquals("Helo", pcHelo.command.action)
    val ver = VersionInfo.parseFrom(pcHelo.command.payload.messageBytes)
    assertEquals("1.0.27.0", ver.protocolVersion)
    assertEquals("1.1.3.0", ver.buildTag)

    // pc_confirmed
    val pcConfirmed = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_confirmed"))) as FrameReadResult.CommandFrame
    assertEquals("Confirmed", pcConfirmed.command.action)
    assertFalse(pcConfirmed.command.hasPayload())

    // pc_doc_register
    val pcDocReg = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_doc_register"))) as FrameReadResult.CommandFrame
    assertEquals("DocumentRegister", pcDocReg.command.action)
    assertEquals("D0", pcDocReg.command.sourceUri)
    val docPayload = DocumentPayload.parseFrom(pcDocReg.command.payload.messageBytes)
    assertEquals("D0", docPayload.docId)
    assertEquals(ProtocolConstants.POWERPOINT_APP_URI, docPayload.metadata.appUri)
    assertEquals("Deck", docPayload.metadata.title)
    assertEquals("C:\\Deck.pptx", docPayload.metadata.docUri)

    // pc_doc_list
    val pcDocList = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_doc_list"))) as FrameReadResult.CommandFrame
    assertEquals("GetAllOpenDocumentResponse", pcDocList.command.action)
    assertEquals("blt[1]", pcDocList.command.targetUri)
    val docList = DocumentListPayload.parseFrom(pcDocList.command.payload.messageBytes)
    assertEquals(1, docList.documentsCount)
    assertEquals("D0", docList.getDocuments(0).docId)

    // pc_slideshow
    val pcSlideshow = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_slideshow"))) as FrameReadResult.CommandFrame
    assertEquals("SlideshowContent", pcSlideshow.command.action)
    val slideshow = SlideshowPayload.parseFrom(pcSlideshow.command.payload.messageBytes)
    assertEquals("Deck.pptx", slideshow.title)
    assertEquals(3, slideshow.slideCount)

    // pc_slide_text
    val pcText = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_slide_text"))) as FrameReadResult.CommandFrame
    assertEquals("SlideContent", pcText.command.action)
    val textSlide = SlidePayload.parseFrom(pcText.command.payload.messageBytes)
    assertTrue("Text frame must have display_title presence even when empty", textSlide.hasDisplayTitle())
    assertEquals("", textSlide.displayTitle)
    assertEquals("hello", textSlide.displayNotes)
    assertEquals(2, textSlide.slideNumber)
    assertEquals(2, textSlide.slideId)
    assertTrue(textSlide.isHidden)
    assertFalse(textSlide.hasThumbnail())

    // pc_slide_thumb
    val pcThumb = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_slide_thumb"))) as FrameReadResult.CommandFrame
    val thumbSlide = SlidePayload.parseFrom(pcThumb.command.payload.messageBytes)
    assertFalse("Thumb frame must NOT have display_title presence", thumbSlide.hasDisplayTitle())
    assertTrue(thumbSlide.hasThumbnail())
    assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()), thumbSlide.thumbnail.toByteArray())
    assertEquals(2, thumbSlide.slideId)
    assertFalse(thumbSlide.isHidden)
    assertEquals(1, thumbSlide.cacheSequenceNumber)

    // pc_current_slide
    val pcCurrent = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_current_slide"))) as FrameReadResult.CommandFrame
    assertEquals("GoToSlide", pcCurrent.command.action)
    val currentSlide = SlidePayload.parseFrom(pcCurrent.command.payload.messageBytes)
    assertEquals("Intro", currentSlide.displayTitle)
    assertEquals("hello", currentSlide.displayNotes)
    assertEquals(2, currentSlide.slideId)
    assertEquals(3, currentSlide.slideCount)
    assertEquals(12, currentSlide.showDuration)

    // pc_show_ended
    val pcEnded = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_show_ended"))) as FrameReadResult.CommandFrame
    assertEquals("EndPresentation", pcEnded.command.action)
    assertEquals("D0", pcEnded.command.sourceUri)

    // pc_disconnect
    val pcDisconnect = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_disconnect"))) as FrameReadResult.CommandFrame
    assertEquals("Disconnect", pcDisconnect.command.action)
    val reason = DisconnectReason.parseFrom(pcDisconnect.command.payload.messageBytes)
    assertEquals(DisconnectCode.USER_ALREADY_CONNECTED, reason.code)
    assertEquals("Another user is already connected", reason.param)

    // pc_doc_closed
    val pcClosed = FrameCodec.readFrame(ByteArrayInputStream(pcFrames.getValue("pc_doc_closed"))) as FrameReadResult.CommandFrame
    assertEquals("DocumentClosed", pcClosed.command.action)
    assertEquals("D0", pcClosed.sourceUriOrDefault())
  }

  private fun FrameReadResult.CommandFrame.sourceUriOrDefault(): String =
    if (command.hasSourceUri()) command.sourceUri else ""

  @Test
  fun `readFrame handles fragmented 1-byte reads and heartbeat`() {
    val combined =
      FrameCodec.encodeHeartbeat() +
        FrameCodec.encodeCommand(CommandBuilder.pageDown("D9"))
    val trickle =
      object : FilterInputStream(ByteArrayInputStream(combined)) {
        override fun read(b: ByteArray, off: Int, len: Int): Int {
          return super.read(b, off, minOf(len, 1))
        }
      }

    assertEquals(FrameReadResult.Heartbeat, FrameCodec.readFrame(trickle))
    val second = FrameCodec.readFrame(trickle) as FrameReadResult.CommandFrame
    assertEquals("PageDown", second.command.action)
    assertEquals("D9", second.command.targetUri)
    assertNull(FrameCodec.readFrame(trickle))
  }

  @Test(expected = InvalidFrameLengthException::class)
  fun `readFrame rejects frame larger than 8MB`() {
    val bad = byteArrayOf(0x01, 0x00, 0x80.toByte(), 0x00) // 8MB + 1
    FrameCodec.readFrame(ByteArrayInputStream(bad))
  }

  @Test(expected = InvalidFrameLengthException::class)
  fun `readFrame rejects negative frame length`() {
    val bad = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    FrameCodec.readFrame(ByteArrayInputStream(bad))
  }

  @Test(expected = EOFException::class)
  fun `readFrame throws EOFException on truncated header`() {
    FrameCodec.readFrame(ByteArrayInputStream(byteArrayOf(0x04, 0x00)))
  }

  @Test
  fun `deriveDeckTitle falls back to url decoded filename preserving plus sign`() {
    assertEquals(
      "Q1+Q2 Review.pptx",
      ProtocolConstants.deriveDeckTitle(
        title = "",
        docUri = "https://sharepoint.example/sites/team/Q1+Q2%20Review.pptx",
        docId = "D0",
      ),
    )
    assertEquals(
      "My Deck.pptx",
      ProtocolConstants.deriveDeckTitle(
        title = null,
        docUri = "C:\\Users\\demo\\My%20Deck.pptx",
        docId = "D1",
      ),
    )
    assertEquals(
      "Explicit Title",
      ProtocolConstants.deriveDeckTitle("Explicit Title", "C:\\other.pptx", "D2"),
    )
  }

  @Test
  fun `all outgoing laser frames serialize explicit false and zero values`() {
    val frame = FrameCodec.encodeCommand(CommandBuilder.laserPointer("D0", false, 0.7, 0.8, "abc"))
    val decoded = FrameCodec.readFrame(ByteArrayInputStream(frame)) as FrameReadResult.CommandFrame
    val lp = officeremote.wire.LaserPointerPayload.parseFrom(decoded.command.payload.messageBytes)
    assertTrue(lp.hasPointerOn())
    assertFalse(lp.pointerOn)
    assertTrue(lp.hasXPos())
    assertEquals(0.0, lp.xPos, 0.0)
    assertTrue(lp.hasYPos())
    assertEquals(0.0, lp.yPos, 0.0)
    assertEquals("abc", lp.token)
    assertNotNull(lp)
  }
}
