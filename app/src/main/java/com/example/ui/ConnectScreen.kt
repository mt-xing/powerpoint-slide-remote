package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluetooth.PairedDevicesResult
import com.example.bluetooth.PairedPcDevice
import com.example.protocol.ConnectionPhase
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
  pairedResult: PairedDevicesResult,
  lastDeviceAddress: String?,
  phase: ConnectionPhase,
  errorCount: Int,
  onSelectDevice: (PairedPcDevice) -> Unit,
  onRetryLast: () -> Unit,
  onCancelConnect: () -> Unit,
  onRefreshDevices: () -> Unit,
  onRequestPermission: () -> Unit,
  onOpenAppSettings: () -> Unit,
  onOpenBluetoothSettings: () -> Unit,
  onEnableBluetooth: () -> Unit,
  onOpenLog: () -> Unit,
) {
  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier =
                Modifier
                  .size(12.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = stringResource(R.string.title_connect),
              style = MaterialTheme.typography.headlineSmall,
            )
          }
        },
        actions = {
          IconButton(
            onClick = onRefreshDevices,
            modifier = Modifier.testTag("refresh_devices_button"),
          ) {
            Icon(
              imageVector = Icons.Default.Refresh,
              contentDescription = "Refresh paired devices",
            )
          }
          LogIconButton(errorCount = errorCount, onClick = onOpenLog)
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background
        ),
      )
    },
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Active connection / retry / error banners
        when (phase) {
          is ConnectionPhase.Connecting -> {
            item(key = "connecting_banner") {
              ConnectingCard(
                deviceName = phase.deviceName,
                step = phase.step,
                onCancel = onCancelConnect,
              )
            }
          }
          is ConnectionPhase.Retrying -> {
            item(key = "retrying_banner") {
              RetryingCard(
                deviceName = phase.deviceName,
                attempt = phase.attempt,
                maxAttempts = phase.maxAttempts,
                secondsRemaining = phase.secondsRemaining,
                onCancel = onCancelConnect,
              )
            }
          }
          is ConnectionPhase.Failed -> {
            item(key = "failed_banner") {
              FailedBanner(
                deviceName = phase.deviceName,
                codeName = phase.info.code.name,
                message = phase.info.message,
                onRetry = onRetryLast,
              )
            }
          }
          else -> Unit
        }

        // Bluetooth state / paired PC list
        when (pairedResult) {
          PairedDevicesResult.PermissionDenied -> {
            item(key = "permission_card") {
              PermissionRequiredCard(
                onRequestPermission = onRequestPermission,
                onOpenAppSettings = onOpenAppSettings,
              )
            }
          }
          PairedDevicesResult.BluetoothUnavailable -> {
            item(key = "bt_unavailable") {
              StatusMessageCard(
                icon = Icons.Outlined.BluetoothDisabled,
                title = "Bluetooth unavailable",
                subtitle = "This device does not expose a Bluetooth Classic adapter required for Office Remote.",
              )
            }
          }
          PairedDevicesResult.BluetoothDisabled -> {
            item(key = "bt_disabled") {
              BluetoothDisabledCard(
                onEnableBluetooth = onEnableBluetooth,
                onOpenBluetoothSettings = onOpenBluetoothSettings,
              )
            }
          }
          is PairedDevicesResult.Ready -> {
            item(key = "paired_header") {
              Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.label_paired_pcs),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                  onClick = onOpenBluetoothSettings,
                  modifier = Modifier.testTag("bt_settings_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text("Bluetooth settings")
                }
              }
            }

            if (pairedResult.devices.isEmpty()) {
              item(key = "empty_paired") {
                EmptyPairedDevicesCard(onOpenBluetoothSettings = onOpenBluetoothSettings)
              }
            } else {
              val sortedDevices =
                pairedResult.devices.sortedByDescending { it.address == lastDeviceAddress }
              items(sortedDevices, key = { it.address }) { device ->
                val isConnecting =
                  phase is ConnectionPhase.Connecting || phase is ConnectionPhase.Retrying
                PairedDeviceCard(
                  device = device,
                  isLastUsed = device.address == lastDeviceAddress,
                  enabled = !isConnecting,
                  onClick = { onSelectDevice(device) },
                )
              }
            }
          }
        }

        // PC setup checklist hints
        item(key = "pc_hints") {
          Spacer(Modifier.height(4.dp))
          PcHintsCard(initiallyExpanded = true)
          Spacer(Modifier.height(16.dp))
        }
      }
    }
  }
}

@Composable
private fun ConnectingCard(
  deviceName: String,
  step: String,
  onCancel: () -> Unit,
) {
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    shape = RoundedCornerShape(18.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(
        modifier = Modifier.size(28.dp),
        strokeWidth = 3.dp,
        color = MaterialTheme.colorScheme.secondary,
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Connecting to $deviceName",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
          text = step,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
        )
      }
      TextButton(
        onClick = onCancel,
        modifier = Modifier.testTag("cancel_connect_button"),
      ) {
        Text(stringResource(R.string.action_cancel))
      }
    }
  }
}

