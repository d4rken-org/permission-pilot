package eu.darken.myperm.settings.core

import eu.darken.myperm.common.theming.ThemeState
import eu.darken.myperm.watcher.core.WatcherScope

// What each Pro setting does without Pro. The stored choice is never touched, so it comes back
// with Pro.

fun effectiveTheme(stored: ThemeState, isPro: Boolean): ThemeState = if (isPro) stored else ThemeState()

fun effectiveWatcherScope(stored: WatcherScope, isPro: Boolean): WatcherScope =
    if (isPro) stored else WatcherScope.NON_SYSTEM

fun effectiveWatcherNotifications(stored: Boolean, isPro: Boolean): Boolean = isPro && stored

fun effectiveNotifyOnlyOnGained(stored: Boolean, isPro: Boolean): Boolean = if (isPro) stored else true

/**
 * Without Pro a stored AUTO stays AUTO, and any other stored value runs as
 * [IPC_PARALLELISATION_SAFE]. SAFE is the slowest setting, so it unlocks nothing, and it is what the
 * app falls back to by itself after an IPC crash (see `App`). AUTO instead could bring back the
 * crash that made someone pick a lower value, and the crash fallback only steps in for a stored AUTO.
 */
fun effectiveIpcParallelisation(stored: Int, isPro: Boolean): Int =
    if (isPro || stored == IPC_PARALLELISATION_AUTO) stored else IPC_PARALLELISATION_SAFE

const val IPC_PARALLELISATION_AUTO = 0
const val IPC_PARALLELISATION_SAFE = 1
