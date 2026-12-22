package com.example.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.DeckSummary
import com.example.ui.theme.LocalStatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckListScreen(
  connectedDeviceName: String,
  decks: List<DeckSummary>,
  errorCount: Int,
  onSelectDeck: (DeckSummary) -> Unit,
  onDisconnect: () -> Unit,
  onOpenLog: () -> Unit,
) {
  var showDisconnectConfirm by remember { mutableStateOf(false) }

  BackHandler { showDisconnectConfirm = true }

  if (showDisconnectConfirm) {
    AlertDialog(
      onDismissRequest = { showDisconnectConfirm = false },
      title = { Text(stringResource(R.string.confirm_disconnect_title)) },
      text = { Text(stringResource(R.string.confirm_disconnect_body)) },
      confirmButton = {
        Button(
          onClick = {
            showDisconnectConfirm = false
            onDisconnect()
          },
          modifier = Modifier.testTag("confirm_disconnect_button"),
        ) {
          Text(stringResource(R.string.action_disconnect))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDisconnectConfirm = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = stringResource(R.string.title_decks),
              style = MaterialTheme.typography.headlineSmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
              StatusDot(color = LocalStatusColors.current.connected)
              Spacer(Modifier.width(6.dp))
              Text(
                text = connectedDeviceName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        actions = {
          LogIconButton(errorCount = errorCount, onClick = onOpenLog)
          IconButton(
            onClick = { showDisconnectConfirm = true },
            modifier = Modifier.testTag("disconnect_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.LinkOff,
              contentDescription = stringResource(R.string.action_disconnect),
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
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (decks.size >= 2) {
          item(key = "multi_deck_warning") {
            val status = LocalStatusColors.current
            Card(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .border(1.dp, status.warning.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
              colors = CardDefaults.cardColors(containerColor = status.warningContainer),
              shape = RoundedCornerShape(16.dp),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Icon(
                  imageVector = Icons.Outlined.WarningAmber,
                  contentDescription = null,
                  tint = status.warning,
                  modifier = Modifier.padding(top = 2.dp).size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                  text = stringResource(R.string.warning_multiple_decks),
                  style = MaterialTheme.typography.bodySmall,
                  color = status.onWarningContainer,
                )
              }
            }
          }
        }

        if (decks.isEmpty()) {
          item(key = "empty_decks") {
            Card(
              modifier = Modifier.fillMaxWidth(),
              colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              shape = RoundedCornerShape(20.dp),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Icon(
                  imageVector = Icons.Default.Slideshow,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                  text = stringResource(R.string.empty_decks_title),
                  style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                  text = stringResource(R.string.empty_decks_subtitle),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        } else {
          items(decks, key = { it.docId.uppercase() }) { deck ->
            DeckRowCard(deck = deck, onClick = { onSelectDeck(deck) })
          }
        }

        item(key = "hints_footer") {
          Spacer(Modifier.height(6.dp))
          PcHintsCard(initiallyExpanded = false)
          Spacer(Modifier.height(16.dp))
        }
      }
    }
  }
}

@Composable
private fun DeckRowCard(
  deck: DeckSummary,
  onClick: () -> Unit,
) {
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        .clickable(onClick = onClick)
        .testTag("deck_card_${deck.docId}"),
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
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Default.Slideshow,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(24.dp),
        )
      }
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = deck.title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        if (deck.docUri.isNotBlank()) {
          Spacer(Modifier.height(2.dp))
          Text(
            text = deck.docUri,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(Modifier.width(8.dp))
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = "Open deck",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
