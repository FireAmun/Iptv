package com.fireamun.iptv.prototype

import android.app.LocaleManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppLocalesMetadataHolderService
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import java.io.File

/** A language Android already holds for the app is never replaced by AppCompat's empty first-launch hand-over. */
@RunWith(AndroidJUnit4::class)
class FirstLaunchLanguageTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val handover get() = ComponentName(context, AppLocalesMetadataHolderService::class.java)
    private val record get() = File(context.filesDir, FirstLaunchLanguage.RECORD)
    private val state get() = context.packageManager.getComponentEnabledSetting(handover)

    /** Android 13+ only: on older Android the record is AppCompat's live language store and this test never touches it. */
    @get:Rule(order = 2) val restoreHandover = object : ExternalResource() {
        private var original = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        private var savedRecord: ByteArray? = null
        override fun before() {
            if (Build.VERSION.SDK_INT < 33) return
            original = state
            savedRecord = record.takeIf { it.exists() }?.readBytes()
        }
        override fun after() {
            if (Build.VERSION.SDK_INT < 33) return
            savedRecord?.let { record.writeBytes(it) } ?: record.delete()
            context.packageManager.setComponentEnabledSetting(handover, original, PackageManager.DONT_KILL_APP)
        }
    }

    @Test fun firstLaunchKeepsTheLanguageAndOnlyLeavesAnOldRecordToAppCompat() {
        if (Build.VERSION.SDK_INT < 33) {
            val before = state
            FirstLaunchLanguage.keep(context)
            assertEquals("Android 12 and older keep AppCompat's own record untouched", before, state)
            return
        }

        // Picked in the system's app settings before the first launch: kept, and the hand-over is marked done.
        freshInstall(LocaleList.forLanguageTags("ar"))
        FirstLaunchLanguage.keep(context)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state)
        assertEquals("ar", appLocales().toLanguageTags())

        // Nothing chosen anywhere: nothing to hand over.
        freshInstall(LocaleList.getEmptyLocaleList())
        FirstLaunchLanguage.keep(context)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state)
        assertEquals("", appLocales().toLanguageTags())

        // A language saved on Android 12 or older and nothing in Android: AppCompat still hands it over.
        freshInstall(LocaleList.getEmptyLocaleList())
        record.writeText("""<?xml version='1.0' encoding='utf-8' standalone='yes' ?><locales application_locales="ar" />""")
        FirstLaunchLanguage.keep(context)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state)
    }

    private fun freshInstall(languages: LocaleList) {
        context.packageManager.setComponentEnabledSetting(handover, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        instrumentation.runOnMainSync { context.getSystemService(LocaleManager::class.java).applicationLocales = languages }
        record.delete()
    }

    private fun appLocales() = context.getSystemService(LocaleManager::class.java).applicationLocales
}
