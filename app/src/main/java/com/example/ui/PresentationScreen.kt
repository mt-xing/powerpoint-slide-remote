package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.protocol.PresentationState
import com.example.protocol.SlideModel
import com.example.ui.theme.LocalStatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresentationScreen(
  presentation: PresentationState,
  notesFontSizeSp: Float,
  errorCount: Int,
  showAllSlidesSheet: Boolean,
  onBackToDecks: () -> Unit,
  onOpenLog: () -> Unit,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onFirstSlide: () -> Unit,
  onLastSlide: () -> Unit,
  onRefreshSlides: () -> Unit,
  onStartShow: () -> Unit,
  onEndShow: () -> Unit,
  onGoToSlide: (Int) -> Unit,
  onLaserMove: (Float, Float) -> Unit,
  onLaserStop: () -> Unit,
  onSetAllSlidesSheet: (Boolean) -> Unit,
  onAdjustNotesFontSize: (Float) -> Unit,
) {
  val haptic = LocalHapticFeedback.current
  var showOverflow by remember { mutableStateOf(false) }
  var showEndConfirm by remember { mutableStateOf(false) }

  // Ensure laser is always turned off if the user navigates away or screen disposes.
  DisposableEffect(Unit) {
    onDispose { onLaserStop() }
  }

  BackHandler {
    if (showAllSlidesSheet) {
      onSetAllSlidesSheet(false)
    } else {
      onBackToDecks()
    }
  }

  if (showEndConfirm) {
    AlertDialog(
      onDismissRequest = { showEndConfirm = false },
      title = { Text(stringResource(R.string.confirm_end_show_title)) },
      text = { Text(stringResource(R.string.confirm_end_show_body)) },
      confirmButton = {
        Button(
          onClick = {
            showEndConfirm = false
            onEndShow()
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("confirm_end_show_button"),
        ) {
          Text(stringResource(R.string.action_end_show))
        }
      },
      dismissButton = {
        TextButton(onClick = { showEndConfirm = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  if (showAllSlidesSheet) {
    AllSlidesModalSheet(
      presentation = presentation,
      onDismiss = { onSetAllSlidesSheet(false) },
      onSelectSlide = { pos ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onGoToSlide(pos)
      },
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(
            onClick = onBackToDecks,
            modifier = Modifier.testTag("back_to_decks_button"),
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
              text = presentation.deckTitle,
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val counterText =
              buildString {
                if (presentation.currentPosition > 0 && presentation.slideCount > 0) {
                  append("${presentation.currentPosition} / ${presentation.slideCount}")
                } else if (presentation.currentPosition > 0) {
                  append("Slide ${presentation.currentPosition}")
                } else if (presentation.slideCount > 0) {
                  append("${presentation.slideCount} slides")
                } else {
                  append("Waiting for PC…")
                }
                val section = presentation.currentSectionName
                if (section.isNotBlank()) {
                  append("  ·  ")
                  append(section)
                }
              }
            Text(
              text = counterText,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        actions = {
          IconButton(
            onClick = { onSetAllSlidesSheet(true) },
            modifier = Modifier.testTag("all_slides_button"),
          ) {
            Icon(
              imageVector = Icons.Default.GridView,
              contentDescription = stringResource(R.string.action_all_slides),
            )
          }
          LogIconButton(errorCount = errorCount, onClick = onOpenLog)
          Box {
            IconButton(
              onClick = { showOverflow = true },
              modifier = Modifier.testTag("presentation_overflow_button"),
            ) {
              Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.cd_more_options),
              )
            }
            DropdownMenu(
              expanded = showOverflow,
              onDismissRequest = { showOverflow = false },
            ) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.action_first_slide)) },
                leadingIcon = { Icon(Icons.Default.FirstPage, contentDescription = null) },
                enabled = presentation.isShowing,
                onClick = {
                  showOverflow = false
                  onFirstSlide()
                },
                modifier = Modifier.testTag("menu_first_slide"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.action_last_slide)) },
                leadingIcon = { Icon(Icons.Default.LastPage, contentDescription = null) },
                enabled = presentation.isShowing,
                onClick = {
                  showOverflow = false
                  onLastSlide()
                },
                modifier = Modifier.testTag("menu_last_slide"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.action_refresh_slides)) },
                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                onClick = {
                  showOverflow = false
                  onRefreshSlides()
                },
                modifier = Modifier.testTag("menu_refresh_slides"),
              )
              if (presentation.showEnded) {
                DropdownMenuItem(
                  text = { Text(stringResource(R.string.action_start_show)) },
                  leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                  onClick = {
                    showOverflow = false
                    onStartShow()
                  },
                  modifier = Modifier.testTag("menu_start_show"),
                )
              } else {
                DropdownMenuItem(
                  text = { Text(stringResource(R.string.action_sync_slide)) },
                  leadingIcon = { Icon(Icons.Default.Sync, contentDescription = null) },
                  onClick = {
                    showOverflow = false
                    onStartShow()
                  },
                  modifier = Modifier.testTag("menu_sync_current_slide"),
                )
                DropdownMenuItem(
                  text = { Text(stringResource(R.string.action_end_show)) },
                  leadingIcon = {
                    Icon(
                      Icons.Default.StopCircle,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.error,
                    )
                  },
                  onClick = {
                    showOverflow = false
                    showEndConfirm = true
                  },
                  modifier = Modifier.testTag("menu_end_show"),
                )
              }
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background
        ),
      )
    },
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
  ) { innerPadding ->
    BoxWithConstraints(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
      val isWide = maxWidth >= 680.dp
      if (isWide) {
        ExpandedPresentationLayout(
          presentation = presentation,
          notesFontSizeSp = notesFontSizeSp,
          onPrevious = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onPrevious()
          },
          onNext = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onNext()
          },
          onStartShow = onStartShow,
          onLaserMove = onLaserMove,
          onLaserStop = onLaserStop,
          onAdjustNotesFontSize = onAdjustNotesFontSize,
        )
      } else {
        CompactPresentationLayout(
          presentation = presentation,
          notesFontSizeSp = notesFontSizeSp,
          onPrevious = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onPrevious()
          },
          onNext = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onNext()
          },
          onStartShow = onStartShow,
          onLaserMove = onLaserMove,
          onLaserStop = onLaserStop,
          onAdjustNotesFontSize = onAdjustNotesFontSize,
        )
      }
    }
  }
}

