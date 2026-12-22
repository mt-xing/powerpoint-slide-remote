package com.example.protocol

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID

object ProtocolConstants {
  val SERVICE_UUID: UUID = UUID.fromString("9C4CFABE-0B66-4E4F-986B-654FA784B985")
  const val SERVICE_NAME = "OfficeGlass"

  const val PHONE_ID = "com.microsoft.office.glass.phone"
  const val SERVICE_ID = "com.microsoft.office.glass.service"
  const val POWERPOINT_APP_URI = "com.microsoft.office.glass.powerpoint"
  const val ROLE_CONTROLLER = "Role.Controller"

  const val CLIENT_PROTOCOL_VERSION = "1.0.27.0"
  const val CLIENT_BUILD_TAG = "1.2.0.0"

  const val HEARTBEAT_INTERVAL_MS = 1000L
  const val LASER_UPDATE_INTERVAL_MS = 20L
  const val DEFAULT_THUMB_HEIGHT = 384
  const val MAX_FRAME_BYTES = 8 * 1024 * 1024 // 8 MB
  const val HANDSHAKE_TIMEOUT_MS = 10_000L
  const val RECONNECT_DELAY_CODE_3_MS = 3_000L
  const val MAX_CODE_3_RETRIES = 3

  // Service actions
  const val ACTION_HELO = "Helo"
  const val ACTION_REGISTER = "Register"
  const val ACTION_CONFIRMED = "Confirmed"
  const val ACTION_ADD_ROLE_REQUEST = "AddRoleRequest"
  const val ACTION_GET_ALL_OPEN_DOCUMENT = "GetAllOpenDocument"
  const val ACTION_GET_ALL_OPEN_DOCUMENT_RESPONSE = "GetAllOpenDocumentResponse"
  const val ACTION_DOCUMENT_REGISTER = "DocumentRegister"
  const val ACTION_DOCUMENT_CLOSED = "DocumentClosed"
  const val ACTION_DISCONNECT = "Disconnect"

  // PowerPoint actions
  const val ACTION_START_PRESENTATION = "StartPresentation"
  const val ACTION_END_PRESENTATION = "EndPresentation"
  const val ACTION_GET_SLIDESHOW_CONTENT = "GetSlideshowContent"
  const val ACTION_SLIDESHOW_CONTENT = "SlideshowContent"
  const val ACTION_SLIDE_CONTENT = "SlideContent"
  const val ACTION_GO_TO_SLIDE = "GoToSlide"
  const val ACTION_PAGE_DOWN = "PageDown"
  const val ACTION_PAGE_UP = "PageUp"
  const val ACTION_GO_TO_FIRST_SLIDE = "GoToFirstSlide"
  const val ACTION_GO_TO_LAST_SLIDE = "GoToLastSlide"
  const val ACTION_LASER_POINTER = "LaserPointer"
  const val ACTION_CONTROL_MEDIA = "ControlMedia"

  fun normalizeDocId(docId: String): String = docId.uppercase(java.util.Locale.ROOT)

  fun deriveDeckTitle(title: String?, docUri: String?, docId: String): String {
    if (!title.isNullOrBlank()) return title
    if (!docUri.isNullOrBlank()) {
      val lastSep = maxOf(docUri.lastIndexOf('/'), docUri.lastIndexOf('\\'))
      val rawName = if (lastSep >= 0) docUri.substring(lastSep + 1) else docUri
      val decoded =
        try {
          URLDecoder.decode(rawName.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
          rawName
        }
      if (decoded.isNotBlank()) return decoded
    }
    return docId.ifBlank { "Untitled deck" }
  }
}
