package com.fireamun.iptv.core.designsystem

import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Display choices kept in this app's private settings; nothing here leaves the device. */
class DisplayPreferences private constructor(context: Context) {
    private val stored = context.getSharedPreferences("display_choices", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val choices: StateFlow<DisplayChoices> = mutable

    private fun read() = DisplayChoices(
        enumOr(stored.getString(TEXT_SIZE, null), TextSize.NORMAL),
        enumOr(stored.getString(ACCENT, null), AccentColour.SAFFRON),
        // Before Home existed, Live TV was saved along with any other choice, so it does not mean somebody picked it.
        enumOr(stored.getString(START_PAGE, null) ?: stored.getString(START_PAGE_BEFORE_HOME, null)?.takeIf { it != StartPage.LIVE.name }, StartPage.HOME),
        enumOr(stored.getString(LIVE_LAYOUT, null), LiveLayout.LIST),
        stored.getBoolean(LIVE_LOGOS, true),
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

    fun update(change: (DisplayChoices) -> DisplayChoices) = synchronized(this) {
        val next = change(mutable.value)
        // Written at once: a text size change recreates the screen, which reads the size while attaching.
        stored.edit().putString(TEXT_SIZE, next.textSize.name).putString(ACCENT, next.accent.name)
            .putString(START_PAGE, next.startPage.name).putString(LIVE_LAYOUT, next.liveLayout.name)
            .putBoolean(LIVE_LOGOS, next.liveLogos).commit()
        mutable.value = next
    }

    /** Back to the defaults; used by tests. */
    fun reset() = update { DisplayChoices() }

    companion object {
        private const val TEXT_SIZE = "text_size"
        private const val ACCENT = "accent"
        private const val START_PAGE = "opens_on"
        private const val START_PAGE_BEFORE_HOME = "start_page"
        private const val LIVE_LAYOUT = "live_layout"
        private const val LIVE_LOGOS = "live_logos"
        @Volatile private var instance: DisplayPreferences? = null
        fun get(context: Context): DisplayPreferences = instance ?: synchronized(this) {
            instance ?: DisplayPreferences(context.applicationContext).also { instance = it }
        }

        /**
         * [base] with the chosen text size applied to its font scale, for an activity's attachBaseContext. Dialogs and
         * the video player read sizes from the activity's configuration, so the size reaches every screen.
         */
        fun withTextSize(base: Context): Context {
            val scale = get(base.applicationContext ?: base).choices.value.textSize.scale
            if (scale == 1f) return base
            // Only the font scale is overridden: a full copy would pin the old orientation and screen size when the
            // phone screen handles a rotation itself.
            val config = Configuration().apply { fontScale = base.resources.configuration.fontScale * scale }
            return base.createConfigurationContext(config)
        }
    }
}
