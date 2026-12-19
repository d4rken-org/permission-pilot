package eu.darken.myperm.common.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import eu.darken.myperm.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.myperm.common.debug.logging.log
import eu.darken.myperm.common.debug.logging.logTag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.io.IOException

private val TAG = logTag("DataStore", "Value")

class DataStoreValue<T>(
    private val dataStore: DataStore<Preferences>,
    val key: Preferences.Key<*>,
    private val reader: (rawValue: Any?) -> T,
    private val writer: (T) -> Any?,
) {

    val flow: Flow<T> = dataStore.data
        .catch { e ->
            if (e is IOException) {
                log(TAG, VERBOSE) { "IOException reading DataStore key=${key.name}, emitting defaults" }
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw e
            }
        }
        .map { prefs -> reader(prefs[key]) }
        .distinctUntilChanged()

    /**
     * Like [flow], but read failures are NOT swallowed: an IOException from the store propagates to
     * the collector instead of presenting as "no record stored".
     *
     * For values whose consumers represent a read failure explicitly — the entitlement cache, where
     * a swallowed failure would silently revoke a supporter's Pro status through the success path.
     * The fail-soft default of [flow] suits preference-style values (a failed read of "show hints"
     * is fine as the default), so every existing consumer keeps it.
     *
     * Decode fallback still applies: it lives inside [reader], so a record that fails to
     * deserialize remains by-design absent rather than an error here.
     */
    val strictFlow: Flow<T> = dataStore.data
        .map { prefs -> read(prefs) }
        .distinctUntilChanged()

    /** Decodes this value from an already-read [prefs] snapshot. */
    fun read(prefs: Preferences): T = reader(prefs[key])

    suspend fun value(): T = flow.first()

    suspend fun value(newValue: T) {
        update { newValue }
    }

    data class Updated<T>(
        val old: T,
        val new: T,
    )

    @Suppress("UNCHECKED_CAST")
    suspend fun update(transform: (T) -> T): Updated<T> {
        val values = arrayOfNulls<Any?>(2)

        dataStore.edit { prefs ->
            val current = reader(prefs[key]).also { values[0] = it }
            val newValue = transform(current).also { values[1] = it }
            val raw = writer(newValue)
            if (raw != null) {
                prefs[key as Preferences.Key<Any>] = raw
            } else {
                prefs.remove(key)
            }
        }

        return Updated(old = values[0] as T, new = values[1] as T)
    }

    var valueBlocking: T
        get() = runBlocking { value() }
        set(newValue) = runBlocking { value(newValue) }
}

inline fun <reified T> basicKey(keyName: String, defaultValue: T): Preferences.Key<*> = when {
    defaultValue is Boolean -> booleanPreferencesKey(keyName)
    defaultValue is Int -> intPreferencesKey(keyName)
    defaultValue is Long -> longPreferencesKey(keyName)
    defaultValue is Float -> floatPreferencesKey(keyName)
    defaultValue is String -> stringPreferencesKey(keyName)
    // Handle nullable types by checking the reified type parameter
    T::class == String::class -> stringPreferencesKey(keyName)
    T::class == Boolean::class -> booleanPreferencesKey(keyName)
    T::class == Int::class -> intPreferencesKey(keyName)
    T::class == Long::class -> longPreferencesKey(keyName)
    T::class == Float::class -> floatPreferencesKey(keyName)
    else -> throw NotImplementedError("No basic key for type ${T::class}")
}

inline fun <reified T> basicReader(defaultValue: T): (rawValue: Any?) -> T = { rawValue ->
    (rawValue ?: defaultValue) as T
}

inline fun <reified T> basicWriter(): (T) -> Any? = { value ->
    when (value) {
        is Boolean -> value
        is String -> value
        is Int -> value
        is Long -> value
        is Float -> value
        null -> null
        else -> throw NotImplementedError("No basic writer for type ${value!!::class}")
    }
}

inline fun <reified T> DataStore<Preferences>.createValue(
    keyName: String,
    defaultValue: T,
): DataStoreValue<T> = DataStoreValue(
    dataStore = this,
    key = basicKey(keyName, defaultValue),
    reader = basicReader(defaultValue),
    writer = basicWriter(),
)

fun <T> DataStore<Preferences>.createValue(
    key: Preferences.Key<*>,
    reader: (rawValue: Any?) -> T,
    writer: (T) -> Any?,
): DataStoreValue<T> = DataStoreValue(
    dataStore = this,
    key = key,
    reader = reader,
    writer = writer,
)
