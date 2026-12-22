package com.example.protocol

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import officeremote.wire.Command
import officeremote.wire.DisconnectReason
import officeremote.wire.DocumentListPayload
import officeremote.wire.DocumentPayload
import officeremote.wire.LaserPointerPayload
import officeremote.wire.PayloadId
import officeremote.wire.SlideNumber
import officeremote.wire.SlidePayload
import officeremote.wire.SlideshowPayload
import officeremote.wire.SlideshowRequest
import officeremote.wire.StringValue
import officeremote.wire.VersionInfo

enum class LogDirection {
  TX,
  RX,
  ERROR,
  INFO,
}

data class ProtocolLogEntry(
  val id: Long,
  val timestampMs: Long,
  val direction: LogDirection,
  val action: String,
  val sourceUri: String = "",
  val targetUri: String = "",
  val payloadType: String = "",
  val sizeBytes: Int = 0,
  val detail: String = "",
) {
  val isHeartbeat: Boolean
    get() = action == HEARTBEAT_ACTION

  fun formatLine(timeFormat: SimpleDateFormat = defaultTimeFormat()): String {
    val time = timeFormat.format(Date(timestampMs))
    val dir = direction.name.padEnd(5)
    return buildString {
      append(time)
      append(" ")
      append(dir)
      append(" ")
      append(action)
      if (sizeBytes > 0 || isHeartbeat) {
        append(" [")
        append(sizeBytes)
        append("B]")
      }
      if (sourceUri.isNotEmpty() || targetUri.isNotEmpty()) {
        append(" s=")
        append(sourceUri.ifEmpty { "-" })
        append(" t=")
        append(targetUri.ifEmpty { "-" })
      }
      if (payloadType.isNotEmpty()) {
        append(" p=")
        append(payloadType)
      }
      if (detail.isNotEmpty()) {
        append(" | ")
        append(detail)
      }
    }
  }

  companion object {
    const val HEARTBEAT_ACTION = "HEARTBEAT"

    fun defaultTimeFormat(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
  }
}

class ProtocolLog(private val maxEntries: Int = 2000) {
  private val lock = Any()
  private var nextId = 1L
  private val buffer = ArrayDeque<ProtocolLogEntry>(minOf(maxEntries, 256))
  private val _entries = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
  val entries: StateFlow<List<ProtocolLogEntry>> = _entries.asStateFlow()

  private val _errorCount = MutableStateFlow(0)
  val errorCount: StateFlow<Int> = _errorCount.asStateFlow()

  fun logCommand(direction: LogDirection, command: Command, frameSizeBytes: Int, detail: String = "") {
    val payloadType =
      if (command.hasPayload()) {
        val id = command.payload.payloadId
        val name = PayloadId.forNumber(id)?.name ?: "UNKNOWN($id)"
        "$name(${command.payload.messageBytes.size()}B)"
      } else {
        ""
      }
    val resolvedDetail = detail.ifBlank { summarizePayload(command) }
    append(
      ProtocolLogEntry(
        id = 0L,
        timestampMs = System.currentTimeMillis(),
        direction = direction,
        action = if (command.hasAction()) command.action else "<no action>",
        sourceUri = if (command.hasSourceUri()) command.sourceUri else "",
        targetUri = if (command.hasTargetUri()) command.targetUri else "",
        payloadType = payloadType,
        sizeBytes = frameSizeBytes,
        detail = resolvedDetail,
      )
    )
  }

  private fun summarizePayload(command: Command): String {
    if (!command.hasPayload()) return ""
    val payload = command.payload
    val bytes = payload.messageBytes
    return try {
      when (PayloadId.forNumber(payload.payloadId)) {
        PayloadId.SLIDE -> {
          val slide = SlidePayload.parseFrom(bytes)
          buildString {
            append("id=")
            append(if (slide.hasSlideId()) slide.slideId else "-")
            append(" num=")
            append(if (slide.hasSlideNumber()) slide.slideNumber else "-")
            if (slide.hasSlideCount()) {
              append(" count=")
              append(slide.slideCount)
            }
            if (slide.hasShowDuration()) {
              append(" dur=")
              append(slide.showDuration)
              append('s')
            }
            append(" title=")
            append(if (slide.hasDisplayTitle()) "yes(${slide.displayTitle.length}ch)" else "no")
            append(" notes=")
            append(if (slide.hasDisplayNotes()) "${slide.displayNotes.length}ch" else "no")
            append(" hidden=")
            append(if (slide.hasIsHidden()) slide.isHidden else "-")
            if (slide.hasThumbnail()) {
              append(" thumb=")
              append(slide.thumbnail.size())
              append('B')
            }
            if (slide.hasMediaCount13()) {
              append(" media=")
              append(slide.mediaCount13)
            }
            if (slide.hasCacheSequenceNumber()) {
              append(" cache=")
              append(slide.cacheSequenceNumber)
            }
          }
        }
        PayloadId.SLIDESHOW -> {
          val show = SlideshowPayload.parseFrom(bytes)
          "count=${if (show.hasSlideCount()) show.slideCount else "-"} title=${if (show.hasTitle()) "yes(${show.title.length}ch)" else "no"}"
        }
        PayloadId.SLIDESHOW_REQUEST -> {
          val req = SlideshowRequest.parseFrom(bytes)
          "h=${if (req.hasThumbHeight()) req.thumbHeight else "-"} cache=${if (req.hasCacheSequenceNumber()) req.cacheSequenceNumber else "-"}"
        }
        PayloadId.SLIDE_NUMBER -> {
          val num = SlideNumber.parseFrom(bytes)
          "slide_id=${if (num.hasSlideNumber()) num.slideNumber else "-"}"
        }
        PayloadId.DOCUMENT -> {
          val doc = DocumentPayload.parseFrom(bytes)
          val app = if (doc.hasMetadata() && doc.metadata.hasAppUri()) doc.metadata.appUri else "-"
          "doc_id=${if (doc.hasDocId()) doc.docId else "-"} app=$app"
        }
        PayloadId.DOCUMENT_LIST -> {
          val list = DocumentListPayload.parseFrom(bytes)
          val ids = list.documentsList.joinToString(",") { if (it.hasDocId()) it.docId else "?" }
          "count=${list.documentsCount} ids=[$ids]"
        }
        PayloadId.DISCONNECT_REASON -> {
          val reason = DisconnectReason.parseFrom(bytes)
          val code = if (reason.hasCode()) "${reason.code.number}(${reason.code.name})" else "-"
          val param = if (reason.hasParam() && reason.param.isNotBlank()) " param=${reason.param}" else ""
          "code=$code$param"
        }
        PayloadId.VERSION_INFO -> {
          val ver = VersionInfo.parseFrom(bytes)
          "proto=${if (ver.hasProtocolVersion()) ver.protocolVersion else "-"} build=${if (ver.hasBuildTag()) ver.buildTag else "-"}"
        }
        PayloadId.STRING -> {
          val str = StringValue.parseFrom(bytes)
          "value=${if (str.hasValue()) str.value else "-"}"
        }
        PayloadId.LASER_POINTER -> {
          val lp = LaserPointerPayload.parseFrom(bytes)
          val x = if (lp.hasXPos()) String.format(Locale.US, "%.3f", lp.xPos) else "-"
          val y = if (lp.hasYPos()) String.format(Locale.US, "%.3f", lp.yPos) else "-"
          "on=${if (lp.hasPointerOn()) lp.pointerOn else "-"} x=$x y=$y"
        }
        else -> ""
      }
    } catch (_: Exception) {
      ""
    }
  }

  fun logHeartbeat(direction: LogDirection) {
    append(
      ProtocolLogEntry(
        id = 0L,
        timestampMs = System.currentTimeMillis(),
        direction = direction,
        action = ProtocolLogEntry.HEARTBEAT_ACTION,
        sizeBytes = 0,
      )
    )
  }

  fun logInfo(message: String) {
    append(
      ProtocolLogEntry(
        id = 0L,
        timestampMs = System.currentTimeMillis(),
        direction = LogDirection.INFO,
        action = "INFO",
        detail = message,
      )
    )
  }

  fun logError(action: String, message: String) {
    append(
      ProtocolLogEntry(
        id = 0L,
        timestampMs = System.currentTimeMillis(),
        direction = LogDirection.ERROR,
        action = action,
        detail = message,
      )
    )
  }

  fun clear() {
    synchronized(lock) {
      buffer.clear()
      _entries.value = emptyList()
      _errorCount.value = 0
    }
  }

  fun formatForShare(): String {
    val snapshot = synchronized(lock) { buffer.toList() }
    val fmt = ProtocolLogEntry.defaultTimeFormat()
    return buildString {
      appendLine("Slide Remote Protocol Log (${snapshot.size} entries)")
      appendLine("------------------------------------------------------------")
      snapshot.forEach { appendLine(it.formatLine(fmt)) }
    }
  }

  private fun append(entry: ProtocolLogEntry) {
    synchronized(lock) {
      val withId = entry.copy(id = nextId++)
      if (buffer.size >= maxEntries) {
        buffer.removeFirst()
      }
      buffer.addLast(withId)
      _entries.value = buffer.toList()
      if (withId.direction == LogDirection.ERROR) {
        _errorCount.value = _errorCount.value + 1
      }
    }
  }
}
