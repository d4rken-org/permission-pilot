package eu.darken.myperm.main.ui

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import android.content.Intent
import eu.darken.myperm.common.coroutine.DispatcherProvider
import eu.darken.myperm.common.debug.logging.log
import eu.darken.myperm.common.flow.SingleEventFlow
import eu.darken.myperm.common.navigation.Nav
import eu.darken.myperm.common.navigation.NavigationDestination
import eu.darken.myperm.common.room.dao.PermissionChangeDao
import eu.darken.myperm.common.theming.ThemeState
import eu.darken.myperm.common.uix.ViewModel2
import eu.darken.myperm.common.upgrade.UpgradeRepo
import eu.darken.myperm.common.upgrade.hasProAccess
import eu.darken.myperm.settings.core.AppTheme
import eu.darken.myperm.settings.core.GeneralSettings
import eu.darken.myperm.watcher.core.WatcherNotifications
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import javax.inject.Inject

@HiltViewModel
class MainActivityVM @Inject constructor(
    dispatcherProvider: DispatcherProvider,
    @Suppress("UNUSED_PARAMETER") handle: SavedStateHandle,
    private val upgradeRepo: UpgradeRepo,
    private val generalSettings: GeneralSettings,
    appTheme: AppTheme,
    changeDao: PermissionChangeDao,
) : ViewModel2(dispatcherProvider = dispatcherProvider) {

    private val _readyState = MutableStateFlow(false)
    val readyState: StateFlow<Boolean> = _readyState

    val themeState: StateFlow<ThemeState> = appTheme.state

    val isOnboardingFinished: Boolean
        get() = generalSettings.isOnboardingFinished.valueBlocking

    val unseenWatcherCount: StateFlow<Int> = combine(
        generalSettings.isWatcherEnabled.flow,
        changeDao.getUnseenCount(),
    ) { isEnabled, count ->
        if (isEnabled) count else 0
    }.stateIn(vmScope, SharingStarted.WhileSubscribed(5000), 0)

    val deepLinkNav = SingleEventFlow<NavigationDestination>()

    init {
        // Readiness = the first entitlement emission, but bounded: the repos seed through cache
        // reads (and GPlay only publishes once billing answers), so slow or failing storage must
        // not keep the splash screen up. Whichever comes first wins.
        merge(
            upgradeRepo.upgradeInfo.take(1).map { },
            flow {
                delay(READY_FALLBACK_MS)
                emit(Unit)
            },
        )
            .take(1)
            .onEach { _readyState.value = true }
            .launchInViewModel()
    }

    fun increaseLaunchCount() = launch {
        generalSettings.launchCount.update {
            log(TAG) { "LaunchCount was $it" }
            it + 1
        }
    }

    fun handleIntent(intent: Intent?) {
        val reportId = intent?.getLongExtra(WatcherNotifications.EXTRA_REPORT_ID, -1L) ?: -1L
        if (reportId > 0) {
            log(TAG) { "Deep-link to watcher report: $reportId" }
            launch {
                deepLinkNav.emit(Nav.Tab.Watcher)
                // Report details are Pro: a notification from before Pro ended must not open one.
                if (upgradeRepo.hasProAccess()) {
                    deepLinkNav.emit(Nav.Watcher.ReportDetail(reportId))
                } else {
                    deepLinkNav.emit(Nav.Main.Upgrade())
                }
            }
        }
    }

    companion object {
        internal const val READY_FALLBACK_MS = 2_000L
    }
}
