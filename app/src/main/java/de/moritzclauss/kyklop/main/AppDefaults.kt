// Simple settings based on Jetpack DataStore, the Android counterpart of UserDefaults.
// Android only: iOS has no equivalent file because UserDefaults is part of the system there.

package de.moritzclauss.kyklop.main

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** DataStore file holding all app settings. */
private val Context.defaultsDataStore: DataStore<Preferences> by preferencesDataStore(name = "defaults")

/**
 * Keeps all settings in memory after the first load so they can be read synchronously, as in iOS. Writes take
 * effect in memory immediately and are passed on to DataStore in call order. The storage is Compose snapshot
 * state: UI that reads a value is redrawn on every change, like with `@AppStorage`.
 *
 * The key names match those of the iOS app exactly (see [RobotDefaultsKey]).
 */
class AppDefaults internal constructor(
    private val dataStore: DataStore<Preferences>?,
    private val scope: CoroutineScope?,
) {
    /** In-memory copy of all stored values. */
    private val values = mutableStateMapOf<Preferences.Key<*>, Any>()

    constructor(context: Context, scope: CoroutineScope) : this(context.defaultsDataStore, scope)

    /** Loads the stored state. Must be called once before the first access. */
    suspend fun load() {
        values.clear()
        dataStore?.data?.first()?.asMap()?.let(values::putAll)
    }

    /** Typed getters; `null` if the key is missing or has a different type. */
    fun string(key: String): String? = values[stringPreferencesKey(key)] as? String
    fun bool(key: String, default: Boolean = false): Boolean = values[booleanPreferencesKey(key)] as? Boolean ?: default
    fun int(key: String): Int? = values[intPreferencesKey(key)] as? Int
    fun long(key: String): Long? = values[longPreferencesKey(key)] as? Long

    @Suppress("UNCHECKED_CAST")
    fun stringSet(key: String): Set<String>? = values[stringSetPreferencesKey(key)] as? Set<String>

    /** Equivalent of `UserDefaults.object(forKey:) != nil`. */
    fun contains(key: String): Boolean = values.keys.any { it.name == key }

    /** Typed setters; `null` removes the key. */
    fun setString(key: String, value: String?) = write(stringPreferencesKey(key), value)
    fun setBool(key: String, value: Boolean) = write(booleanPreferencesKey(key), value)
    fun setInt(key: String, value: Int?) = write(intPreferencesKey(key), value)
    fun setLong(key: String, value: Long?) = write(longPreferencesKey(key), value)
    fun setStringSet(key: String, value: Set<String>?) = write(stringSetPreferencesKey(key), value)

    /** Removes a key regardless of its type. */
    fun remove(key: String) {
        val matching = values.keys.filter { it.name == key }
        if (matching.isEmpty()) return
        matching.forEach { values.remove(it) }
        persist { preferences -> matching.forEach { preferences.remove(it) } }
    }

    /** Updates the in-memory value and persists the change. */
    private fun <T> write(key: Preferences.Key<T>, value: T?) {
        if (value == null) values.remove(key) else values[key] = value
        persist { preferences -> if (value == null) preferences.remove(key) else preferences[key] = value }
    }

    /** Writes a change to DataStore without waiting for it; skipped for in-memory instances. */
    private fun persist(change: (MutablePreferences) -> Unit) {
        val dataStore = dataStore ?: return
        // UNDISPATCHED enqueues the change immediately, which preserves the call order.
        scope?.launch(start = CoroutineStart.UNDISPATCHED) { dataStore.edit(change) }
    }

    companion object {
        /** Memory only, without persistence; for tests and previews. */
        fun inMemory() = AppDefaults(null, null)
    }
}
