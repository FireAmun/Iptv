package com.fireamun.iptv.prototype

import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AppLocalesMetadataHolderService
import androidx.core.os.LocaleListCompat
import java.io.File

internal fun AppCompatActivity.toggleAppLanguage() {
    val nextLanguage = if (resources.configuration.locales[0].language == "ar") "en" else "ar"
    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(nextLanguage))
}

/**
 * Keeps the language Android already holds for this app on the first screen after install (Android 13+).
 *
 * AppCompat hands a language it saved itself on Android 12 or older over to Android once, when the first screen opens,
 * and marks that done by enabling [AppLocalesMetadataHolderService]. It asks for the current language on a background
 * thread before that screen has registered, gets nothing back, and copies its own record (usually empty) over Android's.
 * A language picked in the system's app settings before the app was first opened would be lost.
 *
 * Called before any screen opens. When Android already has a language, or AppCompat saved none, there is nothing to
 * hand over, so the hand-over is marked done here and never runs. Only a record left from Android 12 or older is
 * handed over by AppCompat, and then Android has no language of its own to lose.
 */
internal object FirstLaunchLanguage {
    /** AppCompat's own record of a language chosen on Android 12 or older, in the app's files folder. */
    internal const val RECORD = "androidx.appcompat.app.AppCompatDelegate.application_locales_record_file"

    fun keep(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        val handover = ComponentName(context, AppLocalesMetadataHolderService::class.java)
        val packages = context.packageManager
        if (packages.getComponentEnabledSetting(handover) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return
        val androidHasLanguage = !context.getSystemService(LocaleManager::class.java).applicationLocales.isEmpty
        if (androidHasLanguage || !File(context.filesDir, RECORD).exists()) {
            packages.setComponentEnabledSetting(handover, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
