package eu.darken.myperm.watcher.core

import eu.darken.myperm.apps.core.AppRepo
import eu.darken.myperm.common.room.dao.PermissionChangeDao
import eu.darken.myperm.common.room.entity.TriggerReason
import eu.darken.myperm.settings.core.GeneralSettings
import io.kotest.matchers.longs.shouldBeInRange
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelper.BaseTest
import testhelpers.datastore.mockDataStoreValue
import java.util.concurrent.TimeUnit

class WatcherManagerTest : BaseTest() {

    private val appRepo: AppRepo = mockk(relaxed = true)
    private val watcherDiffRunner: WatcherDiffRunner = mockk()
    private val generalSettings: GeneralSettings = mockk()
    private val changeDao: PermissionChangeDao = mockk()

    private val cutoff = slot<Long>()

    @BeforeEach
    fun setup() {
        every { generalSettings.isWatcherEnabled } returns mockDataStoreValue(true)
        every { generalSettings.lastDiffedSnapshotId } returns mockDataStoreValue<String?>("snap")
        every { generalSettings.watcherRetentionDays } returns mockDataStoreValue(7)
        coEvery { watcherDiffRunner.processNewSnapshots() } returns 0
        coEvery { changeDao.deleteOlderThan(capture(cutoff)) } returns Unit
    }

    private fun createManager(scope: CoroutineScope) = WatcherManager(
        appScope = scope,
        appRepo = appRepo,
        watcherDiffRunner = watcherDiffRunner,
        generalSettings = generalSettings,
        watcherWorkScheduler = mockk(relaxed = true),
        changeDao = changeDao,
    )

    private suspend fun assertExpiredReportsPruned(run: suspend () -> Unit) {
        val retention = TimeUnit.DAYS.toMillis(7)
        val before = System.currentTimeMillis() - retention
        run()
        val after = System.currentTimeMillis() - retention

        coVerifyOrder {
            watcherDiffRunner.processNewSnapshots()
            changeDao.deleteOlderThan(any())
        }
        cutoff.captured shouldBeInRange before..after
    }

    @Test
    fun `scanDiffAndPrune deletes reports older than the retention setting`() = runTest {
        val manager = createManager(backgroundScope)
        assertExpiredReportsPruned { manager.scanDiffAndPrune(TriggerReason.PERMISSION_POLL) }
    }

    @Test
    fun `processChanges deletes reports older than the retention setting`() = runTest {
        val manager = createManager(backgroundScope)
        assertExpiredReportsPruned { manager.processChanges() }
    }
}
