package com.example.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.protocol.ProtocolConstants
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PairedPcDevice(
  val name: String,
  val address: String,
)

interface BluetoothStreamConnection {
  val inputStream: InputStream
  val outputStream: OutputStream
  fun close()
}

private class RfcommSocketConnection(private val socket: BluetoothSocket) :
  BluetoothStreamConnection {
  override val inputStream: InputStream = socket.inputStream
  override val outputStream: OutputStream = socket.outputStream
  override fun close() {
    try {
      socket.close()
    } catch (_: IOException) {
    }
  }
}

sealed interface PairedDevicesResult {
  data object PermissionDenied : PairedDevicesResult
  data object BluetoothUnavailable : PairedDevicesResult
  data object BluetoothDisabled : PairedDevicesResult
  data class Ready(val devices: List<PairedPcDevice>) : PairedDevicesResult
}

class BluetoothDeviceRepository(private val context: Context) {
  private val adapter: BluetoothAdapter?
    get() = context.getSystemService(BluetoothManager::class.java)?.adapter

  fun hasConnectPermission(): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
      PackageManager.PERMISSION_GRANTED
  }

  @SuppressLint("MissingPermission")
  fun loadPairedDevices(): PairedDevicesResult {
    if (!hasConnectPermission()) return PairedDevicesResult.PermissionDenied
    val btAdapter = adapter ?: return PairedDevicesResult.BluetoothUnavailable
    if (!btAdapter.isEnabled) return PairedDevicesResult.BluetoothDisabled

    return try {
      val bonded: Set<BluetoothDevice> = btAdapter.bondedDevices.orEmpty()
      val list =
        bonded
          .map { device ->
            PairedPcDevice(
              name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
              address = device.address,
            )
          }
          .sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
      PairedDevicesResult.Ready(list)
    } catch (_: SecurityException) {
      PairedDevicesResult.PermissionDenied
    }
  }

  @SuppressLint("MissingPermission")
  suspend fun connectRfcomm(
    deviceAddress: String,
    onSocketCreated: (BluetoothSocket) -> Unit = {},
  ): BluetoothStreamConnection =
    withContext(Dispatchers.IO) {
      if (!hasConnectPermission()) {
        throw SecurityException("BLUETOOTH_CONNECT permission is not granted")
      }
      val btAdapter = adapter ?: throw IOException("Bluetooth adapter is unavailable")
      if (!btAdapter.isEnabled) throw IOException("Bluetooth is turned off")

      val device = btAdapter.getRemoteDevice(deviceAddress)
      val socket = device.createRfcommSocketToServiceRecord(ProtocolConstants.SERVICE_UUID)
      onSocketCreated(socket)
      try {
        // Cancel discovery if active to speed up RFCOMM connection.
        runCatching { btAdapter.cancelDiscovery() }
        socket.connect()
        if (!socket.isConnected) {
          throw IOException("Bluetooth socket failed to connect")
        }
        RfcommSocketConnection(socket)
      } catch (e: Exception) {
        runCatching { socket.close() }
        throw e
      }
    }
}