@Composable
private fun CompactPresentationLayout(
  presentation: PresentationState,
  notesFontSizeSp: Float,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onStartShow: () -> Unit,
  onLaserMove: (Float, Float) -> Unit,
  onLaserStop: () -> Unit,
  onAdjustNotesFontSize: (Float) -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    AnimatedVisibility(visible = presentation.showEnded) {
      ShowEndedBanner(onStartShow = onStartShow)
    }

    // Large current slide (exact image bounds = laser pointer touch area)
    CurrentSlideLaserCard(
      presentation = presentation,
      onLaserMove = onLaserMove,
      onLaserStop = onLaserStop,
      modifier = Modifier.fillMaxWidth(),
    )

    // Next slide preview strip + current slide title/meta
    NextSlideRow(
      presentation = presentation,
      modifier = Modifier.fillMaxWidth(),
    )

    // Speaker notes scrollable card
    SpeakerNotesCard(
      notes = presentation.effectiveCurrentNotes,
      fontSizeSp = notesFontSizeSp,
      onAdjustFontSize = onAdjustNotesFontSize,
      modifier = Modifier.fillMaxWidth().weight(1f),
    )

    // Bottom navigation controls
    PresentationNavBar(
      enabled = !presentation.showEnded,
      onPrevious = onPrevious,
      onNext = onNext,
      modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
  }
}

