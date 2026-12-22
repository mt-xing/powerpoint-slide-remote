package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.bluetooth.RemotePreferences
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RemotePreferencesRobolectricTest {
  @Test
  fun `laser pointer token is generated once as valid UUID and reused across launches`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val firstPrefs = RemotePreferences(context)
    val token1 = firstPrefs.getOrCreateLaserToken()
    assertNotNull(UUID.fromString(token1))

    val secondPrefs = RemotePreferences(context)
    val token2 = secondPrefs.getOrCreateLaserToken()
    assertEquals(token1, token2)
  }

  @Test
  fun `last device address and notes font size persist and clamp`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = RemotePreferences(context)
    prefs.setLastDeviceAddress("AA:BB:CC:DD:EE:FF")
    assertEquals("AA:BB:CC:DD:EE:FF", prefs.getLastDeviceAddress())

    prefs.setNotesFontSizeSp(99f)
    assertEquals(30f, prefs.getNotesFontSizeSp(), 0.01f)

    prefs.setNotesFontSizeSp(5f)
    assertEquals(13f, prefs.getNotesFontSizeSp(), 0.01f)
  }
}
