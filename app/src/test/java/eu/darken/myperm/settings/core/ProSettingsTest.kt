package eu.darken.myperm.settings.core

import eu.darken.myperm.watcher.core.WatcherScope
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelper.BaseTest

class ProSettingsTest : BaseTest() {

    @Test
    fun `scan speed with Pro is the stored value`() {
        effectiveIpcParallelisation(4, isPro = true) shouldBe 4
        effectiveIpcParallelisation(IPC_PARALLELISATION_AUTO, isPro = true) shouldBe IPC_PARALLELISATION_AUTO
    }

    @Test
    fun `scan speed without Pro keeps AUTO and runs every other value as SAFE`() {
        effectiveIpcParallelisation(IPC_PARALLELISATION_AUTO, isPro = false) shouldBe IPC_PARALLELISATION_AUTO
        effectiveIpcParallelisation(IPC_PARALLELISATION_SAFE, isPro = false) shouldBe IPC_PARALLELISATION_SAFE
        effectiveIpcParallelisation(2, isPro = false) shouldBe IPC_PARALLELISATION_SAFE
        effectiveIpcParallelisation(4, isPro = false) shouldBe IPC_PARALLELISATION_SAFE
    }

    @Test
    fun `watcher settings without Pro run as their free defaults`() {
        effectiveWatcherScope(WatcherScope.ALL, isPro = false) shouldBe WatcherScope.NON_SYSTEM
        effectiveWatcherScope(WatcherScope.ALL, isPro = true) shouldBe WatcherScope.ALL
        effectiveWatcherNotifications(true, isPro = false) shouldBe false
        effectiveWatcherNotifications(true, isPro = true) shouldBe true
        effectiveNotifyOnlyOnGained(false, isPro = false) shouldBe true
        effectiveNotifyOnlyOnGained(false, isPro = true) shouldBe false
    }
}