@Composable
private fun RetryingCard(
  deviceName: String,
  attempt: Int,
  maxAttempts: Int,
  secondsRemaining: Int,
  onCancel: () -> Unit,
) {
  val status = LocalStatusColors.current
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, status.warning.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
    colors = CardDefaults.cardColors(containerColor = status.warningContainer),
    shape = RoundedCornerShape(18.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(
        modifier = Modifier.size(24.dp),
        strokeWidth = 2.5.dp,
        color = status.warning,
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.status_retrying),
          style = MaterialTheme.typography.titleSmall,
          color = status.onWarningContainer,
        )
        Text(
          text = "$deviceName · Retry $attempt/$maxAttempts in ${secondsRemaining}s",
          style = MaterialTheme.typography.bodySmall,
          color = status.onWarningContainer.copy(alpha = 0.85f),
        )
      }
      TextButton(
        onClick = onCancel,
        modifier = Modifier.testTag("cancel_retry_button"),
      ) {
        Text(stringResource(R.string.action_cancel), color = status.onWarningContainer)
      }
    }
  }
}

@Composable
private fun FailedBanner(
  deviceName: String,
  codeName: String,
  message: String,
  onRetry: () -> Unit,
) {
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    shape = RoundedCornerShape(18.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Default.ErrorOutline,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = "Disconnected · $deviceName",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.weight(1f),
        )
      }
      Spacer(Modifier.height(6.dp))
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      Spacer(Modifier.height(4.dp))
      Text(
        text = "Code: $codeName",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f),
      )
      Spacer(Modifier.height(10.dp))
      Button(
        onClick = onRetry,
        modifier = Modifier.testTag("retry_connect_button"),
      ) {
        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.action_retry))
      }
    }
  }
}

@Composable
private fun PairedDeviceCard(
  device: PairedPcDevice,
  isLastUsed: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .border(
          width = if (isLastUsed) 1.5.dp else 1.dp,
          color =
            if (isLastUsed) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant,
          shape = RoundedCornerShape(18.dp),
        )
        .clickable(enabled = enabled, onClick = onClick)
        .testTag("paired_device_card_${device.address}"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(18.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
              Brush.linearGradient(
                listOf(
                  MaterialTheme.colorScheme.secondaryContainer,
                  MaterialTheme.colorScheme.surfaceContainerHigh,
                )
              )
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Default.Computer,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.size(22.dp),
        )
      }
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = device.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          if (isLastUsed) {
            Spacer(Modifier.width(8.dp))
            Surface(
              color = MaterialTheme.colorScheme.primaryContainer,
              shape = RoundedCornerShape(999.dp),
            ) {
              Text(
                text = stringResource(R.string.label_last_used),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
              )
            }
          }
        }
        Spacer(Modifier.height(2.dp))
        Text(
          text = device.address,
          fontFamily = MonoFontFamily,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = "Connect",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun PermissionRequiredCard(
  onRequestPermission: () -> Unit,
  onOpenAppSettings: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(20.dp),
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Icon(
        imageVector = Icons.Default.Bluetooth,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp),
      )
      Spacer(Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.bt_permission_title),
        style = MaterialTheme.typography.titleLarge,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = stringResource(R.string.bt_permission_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(16.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
          onClick = onRequestPermission,
          modifier = Modifier.testTag("grant_permission_button"),
        ) {
          Text(stringResource(R.string.action_grant_permission))
        }
        OutlinedButton(
          onClick = onOpenAppSettings,
          modifier = Modifier.testTag("open_app_settings_button"),
        ) {
          Text("Settings")
        }
      }
    }
  }
}

@Composable
private fun BluetoothDisabledCard(
  onEnableBluetooth: () -> Unit,
  onOpenBluetoothSettings: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(20.dp),
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Icon(
        imageVector = Icons.Outlined.BluetoothDisabled,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp),
      )
      Spacer(Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.bt_disabled_title),
        style = MaterialTheme.typography.titleLarge,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = stringResource(R.string.bt_disabled_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(16.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
          onClick = onEnableBluetooth,
          modifier = Modifier.testTag("enable_bt_button"),
        ) {
          Text(stringResource(R.string.action_enable_bluetooth))
        }
        OutlinedButton(onClick = onOpenBluetoothSettings) {
          Text(stringResource(R.string.action_open_bt_settings))
        }
      }
    }
  }
}

@Composable
private fun EmptyPairedDevicesCard(
  onOpenBluetoothSettings: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(20.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Icon(
        imageVector = Icons.Default.Computer,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(36.dp),
      )
      Spacer(Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.empty_paired_title),
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = stringResource(R.string.empty_paired_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(16.dp))
      Button(
        onClick = onOpenBluetoothSettings,
        modifier = Modifier.testTag("empty_open_bt_settings_button"),
      ) {
        Text(stringResource(R.string.action_open_bt_settings))
      }
    }
  }
}

@Composable
private fun StatusMessageCard(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  subtitle: String,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(20.dp),
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
      Spacer(Modifier.height(12.dp))
      Text(text = title, style = MaterialTheme.typography.titleLarge)
      Spacer(Modifier.height(6.dp))
      Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
