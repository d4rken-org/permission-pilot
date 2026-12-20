package eu.darken.myperm.common.upgrade.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.myperm.common.datastore.createValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(
    name = "settings_foss",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "settings_foss"))
    },
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Singleton
class FossCache internal constructor(
    // Test seam: the store is handed in so a test can supply its own DataStore instead of the
    // Context-bound production delegate.
    private val dataStore: DataStore<Preferences>,
    json: Json,
) {

    @Inject constructor(
        @ApplicationContext context: Context,
        json: Json,
    ) : this(context.dataStore, json)

    val upgrade = dataStore.createValue<FossUpgrade?>(
        keyName = UPGRADE_KEY,
        json = json,
        defaultValue = null,
    )

    data class UpgradeRecord(
        val isStored: Boolean,
        val upgrade: FossUpgrade?,
    )

    /**
     * The unlock record from one store read: whether one is stored at all, and what it decodes to
     * (null for a record that no longer decodes). Read failures propagate, like `strictFlow`.
     */
    val upgradeRecord: Flow<UpgradeRecord> = dataStore.data
        .map { prefs -> UpgradeRecord(isStored = prefs.asMap().containsKey(upgrade.key), upgrade = upgrade.read(prefs)) }
        .distinctUntilChanged()

    /** Whether an unlock record is stored at all, even one that no longer decodes. */
    suspend fun hasUpgradeRecord(): Boolean = dataStore.data.first().asMap().containsKey(upgrade.key)

    private companion object {
        const val UPGRADE_KEY = "foss.upgrade"
    }
}
