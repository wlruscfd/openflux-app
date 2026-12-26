package org.openflux.app.vpn

import android.content.Context

data class DesiredConnection(
    val profileId: String,
    val mode: SessionMode,
)

class ConnectionPersistence(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun desired(): DesiredConnection? {
        val profileId = prefs.getString(KEY_PROFILE_ID, null)?.takeIf { it.isNotBlank() } ?: return null
        val mode = runCatching { SessionMode.valueOf(prefs.getString(KEY_MODE, null).orEmpty()) }.getOrNull() ?: return null
        return DesiredConnection(profileId, mode)
    }

    fun saveDesired(profileId: String, mode: SessionMode): Boolean =
        prefs.edit()
            .putString(KEY_PROFILE_ID, profileId)
            .putString(KEY_MODE, mode.name)
            .commit()

    fun clearDesired(): Boolean =
        prefs.edit()
            .remove(KEY_PROFILE_ID)
            .remove(KEY_MODE)
            .commit()

    companion object {
        private const val PREFS_NAME = "openflux_connection_state"
        private const val KEY_PROFILE_ID = "desired_profile_id"
        private const val KEY_MODE = "desired_mode"
    }
}
