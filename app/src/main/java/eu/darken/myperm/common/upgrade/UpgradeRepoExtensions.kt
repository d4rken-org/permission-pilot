package eu.darken.myperm.common.upgrade

import eu.darken.myperm.common.debug.logging.Logging.Priority.WARN
import eu.darken.myperm.common.debug.logging.asLog
import eu.darken.myperm.common.debug.logging.log
import eu.darken.myperm.common.debug.logging.logTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

private val TAG = logTag("Upgrade", "Repo", "Extensions")

internal val FIRST_ANSWER_TIMEOUT = 2.seconds

/**
 * The Pro check for every runtime gate. Waits up to [FIRST_ANSWER_TIMEOUT] for an answer that is
 * Pro or settled, so a provisional "not Pro" from before the first lookup doesn't decide. No
 * answer in that time, like a failed read, is free.
 */
suspend fun UpgradeRepo.hasProAccess(): Boolean = try {
    withTimeoutOrNull(FIRST_ANSWER_TIMEOUT) { upgradeInfo.first { it.isPro || it.isSettled } }?.isPro ?: false
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    log(TAG, WARN) { "hasProAccess() failed, denying: ${e.asLog()}" }
    false
}
