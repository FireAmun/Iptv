package com.fireamun.iptv.prototype

import android.app.Activity
import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import com.posthog.android.PostHogAndroid
import kotlinx.coroutines.flow.asSharedFlow

class IptvApplication : Application() {
    val libraryStore by lazy { com.fireamun.iptv.core.storage.RoomLibraryStore.open(this) }
    private val progressScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    val progressRecorder by lazy { PlaybackProgressRecorder(progressScope, libraryStore) }
    val artworkLoader by lazy { protectedImageLoader(this, libraryStore) }
    /** Process-wide so the unlock survives Activity recreation but never process death. */
    val parentalControls by lazy { ParentalControls(PreferencesParentalStore(this)) }
    /** Process-wide so every screen and the browse lists see the same hidden categories. */
    val hiddenCategories by lazy { HiddenCategories(PreferencesHiddenCategoryStore(this)) }
    private val guideScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    /** Process-wide so a guide download survives Activity recreation. */
    val guideRefresher by lazy { GuideRefresher(libraryStore, guideScope, { GuideRefresher.unmetered(this) }) }
    private val remoteScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val syncApplied = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 8, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** Emits after the paired phone or TV changed a watch position here, with true when a favourite changed too. */
    val syncUpdates = syncApplied.asSharedFlow()
    /** Favourites and Continue Watching shared with the paired phone or TV while connected. */
    val remoteSync by lazy { RemoteLibrarySync(libraryStore, { parentalControls.locks(it) }, remoteScope, { syncApplied.tryEmit(it) }) }
    /** TV side of the phone remote; listens only while a TV screen is in front. */
    val remoteHost by lazy { RemoteHost(this, remoteScope, sync = remoteSync) }
    /** Phone side of the phone remote. */
    val remoteController by lazy { RemoteController(this, remoteScope, sync = remoteSync) }
    override fun onCreate() {
        super.onCreate()
        FirstLaunchLanguage.keep(this)
        initializePostHog()
        Appearance.apply(this)
        // A paired phone stays connected for sync while any screen of the app is in front, not only the remote screen.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) { if (started++ == 0) remoteController.appInFront(true) }
            override fun onActivityStopped(activity: Activity) { if (--started == 0) remoteController.appInFront(false) }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun initializePostHog() {
        // Monitoring is optional; configuration or SDK failure must not block playback.
        runCatching {
            postHogConfiguration(BuildConfig.POSTHOG_API_KEY, BuildConfig.POSTHOG_HOST)?.let {
                // Nothing is captured before the Terms are accepted or after the user turns statistics off.
                it.optOut = !LegalConsent.analyticsAllowed(this)
                PostHogAndroid.setup(this, it)
                LegalConsent.applyAnalytics(this)
            }
        }
    }

}

/** Appearance is a nonsecret setting; sources never enter these preferences. */
internal object Appearance {
    fun isDark(context: Context): Boolean = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("dark", true)
    fun toggle(context: Context) {
        setDark(context, !isDark(context))
    }
    fun setDark(context: Context, dark: Boolean) {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putBoolean("dark", dark).apply()
        apply(context)
    }
    fun apply(context: Context) {
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(UiModeManager::class.java).setApplicationNightMode(if (isDark(context)) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        else AppCompatDelegate.setDefaultNightMode(if (isDark(context)) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
    }
}
