package com.example.protocol

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import officeremote.wire.Command

sealed class FrameReadResult {
  data object Heartbeat : FrameReadResult()
  data class CommandFrame(val command: Command, val payloadSizeBytes: Int) : FrameReadResult()
}

class InvalidFrameLengthException(val length: Int) :
  IOException("Invalid frame length: $length bytes (max ${ProtocolConstants.MAX_FRAME_BYTES})")

object FrameCodec {
  private val HEARTBEAT_BYTES = byteArrayOf(0, 0, 0, 0)

  fun encodeHeartbeat(): ByteArray = HEARTBEAT_BYTES.copyOf()

  fun encodeCommand(command: Command): ByteArray {
    val body = command.toByteArray()
    if (body.size > ProtocolConstants.MAX_FRAME_BYTES) {
      throw InvalidFrameLengthException(body.size)
    }
    val frame = ByteArray(4 + body.size)
    writeIntLE(frame, 0, body.size)
    System.arraycopy(body, 0, frame, 4, body.size)
    return frame
  }

  fun writeHeartbeat(output: OutputStream) {
    output.write(HEARTBEAT_BYTES)
    output.flush()
  }

  fun writeCommand(output: OutputStream, command: Command): Int {
    val frame = encodeCommand(command)
    output.write(frame)
    output.flush()
    return frame.size - 4
  }

  /**
   * Reads a single length-prefixed frame from [input].
   * Returns `null` on clean EOF before the first byte of the length header.
   * Throws [InvalidFrameLengthException] if length is negative or exceeds 8 MB.
   */
  fun readFrame(input: InputStream): FrameReadResult? {
    val header = ByteArray(4)
    val firstByte = input.read()
    if (firstByte == -1) return null
    header[0] = firstByte.toByte()
    readFully(input, header, 1, 3)

    val length = readIntLE(header, 0)
    if (length < 0 || length > ProtocolConstants.MAX_FRAME_BYTES) {
      throw InvalidFrameLengthException(length)
    }
    if (length == 0) {
      return FrameReadResult.Heartbeat
    }

    val body = ByteArray(length)
    readFully(input, body, 0, length)
    val command = Command.parseFrom(body)
    return FrameReadResult.CommandFrame(command, length)
  }

  private fun readFully(input: InputStream, buffer: ByteArray, offset: Int, count: Int) {
    var totalRead = 0
    while (totalRead < count) {
      val read = input.read(buffer, offset + totalRead, count - totalRead)
      if (read < 0) {
        throw EOFException("Unexpected end of stream: read $totalRead of $count bytes")
      }
      totalRead += read
    }
  }

  fun readIntLE(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 3].toInt() and 0xFF) shl 24)
  }

  fun writeIntLE(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = (value and 0xFF).toByte()
    bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
  }
}
