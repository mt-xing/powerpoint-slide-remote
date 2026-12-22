package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhonelinkSetup
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

data class DecodedSlideImage(
  val image: ImageBitmap,
  val aspectRatio: Float,
)

@Composable
fun rememberSlideImage(bytes: ByteArray?): DecodedSlideImage? {
  return remember(bytes) {
    if (bytes == null || bytes.isEmpty()) return@remember null
    val bmp: Bitmap =
      try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
      } catch (_: Exception) {
        null
      } ?: return@remember null
    val ratio =
      if (bmp.width > 0 && bmp.height > 0) {
        (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.5f, 3.0f)
      } else {
        16f / 9f
      }
    DecodedSlideImage(image = bmp.asImageBitmap(), aspectRatio = ratio)
  }
}

@Composable
fun LogIconButton(
  errorCount: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  IconButton(
    onClick = onClick,
    modifier = modifier.testTag("open_log_button"),
  ) {
    if (errorCount > 0) {
      BadgedBox(
        badge = {
          Badge(containerColor = MaterialTheme.colorScheme.error) {
            Text(
              text = if (errorCount > 99) "99+" else errorCount.toString(),
              style = MaterialTheme.typography.labelSmall,
            )
          }
        }
      ) {
        Icon(
          imageVector = Icons.Outlined.BugReport,
          contentDescription = stringResource(R.string.cd_protocol_log),
        )
      }
    } else {
      Icon(
        imageVector = Icons.Outlined.BugReport,
        contentDescription = stringResource(R.string.cd_protocol_log),
      )
    }
  }
}

@Composable
fun SlidePlaceholder(
  slideNumber: Int,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
) {
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        text = if (slideNumber > 0) "$slideNumber" else "—",
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Bold,
      )
      if (!subtitle.isNullOrBlank()) {
        Spacer(Modifier.height(4.dp))
        Text(
          text = subtitle,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
      }
    }
  }
}

@Composable
fun StatusDot(
  color: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .size(10.dp)
        .clip(CircleShape)
        .background(color)
  )
}

@Composable
fun PcHintsCard(
  initiallyExpanded: Boolean = true,
  modifier: Modifier = Modifier,
) {
  var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .border(
          width = 1.dp,
          color = MaterialTheme.colorScheme.outlineVariant,
          shape = RoundedCornerShape(16.dp),
        ),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(16.dp),
  ) {
    Column {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("pc_hints_toggle"),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Outlined.Info,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = stringResource(R.string.label_pc_hints_title),
          style = MaterialTheme.typography.titleSmall,
          modifier = Modifier.weight(1f),
        )
        Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = if (expanded) "Collapse hints" else "Expand hints",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(),
        exit = shrinkVertically(),
      ) {
        Column(
          modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          HintRow(
            icon = Icons.Outlined.PhonelinkSetup,
            text = stringResource(R.string.hint_office_remote_tab),
          )
          HintRow(
            icon = Icons.Outlined.Info,
            text = stringResource(R.string.hint_paired_pc),
          )
          HintRow(
            icon = Icons.Outlined.Save,
            text = stringResource(R.string.hint_save_deck),
          )
          HintRow(
            icon = Icons.Outlined.Shield,
            text = stringResource(R.string.hint_protected_view),
          )
        }
      }
    }
  }
}

@Composable
private fun HintRow(
  icon: ImageVector,
  text: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.Top,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(top = 2.dp).size(18.dp),
    )
    Spacer(Modifier.width(10.dp))
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
