package org.sm0ke.mbftools

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.Button
import android.widget.Toast

internal fun Context.requireDefaultGame() {
    check(AppPrefs.getGameId(this) == GAME) { "Use Advanced for a custom package." }
}

internal fun Context.gameLaunchIntent(): Intent? {
    if (AppPrefs.getGameId(this) != GAME) return null
    if (!AppPrefs.isSetupComplete(this) || AppPrefs.isGameSetupPending(this)) return null
    return packageManager.getLaunchIntentForPackage(GAME)
}

internal fun Context.openGameIfReady(): Boolean {
    val target = gameLaunchIntent() ?: return false
    return runCatching { startActivity(target) }.isSuccess
}

internal fun Activity.studioNav(active: Int = 0, setup: Boolean = false) {
    fun nav(id: Int, destination: () -> Intent) {
        findViewById<Button>(id).apply {
            if (id == active) setTextColor(Color.parseColor("#80F0D2"))
            setOnClickListener {
                if (id != active) startActivity(destination())
            }
        }
    }
    nav(R.id.chatHome) { Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP) }
    nav(R.id.chatGame) { QuestActivity.game(this) }
    nav(R.id.chatDiagnostics) { QuestActivity.support(this).putExtra("duringSetup",setup) }
    nav(R.id.chatAdvanced) { QuestActivity.advanced(this) }
    findViewById<Button>(R.id.chatLaunch).setOnClickListener {
        if (!openGameIfReady()) Toast.makeText(this,R.string.game_launch_unavailable,Toast.LENGTH_SHORT).show()
    }
    studioAvailability(setup)
}

internal fun Activity.studioAvailability(setup: Boolean = false, busy: Boolean = false) {
    val ready = !setup && AppPrefs.isSetupComplete(this)
    for (id in listOf(R.id.chatHome,R.id.chatGame,R.id.chatDiagnostics,R.id.chatAdvanced,R.id.chatLaunch)) {
        findViewById<Button>(id).apply {
            isEnabled = !busy && (id == R.id.chatDiagnostics || (ready && (id != R.id.chatLaunch || gameLaunchIntent()!=null)))
            alpha = if (isEnabled) 1f else 0.43f
        }
    }
}
