package eu.darken.myperm.settings.core

import eu.darken.myperm.common.coroutine.AppScope
import eu.darken.myperm.common.theming.ThemeState
import eu.darken.myperm.common.upgrade.UpgradeRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** The theme the app shows: the stored choice with Pro, the defaults without. */
@Singleton
class AppTheme @Inject constructor(
    @AppScope appScope: CoroutineScope,
    generalSettings: GeneralSettings,
    upgradeRepo: UpgradeRepo,
) {
    val state: StateFlow<ThemeState> = combine(
        generalSettings.themeState,
        upgradeRepo.upgradeInfo.map { it.isPro }.distinctUntilChanged(),
    ) { stored, isPro -> effectiveTheme(stored, isPro) }
        .stateIn(
            appScope,
            SharingStarted.Eagerly,
            // The first activity is themed from this before any flow runs. The first answer is a local
            // read (FOSS record, Play grace cache), so wait for it briefly rather than guess either way.
            effectiveTheme(
                generalSettings.themeStateBlocking,
                runBlocking { withTimeoutOrNull(FIRST_ANSWER_MS) { upgradeRepo.upgradeInfo.first().isPro } } ?: false,
            ),
        )

    private companion object {
        const val FIRST_ANSWER_MS = 500L
    }
}
