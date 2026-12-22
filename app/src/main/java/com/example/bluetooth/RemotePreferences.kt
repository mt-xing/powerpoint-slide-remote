package com.example.bluetooth

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

class RemotePreferences(context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  /**
   * Returns a single persistent random GUID for the laser pointer token, reused across launches.
   * The PC add-in can ignore a new token if an old one was never released.
   */
  fun getOrCreateLaserToken(): String {
    val existing = prefs.getString(KEY_LASER_TOKEN, null)
    if (!existing.isNullOrBlank()) return existing
    val created = UUID.randomUUID().toString()
    prefs.edit().putString(KEY_LASER_TOKEN, created).apply()
    return created
  }

  fun getLastDeviceAddress(): String? = prefs.getString(KEY_LAST_DEVICE_ADDRESS, null)

  fun setLastDeviceAddress(address: String) {
    prefs.edit().putString(KEY_LAST_DEVICE_ADDRESS, address).apply()
  }

  fun getNotesFontSizeSp(): Float = prefs.getFloat(KEY_NOTES_FONT_SP, DEFAULT_NOTES_FONT_SP)

  fun setNotesFontSizeSp(sizeSp: Float) {
    prefs.edit().putFloat(KEY_NOTES_FONT_SP, sizeSp.coerceIn(13f, 30f)).apply()
  }

  companion object {
    private const val PREFS_NAME = "slide_remote_prefs"
    private const val KEY_LASER_TOKEN = "laser_pointer_token"
    private const val KEY_LAST_DEVICE_ADDRESS = "last_device_address"
    private const val KEY_NOTES_FONT_SP = "notes_font_size_sp"
    const val DEFAULT_NOTES_FONT_SP = 17f
  }
}
