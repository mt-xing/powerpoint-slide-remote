package com.example.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.protocol.LogDirection
import com.example.protocol.ProtocolLogEntry
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoFontFamily

private enum class LogFilter(val label: String) {
  COMMANDS("Commands"),
  ALL("All"),
  ERRORS("Errors"),
  HEARTBEATS("Heartbeats"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtocolLogScreen(
  entries: List<ProtocolLogEntry>,
  shareTextProvider: () -> String,
  onClear: () -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  var filter by rememberSaveable { mutableStateOf(LogFilter.COMMANDS) }
  val timeFormat = remember { ProtocolLogEntry.defaultTimeFormat() }

  BackHandler(onBack = onBack)

  val filtered =
    remember(entries, filter) {
      val base =
        when (filter) {
          LogFilter.ALL -> entries
          LogFilter.COMMANDS -> entries.filter { !it.isHeartbeat }
          LogFilter.ERRORS -> entries.filter { it.direction == LogDirection.ERROR }
          LogFilter.HEARTBEATS -> entries.filter { it.isHeartbeat }
        }
      base.asReversed()
    }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("log_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.action_back),
            )
          }
        },
        title = {
          Column {
            Text(
              text = stringResource(R.string.title_log),
              style = MaterialTheme.typography.headlineSmall,
            )
            Text(
              text = "${entries.size} entries total",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = {
          IconButton(
            onClick = onClear,
            modifier = Modifier.testTag("clear_log_button"),
          ) {
            Icon(
              imageVector = Icons.Default.DeleteSweep,
              contentDescription = stringResource(R.string.action_clear_log),
            )
          }
          IconButton(
            onClick = {
              val intent =
                Intent(Intent.ACTION_SEND).apply {
                  type = "text/plain"
                  putExtra(Intent.EXTRA_SUBJECT, "Slide Remote Protocol Log")
                  putExtra(Intent.EXTRA_TEXT, shareTextProvider())
                }
              context.startActivity(Intent.createChooser(intent, "Share protocol log"))
            },
            modifier = Modifier.testTag("share_log_button"),
          ) {
            Icon(
              imageVector = Icons.Default.Share,
              contentDescription = stringResource(R.string.action_share_log),
            )
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background
        ),
      )
    },
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        LogFilter.entries.forEach { option ->
          FilterChip(
            selected = filter == option,
            onClick = { filter = option },
            label = { Text(option.label) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("log_filter_${option.name.lowercase()}"),
          )
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

      if (filtered.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(
            text = "No log entries match this filter.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          items(filtered, key = { it.id }) { entry ->
            LogEntryRow(entry = entry, line = entry.formatLine(timeFormat))
          }
        }
      }
    }
  }
}

@Composable
private fun LogEntryRow(
  entry: ProtocolLogEntry,
  line: String,
) {
  val status = LocalStatusColors.current
  val badgeColor =
    when (entry.direction) {
      LogDirection.TX -> MaterialTheme.colorScheme.secondary
      LogDirection.RX -> status.connected
      LogDirection.ERROR -> MaterialTheme.colorScheme.error
      LogDirection.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    }

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .background(
          color =
            if (entry.direction == LogDirection.ERROR)
              MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceContainer,
          shape = RoundedCornerShape(8.dp),
        )
        .padding(horizontal = 10.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier =
        Modifier
          .width(3.dp)
          .padding(vertical = 2.dp)
          .background(badgeColor, RoundedCornerShape(2.dp))
          .padding(top = 12.dp)
    )
    Spacer(Modifier.width(8.dp))
    Text(
      text = line,
      fontFamily = MonoFontFamily,
      fontSize = 11.sp,
      lineHeight = 15.sp,
      color =
        if (entry.direction == LogDirection.ERROR) MaterialTheme.colorScheme.onErrorContainer
        else MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
  }
}
