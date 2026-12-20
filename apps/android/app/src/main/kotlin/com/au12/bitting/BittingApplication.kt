package com.au12.bitting

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.au12.bitting.data.DebugLog
import com.au12.bitting.data.Prefs

class BittingApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        DebugLog.init(this, prefs.bool(Keys.DEBUG_LOG, false))
        AppLock.locked = prefs.bool(Keys.LOCK, true)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = AppLock.wentToBackground()
            override fun onStart(owner: LifecycleOwner) = AppLock.cameBack(prefs.bool(Keys.LOCK, true))
        })
        DebugLog.log("app started, ${BuildConfig.VERSION_NAME}")
    }
}

/** Locks Bitting when it starts and when it comes back after more than three minutes away. */
object AppLock {
    var locked by mutableStateOf(false)
    private var backgroundAt = 0L
    private const val GRACE_MS = 3 * 60_000L

    fun wentToBackground() { backgroundAt = SystemClock.elapsedRealtime() }

    fun cameBack(enabled: Boolean) {
        if (enabled && backgroundAt != 0L && SystemClock.elapsedRealtime() - backgroundAt > GRACE_MS) locked = true
        backgroundAt = 0L
    }
}

/** SharedPreferences keys, in one place. */
object Keys {
    const val LOCK = "lock"
    const val SECURE = "secureScreens"
    const val DEBUG_LOG = "debugLog"
    const val REPO = "repo"
    const val INCLUDE_ANDROID = "includeAndroid"
    const val INCLUDE_ASC = "includeAsc"
    const val INCLUDE_DEVID = "includeDevId"
    const val KEYSTORE_FOLDER = "keystoreFolder"
    const val APPLE_FOLDER = "appleFolder"
    const val ORGANIZATION = "organization"
    const val SAVE_NOTES = "saveNotes"
    const val TEAM_ID = "teamId"
    const val KEY_ID = "keyId"
    const val ISSUER_ID = "issuerId"
    const val NEW_REPO_PRIVATE = "newRepoPrivate"
    const val ACCOUNT = "account"
}