@Composable
private fun ExpandedPresentationLayout(
  presentation: PresentationState,
  notesFontSizeSp: Float,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onStartShow: () -> Unit,
  onLaserMove: (Float, Float) -> Unit,
  onLaserStop: () -> Unit,
  onAdjustNotesFontSize: (Float) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Column(
      modifier = Modifier.weight(1.35f).fillMaxHeight(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      AnimatedVisibility(visible = presentation.showEnded) {
        ShowEndedBanner(onStartShow = onStartShow)
      }
      Box(
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentAlignment = Alignment.Center,
      ) {
        CurrentSlideLaserCard(
          presentation = presentation,
          onLaserMove = onLaserMove,
          onLaserStop = onLaserStop,
        )
      }
      PresentationNavBar(
        enabled = !presentation.showEnded,
        onPrevious = onPrevious,
        onNext = onNext,
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
      )
    }

    Column(
      modifier = Modifier.weight(1f).fillMaxHeight(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      NextSlideRow(presentation = presentation, modifier = Modifier.fillMaxWidth())
      SpeakerNotesCard(
        notes = presentation.effectiveCurrentNotes,
        fontSizeSp = notesFontSizeSp,
        onAdjustFontSize = onAdjustNotesFontSize,
        modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp),
      )
    }
  }
}

@Composable
private fun ShowEndedBanner(
  onStartShow: () -> Unit,
) {
  val status = LocalStatusColors.current
  Card(
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, status.warning.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
    colors = CardDefaults.cardColors(containerColor = status.warningContainer),
    shape = RoundedCornerShape(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.label_show_ended),
          style = MaterialTheme.typography.titleSmall,
          color = status.onWarningContainer,
        )
        Text(
          text = "Tap Start show to resume presenting on PC.",
          style = MaterialTheme.typography.bodySmall,
          color = status.onWarningContainer.copy(alpha = 0.85f),
        )
      }
      Spacer(Modifier.width(10.dp))
      Button(
        onClick = onStartShow,
        modifier = Modifier.testTag("start_show_button"),
      ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.action_start_show))
      }
    }
  }
}

/**
 * Renders the current slide image at its exact aspect ratio so the laser pointer touch area
 * matches the slide image bounds pixel-for-pixel (no letterbox dead zones).
 */
@Composable
private fun CurrentSlideLaserCard(
  presentation: PresentationState,
  onLaserMove: (Float, Float) -> Unit,
  onLaserStop: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val currentSlide = presentation.currentSlide
  val decoded = rememberSlideImage(currentSlide?.thumbnailBytes)
  val aspect = decoded?.aspectRatio ?: (16f / 9f)
  val canLaser = presentation.isShowing && !presentation.showEnded
  val laserActive = presentation.laserActive && canLaser
  val currentMove by rememberUpdatedState(onLaserMove)
  val currentStop by rememberUpdatedState(onLaserStop)
  val laserColor = MaterialTheme.colorScheme.primary
  val cd = stringResource(R.string.cd_current_slide)

  val borderColor =
    if (laserActive) laserColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)

  Box(
    modifier = modifier,
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .aspectRatio(aspect)
          .clip(RoundedCornerShape(14.dp))
          .border(width = if (laserActive) 2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
          .background(Color.Black)
          .semantics { contentDescription = cd }
          .pointerInput(canLaser) {
            if (!canLaser) return@pointerInput
            awaitEachGesture {
              try {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                val w = size.width.coerceAtLeast(1)
                val h = size.height.coerceAtLeast(1)
                currentMove(
                  (down.position.x / w).coerceIn(0f, 1f),
                  (down.position.y / h).coerceIn(0f, 1f),
                )
                while (true) {
                  val event = awaitPointerEvent()
                  val change = event.changes.firstOrNull { it.id == down.id }
                  if (change == null || !change.pressed) break
                  change.consume()
                  currentMove(
                    (change.position.x / w).coerceIn(0f, 1f),
                    (change.position.y / h).coerceIn(0f, 1f),
                  )
                }
              } finally {
                currentStop()
              }
            }
          }
          .testTag("current_slide_laser_surface")
    ) {
      if (decoded != null) {
        Image(
          bitmap = decoded.image,
          contentDescription = null,
          contentScale = ContentScale.FillBounds,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        SlidePlaceholder(
          slideNumber = presentation.currentPosition,
          subtitle = if (presentation.currentPosition > 0) "Waiting for thumbnail" else "No active slide",
        )
      }

      // Live local laser reticle while dragging
      if (laserActive) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          val cx = presentation.laserX.coerceIn(0f, 1f) * size.width
          val cy = presentation.laserY.coerceIn(0f, 1f) * size.height
          val center = Offset(cx, cy)
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(laserColor.copy(alpha = 0.85f), laserColor.copy(alpha = 0f)),
                center = center,
                radius = 28.dp.toPx(),
              ),
            radius = 28.dp.toPx(),
            center = center,
          )
          drawCircle(color = laserColor, radius = 6.dp.toPx(), center = center)
          drawCircle(color = Color.White, radius = 2.5.dp.toPx(), center = center)
        }
      }
    }
  }
}

