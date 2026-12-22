package com.example.protocol

import officeremote.wire.DisconnectCode

data class DisconnectInfo(
  val code: DisconnectCode,
  val message: String,
  val fromServer: Boolean = false,
)

sealed interface ConnectionPhase {
  data object Disconnected : ConnectionPhase
  data class Connecting(val deviceName: String, val step: String = "Opening Bluetooth link…") :
    ConnectionPhase
  data class Retrying(
    val deviceName: String,
    val attempt: Int,
    val maxAttempts: Int,
    val secondsRemaining: Int,
  ) : ConnectionPhase
  data class Connected(val deviceName: String, val remoteBuildTag: String = "") : ConnectionPhase
  data class Failed(val deviceName: String, val info: DisconnectInfo) : ConnectionPhase
}

data class DeckSummary(
  val docId: String,
  val title: String,
  val docUri: String,
  val appUri: String,
)

data class SlideModel(
  val position: Int, // 1-based slide_id (position in deck)
  val printedNumber: Int? = null, // slide_number (display number, may not start at 1)
  val title: String = "",
  val notes: String = "",
  val notesAuthoritative: Boolean = false, // true when populated from GoToSlide
  val sectionName: String = "",
  val isHidden: Boolean = false,
  val thumbnailBytes: ByteArray? = null,
) {
  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is SlideModel) return false
    return position == other.position &&
      printedNumber == other.printedNumber &&
      title == other.title &&
      notes == other.notes &&
      notesAuthoritative == other.notesAuthoritative &&
      sectionName == other.sectionName &&
      isHidden == other.isHidden &&
      thumbnailBytes.contentEquals(other.thumbnailBytes)
  }

  override fun hashCode(): Int {
    var result = position
    result = 31 * result + (printedNumber ?: 0)
    result = 31 * result + title.hashCode()
    result = 31 * result + notes.hashCode()
    result = 31 * result + notesAuthoritative.hashCode()
    result = 31 * result + sectionName.hashCode()
    result = 31 * result + isHidden.hashCode()
    result = 31 * result + (thumbnailBytes?.contentHashCode() ?: 0)
    return result
  }
}

data class PresentationState(
  val docId: String,
  val deckTitle: String,
  val slideCount: Int = 0,
  val currentPosition: Int = 0, // 0 means unknown / waiting for GoToSlide
  val currentTitleOverride: String? = null,
  val isShowing: Boolean = false,
  val showEnded: Boolean = false,
  val slides: Map<Int, SlideModel> = emptyMap(),
  val pendingNotesByPosition: Map<Int, String> = emptyMap(),
  val authoritativeNotesByPosition: Map<Int, String> = emptyMap(),
  val laserActive: Boolean = false,
  val laserX: Float = 0f,
  val laserY: Float = 0f,
) {
  val currentSlide: SlideModel?
    get() = if (currentPosition >= 1) slides[currentPosition] ?: SlideModel(position = currentPosition) else null

  val effectiveCurrentTitle: String
    get() = currentTitleOverride?.takeIf { it.isNotEmpty() } ?: currentSlide?.title.orEmpty()

  val effectiveCurrentNotes: String
    get() {
      if (currentPosition < 1) return ""
      authoritativeNotesByPosition[currentPosition]?.let { return it }
      if (slideCount > 0 && currentPosition > slideCount) return ""
      return pendingNotesByPosition[currentPosition] ?: currentSlide?.notes.orEmpty()
    }

  val currentSectionName: String
    get() {
      if (currentPosition < 1) return ""
      for (pos in currentPosition downTo 1) {
        val section = slides[pos]?.sectionName
        if (!section.isNullOrBlank()) return section
      }
      return ""
    }

  /**
   * Returns the first slide strictly after [currentPosition] whose [SlideModel.isHidden] is false,
   * or `null` when at the end of the show (all remaining slides hidden or none left).
   */
  val nextVisibleSlide: SlideModel?
    get() {
      if (currentPosition < 1 || slideCount <= currentPosition) return null
      for (pos in (currentPosition + 1)..slideCount) {
        val model = slides[pos] ?: SlideModel(position = pos)
        if (!model.isHidden) return model
      }
      return null
    }

  /**
   * Ordered list of all slides from 1..slideCount (or max known position if slideCount is 0).
   */
  val orderedSlides: List<SlideModel>
    get() {
      val maxPos = maxOf(slideCount, slides.keys.maxOrNull() ?: 0)
      if (maxPos <= 0) return emptyList()
      return (1..maxPos).map { pos ->
        val base = slides[pos] ?: SlideModel(position = pos)
        val notes =
          authoritativeNotesByPosition[pos]
            ?: if (slideCount == 0 || pos <= slideCount) pendingNotesByPosition[pos] ?: base.notes else ""
        base.copy(notes = notes)
      }
    }
}

data class SessionSnapshot(
  val phase: ConnectionPhase = ConnectionPhase.Disconnected,
  val decks: List<DeckSummary> = emptyList(),
  val openPresentation: PresentationState? = null,
)
