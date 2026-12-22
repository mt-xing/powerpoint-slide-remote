package com.example.protocol

import com.google.protobuf.ByteString
import officeremote.wire.Command
import officeremote.wire.LaserPointerPayload
import officeremote.wire.PayloadId
import officeremote.wire.PayloadStore
import officeremote.wire.SlideNumber
import officeremote.wire.SlideshowRequest
import officeremote.wire.StringValue
import officeremote.wire.VersionInfo

object CommandBuilder {
  private fun payloadStore(id: PayloadId, messageBytes: ByteArray): PayloadStore {
    return PayloadStore.newBuilder()
      .setPayloadId(id.number)
      .setMessageBytes(ByteString.copyFrom(messageBytes))
      .build()
  }

  fun helo(
    protocolVersion: String = ProtocolConstants.CLIENT_PROTOCOL_VERSION,
    buildTag: String = ProtocolConstants.CLIENT_BUILD_TAG,
  ): Command {
    val info =
      VersionInfo.newBuilder()
        .setProtocolVersion(protocolVersion)
        .setBuildTag(buildTag)
        .build()
    return Command.newBuilder()
      .setTargetUri(ProtocolConstants.SERVICE_ID)
      .setAction(ProtocolConstants.ACTION_HELO)
      .setPayload(payloadStore(PayloadId.VERSION_INFO, info.toByteArray()))
      .build()
  }

  fun register(): Command {
    return Command.newBuilder()
      .setTargetUri(ProtocolConstants.SERVICE_ID)
      .setAction(ProtocolConstants.ACTION_REGISTER)
      .build()
  }

  fun addRoleController(): Command {
    val role = StringValue.newBuilder().setValue(ProtocolConstants.ROLE_CONTROLLER).build()
    return Command.newBuilder()
      .setTargetUri(ProtocolConstants.SERVICE_ID)
      .setAction(ProtocolConstants.ACTION_ADD_ROLE_REQUEST)
      .setPayload(payloadStore(PayloadId.STRING, role.toByteArray()))
      .build()
  }

  fun getAllOpenDocuments(): Command {
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(ProtocolConstants.SERVICE_ID)
      .setAction(ProtocolConstants.ACTION_GET_ALL_OPEN_DOCUMENT)
      .build()
  }

  fun startPresentation(docId: String): Command {
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(ProtocolConstants.ACTION_START_PRESENTATION)
      .build()
  }

  fun getSlideshowContent(
    docId: String,
    thumbHeight: Int = ProtocolConstants.DEFAULT_THUMB_HEIGHT,
    cacheSequenceNumber: Int = 0,
  ): Command {
    val request =
      SlideshowRequest.newBuilder()
        .setThumbHeight(thumbHeight)
        .setCacheSequenceNumber(cacheSequenceNumber)
        .build()
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(ProtocolConstants.ACTION_GET_SLIDESHOW_CONTENT)
      .setPayload(payloadStore(PayloadId.SLIDESHOW_REQUEST, request.toByteArray()))
      .build()
  }

  fun pageDown(docId: String): Command = docAction(docId, ProtocolConstants.ACTION_PAGE_DOWN)

  fun pageUp(docId: String): Command = docAction(docId, ProtocolConstants.ACTION_PAGE_UP)

  fun goToFirstSlide(docId: String): Command =
    docAction(docId, ProtocolConstants.ACTION_GO_TO_FIRST_SLIDE)

  fun goToLastSlide(docId: String): Command =
    docAction(docId, ProtocolConstants.ACTION_GO_TO_LAST_SLIDE)

  fun endPresentation(docId: String): Command =
    docAction(docId, ProtocolConstants.ACTION_END_PRESENTATION)

  fun goToSlide(docId: String, slideId: Int): Command {
    val payload = SlideNumber.newBuilder().setSlideNumber(slideId).build()
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(ProtocolConstants.ACTION_GO_TO_SLIDE)
      .setPayload(payloadStore(PayloadId.SLIDE_NUMBER, payload.toByteArray()))
      .build()
  }

  fun laserPointer(
    docId: String,
    pointerOn: Boolean,
    xPos: Double,
    yPos: Double,
    token: String,
  ): Command {
    val payload =
      LaserPointerPayload.newBuilder()
        .setPointerOn(pointerOn)
        .setXPos(if (pointerOn) xPos.coerceIn(0.0, 1.0) else 0.0)
        .setYPos(if (pointerOn) yPos.coerceIn(0.0, 1.0) else 0.0)
        .setToken(token)
        .build()
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(ProtocolConstants.ACTION_LASER_POINTER)
      .setPayload(payloadStore(PayloadId.LASER_POINTER, payload.toByteArray()))
      .build()
  }

  private fun docAction(docId: String, action: String): Command {
    return Command.newBuilder()
      .setSourceUri(ProtocolConstants.PHONE_ID)
      .setTargetUri(docId)
      .setAction(action)
      .build()
  }
}
