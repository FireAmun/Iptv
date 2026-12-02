package com.fireamun.iptv.prototype

import android.content.Context
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Where hidden category labels are kept, per playlist. */
interface HiddenCategoryStore {
    fun load(sourceId: String): CategoryLocks
    fun save(sourceId: String, value: CategoryLocks)
    fun clear(sourceId: String?)
}

/**
 * Categories a person chose not to see, per playlist and per tab. Unlike parental locks they need no PIN and are not a
 * restriction: they only tidy the lists, and Settings shows them so they can be brought back.
 */
class HiddenCategories(private val store: HiddenCategoryStore) {
    private val mutableRevision = MutableStateFlow(0L)
    /** Changes whenever what is hidden may have changed, so browsing can refresh. */
    val revision: StateFlow<Long> = mutableRevision

    fun labels(sourceId: String?): CategoryLocks = sourceId?.let(store::load) ?: CategoryLocks()

    fun set(sourceId: String, kind: ContentKind, label: String, hidden: Boolean) {
        val current = store.load(sourceId)
        if (hidden && current.labels(kind).size >= MAX_PER_KIND) return
        store.save(sourceId, current.with(kind, label, hidden))
        mutableRevision.value++
    }

    fun sourceRemoved(sourceId: String) { store.clear(sourceId); mutableRevision.value++ }
    fun clear() { store.clear(null); mutableRevision.value++ }

    companion object {
        /** Kept small so these and parental locks together stay well under SQLite's bound-argument limit. */
        const val MAX_PER_KIND = 200

        /**
         * Parental locks always apply; hidden labels fill the space left under [ParentalControls.MAX_LOCKS_PER_KIND], so
         * a query never grows past what the store already allows.
         */
        fun merge(parental: CategoryLocks, hidden: CategoryLocks): CategoryLocks {
            var merged = parental
            for (kind in CategoryLocks.TAB_KINDS) {
                val room = ParentalControls.MAX_LOCKS_PER_KIND - merged.labels(kind).size
                hidden.labels(kind).filter { it !in merged.labels(kind) }.sorted().take(room.coerceAtLeast(0)).forEach { merged = merged.with(kind, it, true) }
            }
            return merged
        }
    }
}

/** Group labels only; no address or credential enters these preferences. */
internal class PreferencesHiddenCategoryStore(context: Context) : HiddenCategoryStore {
    private val prefs = context.applicationContext.getSharedPreferences("hidden_categories", Context.MODE_PRIVATE)

    override fun load(sourceId: String): CategoryLocks = runCatching {
        val json = JSONObject(prefs.getString(sourceId, null) ?: return CategoryLocks())
        CategoryLocks(CategoryLocks.TAB_KINDS.associateWith { kind ->
            json.optJSONArray(kind.name)?.let { array -> (0 until array.length()).map(array::getString).toSet() }.orEmpty()
        }.filterValues { it.isNotEmpty() })
    }.getOrDefault(CategoryLocks())

    override fun save(sourceId: String, value: CategoryLocks) {
        if (value.isEmpty) { prefs.edit().remove(sourceId).commit(); return }
        val json = JSONObject()
        value.byKind.forEach { (kind, labels) -> json.put(kind.name, JSONArray(labels.sorted())) }
        prefs.edit().putString(sourceId, json.toString()).commit()
    }

    override fun clear(sourceId: String?) {
        prefs.edit().apply { if (sourceId != null) remove(sourceId) else clear() }.commit()
    }
}
