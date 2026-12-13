package org.sm0ke.mbftools

import android.content.Context

object AppPrefs {
    private const val PREFS_NAME = "mbf_prefs"
    private const val KEY_PAIRING_PORT = "pairing_port"
    private const val KEY_DEBUG_PORT = "debug_port"
    private const val KEY_GAME_ID = "game_id"
    private const val KEY_SETUP_COMPLETE = "setup_complete"
    private const val KEY_VERSION_CHANGE = "version_change"
    private const val KEY_GAME_BACKUP = "last_game_backup"
    private const val KEY_GAME_SETUP_PENDING = "game_setup_pending"
    private const val KEY_CURRENT_GUIDE_STEP = "current_guide_step"
    private const val KEY_RECOMMENDED_PACK_PROMPTED_VERSIONS = "recommended_pack_prompted_versions"

    private fun prefs(context: Context) =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getPairingPort(context: Context): String =
            prefs(context).getString(KEY_PAIRING_PORT, "") ?: ""

    fun setPairingPort(context: Context, value: String) {
        prefs(context).edit().putString(KEY_PAIRING_PORT, value).apply()
    }

    fun getDebugPort(context: Context): String = prefs(context).getString(KEY_DEBUG_PORT, "") ?: ""

    fun setDebugPort(context: Context, value: String) {
        prefs(context).edit().putString(KEY_DEBUG_PORT, value).apply()
    }

    fun getGameId(context: Context): String {
        return prefs(context).getString(KEY_GAME_ID, "com.beatgames.beatsaber")
                ?: "com.beatgames.beatsaber"
    }

    fun setGameId(context: Context, value: String) {
        prefs(context)
                .edit()
                .putString(KEY_GAME_ID, value.ifBlank { "com.beatgames.beatsaber" })
                .apply()
    }

    fun isSetupComplete(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_SETUP_COMPLETE, false)
    }

    fun requestedVersion(context: Context) = prefs(context).getString(KEY_VERSION_CHANGE,null)

    fun lastGameBackup(context: Context) = prefs(context).getString(KEY_GAME_BACKUP,null)

    fun setRequestedVersion(context: Context, version: String?) {
        prefs(context).edit().putString(KEY_VERSION_CHANGE,version).apply()
    }

    fun rememberBackup(context: Context, path: String) {
        check(prefs(context).edit().putString(KEY_GAME_BACKUP,path).commit()) { "Could not record the backup location." }
    }

    // Pairing completes the guide before the game installer has verified the install.
    fun isGameSetupPending(context: Context) = prefs(context).getBoolean(KEY_GAME_SETUP_PENDING, false)

    fun setGameSetupPending(context: Context, pending: Boolean) {
        prefs(context).edit().putBoolean(KEY_GAME_SETUP_PENDING, pending).apply()
    }

    fun setSetupComplete(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SETUP_COMPLETE, value).apply()
    }

    fun getCurrentGuideStep(context: Context): String =
            prefs(context).getString(KEY_CURRENT_GUIDE_STEP, "") ?: ""

    fun setCurrentGuideStep(context: Context, value: String) {
        prefs(context).edit().putString(KEY_CURRENT_GUIDE_STEP, value).apply()
    }

    fun clearCurrentGuideStep(context: Context) {
        prefs(context).edit().remove(KEY_CURRENT_GUIDE_STEP).apply()
    }

    fun hasPromptedRecommendedPack(context: Context, packFingerprint: String): Boolean {
        return prefs(context)
                .getStringSet(KEY_RECOMMENDED_PACK_PROMPTED_VERSIONS, emptySet())
                ?.contains(packFingerprint) == true
    }

    fun markRecommendedPackPrompted(context: Context, packFingerprint: String) {
        val current =
                prefs(context)
                        .getStringSet(KEY_RECOMMENDED_PACK_PROMPTED_VERSIONS, emptySet())
                        ?.toMutableSet()
                        ?: mutableSetOf()
        current.add(packFingerprint)
        prefs(context)
                .edit()
                .putStringSet(KEY_RECOMMENDED_PACK_PROMPTED_VERSIONS, current)
                .apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
