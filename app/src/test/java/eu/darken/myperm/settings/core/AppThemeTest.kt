package eu.darken.myperm.settings.core

import eu.darken.myperm.common.theming.ThemeColor
import eu.darken.myperm.common.theming.ThemeMode
import eu.darken.myperm.common.theming.ThemeState
import eu.darken.myperm.common.theming.ThemeStyle
import eu.darken.myperm.common.upgrade.UpgradeRepo
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelper.BaseTest
import testhelpers.datastore.mockDataStoreValue

class AppThemeTest : BaseTest() {

    private val stored = ThemeState(
        mode = ThemeMode.DARK,
        style = ThemeStyle.MATERIAL_YOU,
        color = ThemeColor.AMBER,
    )

    private val generalSettings = mockk<GeneralSettings> {
        every { themeMode } returns mockDataStoreValue(stored.mode)
        every { themeStyle } returns mockDataStoreValue(stored.style)
        every { themeColor } returns mockDataStoreValue(stored.color)
    }

    private fun info(pro: Boolean): UpgradeRepo.Info = mockk { every { isPro } returns pro }

    private fun repoOf(upgradeInfo: MutableSharedFlow<UpgradeRepo.Info>) =
        mockk<UpgradeRepo> { every { this@mockk.upgradeInfo } returns upgradeInfo }

    @Test
    fun `with Pro the stored theme applies`() {
        effectiveTheme(stored, isPro = true) shouldBe stored
    }

    @Test
    fun `without Pro the default theme applies`() {
        effectiveTheme(stored, isPro = false) shouldBe ThemeState()
    }

    @Test
    fun `an owner's first activity already gets the stored theme`() = runTest {
        val upgradeInfo = MutableSharedFlow<UpgradeRepo.Info>(replay = 1).apply { tryEmit(info(pro = true)) }

        AppTheme(backgroundScope, generalSettings, repoOf(upgradeInfo)).state.value shouldBe stored
    }

    @Test
    fun `without an answer the app starts free, then follows Pro`() = runTest {
        val upgradeInfo = MutableSharedFlow<UpgradeRepo.Info>(replay = 1)
        val appTheme = AppTheme(backgroundScope, generalSettings, repoOf(upgradeInfo))

        appTheme.state.value shouldBe ThemeState()

        upgradeInfo.emit(info(pro = true))
        runCurrent()
        appTheme.state.value shouldBe stored

        upgradeInfo.emit(info(pro = false))
        runCurrent()
        appTheme.state.value shouldBe ThemeState()
    }
}
