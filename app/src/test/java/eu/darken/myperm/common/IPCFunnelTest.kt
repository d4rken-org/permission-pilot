package eu.darken.myperm.common

import eu.darken.myperm.common.upgrade.UpgradeRepo
import eu.darken.myperm.settings.core.GeneralSettings
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelper.BaseTest
import testhelpers.datastore.mockDataStoreValue
import java.util.concurrent.atomic.AtomicInteger

class IPCFunnelTest : BaseTest() {

    private fun info(pro: Boolean): UpgradeRepo.Info = mockk {
        every { isPro } returns pro
        every { isSettled } returns true
    }

    private fun funnel(stored: Int, pro: Boolean): Pair<IPCFunnel, UpgradeRepo> {
        val settings = mockk<GeneralSettings> {
            every { ipcParallelisation } returns mockDataStoreValue(stored)
        }
        val upgradeRepo = mockk<UpgradeRepo> {
            every { upgradeInfo } returns MutableStateFlow(info(pro))
        }
        return IPCFunnel(mockk(relaxed = true), settings, upgradeRepo) to upgradeRepo
    }

    // How many blocks run at once when more than enough are started.
    private suspend fun kotlinx.coroutines.test.TestScope.peakConcurrency(funnel: IPCFunnel): Int {
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val jobs = List(8) {
            launch {
                funnel.execute {
                    peak.accumulateAndGet(running.incrementAndGet()) { a, b -> maxOf(a, b) }
                    gate.await()
                    running.decrementAndGet()
                }
            }
        }
        runCurrent()
        gate.complete(Unit)
        jobs.forEach { it.join() }
        return peak.get()
    }

    @Test
    fun `a Pro user's stored scan speed applies`() = runTest {
        val (funnel, _) = funnel(stored = 4, pro = true)
        peakConcurrency(funnel) shouldBe 4
    }

    @Test
    fun `without Pro a stored Pro scan speed runs as SAFE`() = runTest {
        val (funnel, _) = funnel(stored = 4, pro = false)
        peakConcurrency(funnel) shouldBe 1
    }

    @Test
    fun `a stored SAFE value does not wait for the Pro answer`() = runTest {
        val (funnel, upgradeRepo) = funnel(stored = 1, pro = false)
        peakConcurrency(funnel) shouldBe 1
        verify(exactly = 0) { upgradeRepo.upgradeInfo }
    }
}