@Composable
private fun NextSlideRow(
  presentation: PresentationState,
  modifier: Modifier = Modifier,
) {
  val nextSlide = presentation.nextVisibleSlide
  val nextDecoded = rememberSlideImage(nextSlide?.thumbnailBytes)
  val skippedCount =
    if (nextSlide != null && presentation.currentPosition > 0) {
      (nextSlide.position - presentation.currentPosition - 1).coerceAtLeast(0)
    } else {
      0
    }

  Card(
    modifier =
      modifier.border(
        1.dp,
        MaterialTheme.colorScheme.outlineVariant,
        RoundedCornerShape(16.dp),
      ),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(16.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Smaller "Next" slide thumbnail
      val thumbAspect = nextDecoded?.aspectRatio ?: (16f / 9f)
      Box(
        modifier =
          Modifier
            .width(128.dp)
            .aspectRatio(thumbAspect)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .testTag("next_slide_preview")
      ) {
        if (nextSlide == null) {
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = stringResource(R.string.label_end_of_show),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else if (nextDecoded != null) {
          Image(
            bitmap = nextDecoded.image,
            contentDescription = stringResource(R.string.cd_next_slide),
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          SlidePlaceholder(slideNumber = nextSlide.position)
        }
      }

      Spacer(Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(6.dp),
          ) {
            Text(
              text = stringResource(R.string.label_next_slide),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
          if (nextSlide != null) {
            Spacer(Modifier.width(6.dp))
            Text(
              text = "#${nextSlide.position}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (skippedCount > 0) {
            Spacer(Modifier.width(6.dp))
            Text(
              text = "(skipped $skippedCount)",
              style = MaterialTheme.typography.bodySmall,
              color = LocalStatusColors.current.warning,
              maxLines = 1,
            )
          }
        }

        if (nextSlide == null) {
          Text(
            text = stringResource(R.string.label_end_of_show),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          val nextTitle = nextSlide.title.ifBlank { "Slide ${nextSlide.position}" }
          Text(
            text = nextTitle,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (presentation.isShowing && !presentation.showEnded) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Outlined.TouchApp,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
              modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = stringResource(R.string.label_laser_hint),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SpeakerNotesCard(
  notes: String,
  fontSizeSp: Float,
  onAdjustFontSize: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier =
      modifier.border(
        1.dp,
        MaterialTheme.colorScheme.outlineVariant,
        RoundedCornerShape(16.dp),
      ),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    shape = RoundedCornerShape(16.dp),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(R.string.label_speaker_notes),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        IconButton(
          onClick = { onAdjustFontSize(-2f) },
          modifier = Modifier.testTag("notes_font_smaller"),
        ) {
          Text(
            text = "A−",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = { onAdjustFontSize(2f) },
          modifier = Modifier.testTag("notes_font_larger"),
        ) {
          Text(
            text = "A+",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      val scrollState = rememberScrollState()
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
      ) {
        if (notes.isBlank()) {
          Text(
            text = stringResource(R.string.label_no_notes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
          )
        } else {
          Text(
            text = notes,
            style =
              MaterialTheme.typography.bodyLarge.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.45f).sp,
              ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("speaker_notes_text"),
          )
        }
      }
    }
  }
}

@Composable
private fun PresentationNavBar(
  enabled: Boolean,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    FilledTonalButton(
      onClick = onPrevious,
      enabled = enabled,
      shape = RoundedCornerShape(16.dp),
      modifier = Modifier.weight(1f).height(58.dp).testTag("prev_slide_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = null,
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.width(8.dp))
      Text(
        text = stringResource(R.string.action_previous),
        style = MaterialTheme.typography.titleMedium,
      )
    }

    Button(
      onClick = onNext,
      enabled = enabled,
      shape = RoundedCornerShape(16.dp),
      modifier = Modifier.weight(1.3f).height(58.dp).testTag("next_slide_button"),
    ) {
      Text(
        text = stringResource(R.string.action_next),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )
      Spacer(Modifier.width(8.dp))
      Icon(
        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
        contentDescription = null,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllSlidesModalSheet(
  presentation: PresentationState,
  onDismiss: () -> Unit,
  onSelectSlide: (Int) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val slides = presentation.orderedSlides

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "All slides (${slides.size})",
          style = MaterialTheme.typography.titleLarge,
          modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.action_close))
        }
      }

      if (slides.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxWidth().height(160.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "Waiting for slide metadata from PC…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyVerticalGrid(
          columns = GridCells.Adaptive(minSize = 148.dp),
          contentPadding = PaddingValues(bottom = 28.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.fillMaxWidth().height(480.dp),
        ) {
          items(slides, key = { it.position }) { slide ->
            SlideGridItem(
              slide = slide,
              isCurrent = slide.position == presentation.currentPosition,
              onClick = { onSelectSlide(slide.position) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SlideGridItem(
  slide: SlideModel,
  isCurrent: Boolean,
  onClick: () -> Unit,
) {
  val decoded = rememberSlideImage(slide.thumbnailBytes)
  val borderColor =
    if (isCurrent) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outlineVariant

  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .border(if (isCurrent) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(onClick = onClick)
        .padding(6.dp)
        .testTag("grid_slide_${slide.position}")
  ) {
    if (slide.sectionName.isNotBlank()) {
      Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.padding(bottom = 4.dp),
      ) {
        Text(
          text = slide.sectionName,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
      }
    }

    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .aspectRatio(decoded?.aspectRatio ?: (16f / 9f))
          .clip(RoundedCornerShape(8.dp))
          .alpha(if (slide.isHidden) 0.45f else 1f)
    ) {
      if (decoded != null) {
        Image(
          bitmap = decoded.image,
          contentDescription = "Slide ${slide.position}",
          contentScale = ContentScale.FillBounds,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        SlidePlaceholder(slideNumber = slide.position)
      }

      if (slide.isHidden) {
        Surface(
          color = Color.Black.copy(alpha = 0.72f),
          shape = RoundedCornerShape(6.dp),
          modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.VisibilityOff,
              contentDescription = stringResource(R.string.label_hidden),
              tint = Color.White,
              modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(
              text = stringResource(R.string.label_hidden),
              style = MaterialTheme.typography.labelSmall,
              color = Color.White,
            )
          }
        }
      }
    }

    Spacer(Modifier.height(4.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      val numberLabel =
        if (slide.printedNumber != null && slide.printedNumber != slide.position) {
          "${slide.position} (#${slide.printedNumber})"
        } else {
          "${slide.position}"
        }
      Text(
        text = numberLabel,
        style = MaterialTheme.typography.labelSmall,
        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (slide.title.isNotBlank()) {
        Spacer(Modifier.width(6.dp))
        Text(
          text = slide.title,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
