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
 * Free installs scan with AUTO. [IPC_PARALLELISATION_SAFE] stays: the app also falls back to it by
 * itself after an IPC crash (see `App`), and it is the slowest setting, so it unlocks nothing.
 */
fun effectiveIpcParallelisation(stored: Int, isPro: Boolean): Int =
    if (isPro || stored == IPC_PARALLELISATION_SAFE) stored else IPC_PARALLELISATION_AUTO

const val IPC_PARALLELISATION_AUTO = 0
const val IPC_PARALLELISATION_SAFE = 1
