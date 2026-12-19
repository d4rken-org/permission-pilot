package eu.darken.myperm.settings.ui.general

import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.myperm.common.coroutine.DispatcherProvider
import eu.darken.myperm.common.debug.logging.logTag
import eu.darken.myperm.common.navigation.Nav
import eu.darken.myperm.common.theming.ThemeColor
import eu.darken.myperm.common.theming.ThemeMode
import eu.darken.myperm.common.theming.ThemeState
import eu.darken.myperm.common.theming.ThemeStyle
import eu.darken.myperm.common.uix.ViewModel4
import eu.darken.myperm.common.upgrade.UpgradeRepo
import eu.darken.myperm.common.upgrade.hasProAccess
import eu.darken.myperm.settings.core.GeneralSettings
import eu.darken.myperm.settings.core.effectiveIpcParallelisation
import eu.darken.myperm.settings.core.effectiveTheme
import eu.darken.myperm.settings.core.themeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class GeneralSettingsViewModel @Inject constructor(
    dispatcherProvider: DispatcherProvider,
    private val generalSettings: GeneralSettings,
    private val upgradeRepo: UpgradeRepo,
) : ViewModel4(dispatcherProvider) {

    private val isPro: Flow<Boolean> = upgradeRepo.upgradeInfo.map { it.isPro }.distinctUntilChanged()

    // Locked rows show what the app actually uses, not the stored choice.
    private val theme: Flow<ThemeState> = combine(generalSettings.themeState, isPro) { stored, pro ->
        effectiveTheme(stored, pro)
    }
    val themeMode: Flow<ThemeMode> = theme.map { it.mode }
    val themeStyle: Flow<ThemeStyle> = theme.map { it.style }
    val themeColor: Flow<ThemeColor> = theme.map { it.color }

    val isUpgradeLocked: StateFlow<Boolean> = isPro
        .map { !it }
        .stateIn(vmScope, SharingStarted.Eagerly, true)

    fun setThemeMode(mode: ThemeMode) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.themeMode.value(mode)
    }

    fun setThemeStyle(style: ThemeStyle) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.themeStyle.value(style)
    }

    fun setThemeColor(color: ThemeColor) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.themeColor.value(color)
    }

    val ipcParallelisation: Flow<Int> = combine(generalSettings.ipcParallelisation.flow, isPro) { stored, pro ->
        effectiveIpcParallelisation(stored, pro)
    }

    fun setIpcParallelisation(value: Int) = launch {
        if (!upgradeRepo.hasProAccess()) {
            navTo(Nav.Main.Upgrade())
            return@launch
        }
        generalSettings.ipcParallelisation.value(value)
    }

    fun onUpgrade() {
        navTo(Nav.Main.Upgrade())
    }

    companion object {
        private val TAG = logTag("Settings", "General", "VM")
    }
}
