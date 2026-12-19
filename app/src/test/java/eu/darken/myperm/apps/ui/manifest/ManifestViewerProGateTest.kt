package eu.darken.myperm.apps.ui.manifest

import eu.darken.myperm.apps.core.manifest.ManifestRepo
import eu.darken.myperm.common.navigation.Nav
import eu.darken.myperm.common.navigation.NavEvent
import eu.darken.myperm.common.upgrade.UpgradeRepo
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelper.BaseTest
import testhelper.coroutine.TestDispatcherProvider

class ManifestViewerProGateTest : BaseTest() {

    private val testDispatcher = StandardTestDispatcher()
    private val manifestRepo: ManifestRepo = mockk(relaxed = true)
    private val upgradeInfo = MutableStateFlow(info(isPro = false))
    private val route = Nav.Details.AppManifest(pkgName = "com.example.app", appLabel = "Example")

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun info(isPro: Boolean): UpgradeRepo.Info = mockk {
        every { this@mockk.isPro } returns isPro
        every { isSettled } returns true
    }

    private fun createVM() = ManifestViewerViewModel(
        context = mockk(relaxed = true),
        dispatcherProvider = TestDispatcherProvider(testDispatcher),
        manifestRepo = manifestRepo,
        hintScanner = mockk(relaxed = true),
        upgradeRepo = mockk { every { upgradeInfo } returns this@ManifestViewerProGateTest.upgradeInfo },
    )

    @Test
    fun `without Pro the manifest is not read and the upgrade screen replaces it`() = runTest(testDispatcher) {
        val vm = createVM()

        vm.init(route)

        vm.navEvents.first() shouldBe NavEvent.GoTo(
            destination = Nav.Main.Upgrade(),
            popUpTo = route,
            inclusive = true,
        )
        coVerify(exactly = 0) { manifestRepo.getManifest(any()) }
    }
}
