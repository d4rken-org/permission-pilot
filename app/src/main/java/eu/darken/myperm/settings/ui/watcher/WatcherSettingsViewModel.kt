package eu.darken.myperm.settings.ui.watcher

import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.myperm.common.coroutine.DispatcherProvider
import eu.darken.myperm.common.debug.logging.log
import eu.darken.myperm.common.debug.logging.logTag
import eu.darken.myperm.common.flow.SingleEventFlow
import eu.darken.myperm.common.navigation.Nav
import eu.darken.myperm.common.room.dao.PermissionChangeDao
import eu.darken.myperm.common.uix.ViewModel4
import eu.darken.myperm.common.upgrade.UpgradeRepo
import eu.darken.myperm.common.upgrade.hasProAccess
import eu.darken.myperm.settings.core.effectiveNotifyOnlyOnGained
import eu.darken.myperm.settings.core.effectiveWatcherNotifications
import eu.darken.myperm.settings.core.effectiveWatcherScope
import eu.darken.myperm.settings.core.GeneralSettings
import eu.darken.myperm.watcher.core.WatcherNotificationCapability
import eu.darken.myperm.watcher.core.WatcherScope
import eu.darken.myperm.watcher.core.WatcherWorkScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class WatcherSettingsViewModel @Inject constructor(
    dispatcherProvider: DispatcherProvider,
    private val generalSettings: GeneralSettings,
    private val changeDao: PermissionChangeDao,
    private val watcherWorkScheduler: WatcherWorkScheduler,
    private val upgradeRepo: UpgradeRepo,
    private val notificationCapability: WatcherNotificationCapability,
) : ViewModel4(dispatcherProvider) {

    private val isPro: Flow<Boolean> = upgradeRepo.upgradeInfo.map { it.isPro }.distinctUntilChanged()

    val isUpgradeLocked: StateFlow<Boolean> = isPro
        .map { !it }
        .stateIn(vmScope, SharingStarted.Eagerly, true)

    val events = SingleEventFlow<Event>()

    sealed interface Event {
        /**
         * Emitted only after the entitlement gate authorized the premium notification feature AND
         * the enabled-preference write landed — the screen must not launch the OS permission dialog
         * before that.
         */
        data object RequestNotificationPermission : Event
    }

    val isWatcherEnabled: Flow<Boolean> = generalSettings.isWatcherEnabled.flow

    // Locked rows show what the watcher actually does, not the stored choice.
    val watcherScope: Flow<WatcherScope> = combine(generalSettings.watcherScope.flow, isPro) { stored, pro ->
        effectiveWatcherScope(stored, pro)
    }
    val isNotificationsEnabled: Flow<Boolean> =
        combine(generalSettings.isWatcherNotificationsEnabled.flow, isPro) { stored, pro ->
            effectiveWatcherNotifications(stored, pro)
        }
    val isNotifyOnlyOnGained: Flow<Boolean> =
        combine(generalSettings.isWatcherNotifyOnlyOnGained.flow, isPro) { stored, pro ->
            effectiveNotifyOnlyOnGained(stored, pro)
        }
    val retentionDays: Flow<Int> = generalSettings.watcherRetentionDays.flow
    val pollingIntervalHours: Flow<Int> = generalSettings.watcherPollingIntervalHours.flow
    val isBatteryHintDismissed: Flow<Boolean> = generalSettings.isWatcherBatteryHintDismissed.flow
    val reportCount: Flow<Int> = changeDao.getTotalCount()

    fun setWatcherEnabled(enabled: Boolean) = launch {
        log(TAG) { "Setting watcher enabled: $enabled" }
        generalSettings.isWatcherEnabled.value(enabled)
        watcherWorkScheduler.ensureScheduled()
    }

    fun onUpgrade() {
        navTo(Nav.Main.Upgrade())
    }

    fun setWatcherScope(scope: WatcherScope) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.watcherScope.value(scope)
    }

    fun setNotificationsEnabled(enabled: Boolean) = launch {
        // Without Pro the stored choice stays as it is, in both directions.
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.isWatcherNotificationsEnabled.value(enabled)
        // Only once the gated write has landed do we let the screen ask the OS for the permission;
        // launching it off the tap would race ahead of the entitlement check.
        // `isRuntimePermissionDenied()` is false below Android 13, so no event is emitted there.
        if (enabled && notificationCapability.isRuntimePermissionDenied()) {
            events.emit(Event.RequestNotificationPermission)
        }
    }

    fun setNotifyOnlyOnGained(enabled: Boolean) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.isWatcherNotifyOnlyOnGained.value(enabled)
    }

    fun setRetentionDays(days: Int) = launch {
        log(TAG) { "Setting retention to $days days" }
        generalSettings.watcherRetentionDays.value(days)
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
        changeDao.deleteOlderThan(cutoff)
    }

    fun setPollingIntervalHours(hours: Int) = launch {
        log(TAG) { "Setting polling interval to $hours hours" }
        generalSettings.watcherPollingIntervalHours.value(hours)
        watcherWorkScheduler.reschedule(hours)
    }

    fun setBatteryHintDismissed(dismissed: Boolean) = launch {
        generalSettings.isWatcherBatteryHintDismissed.value(dismissed)
    }

    fun clearAllReports() = launch {
        log(TAG) { "Clearing all reports" }
        changeDao.deleteAll()
    }

    companion object {
        private val TAG = logTag("Settings", "Watcher", "VM")
    }
}
