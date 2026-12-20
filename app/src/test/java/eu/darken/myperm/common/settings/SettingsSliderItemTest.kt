package eu.darken.myperm.common.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Timer
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import eu.darken.myperm.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class SettingsSliderItemTest : BaseComposeRobolectricTest() {

    private val title = "Background check interval"
    private val subtitle = "How often to look for changes"
    private val interval = "Every 4 hours"
    private val reason = "Needs the watcher"

    private val changes = mutableListOf<Float>()

    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private val adjustable = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private fun setContent(enabled: Boolean, subtitle: String? = null, disabledReason: String? = null) {
        composeRule.setContent {
            PreviewWrapper {
                SettingsSliderItem(
                    icon = Icons.TwoTone.Timer,
                    title = title,
                    subtitle = subtitle,
                    valueText = interval,
                    value = 4f,
                    onValueChange = { changes += it },
                    valueRange = 2f..24f,
                    steps = 21,
                    enabled = enabled,
                    disabledReason = disabledReason,
                )
            }
        }
    }

    // Nothing of the drawn header is exposed on its own: the slider is the row's only node with content.
    private fun assertOnlyTheSliderSpeaks() {
        composeRule.onAllNodes(slider).assertCountEquals(1)
        composeRule.onAllNodes(hasText(title, substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText(interval, substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasContentDescription(title, substring = true)).assertCountEquals(1)
    }

    @Test
    fun `a disabled slider row speaks title, value and disabled state from the slider alone`() {
        setContent(enabled = false)

        assertOnlyTheSliderSpeaks()
        composeRule.onNode(slider and hasContentDescription(title) and hasStateDescription(interval))
            .assertIsNotEnabled()
    }

    @Test
    fun `an enabled slider row stays adjustable through accessibility`() {
        setContent(enabled = true)

        assertOnlyTheSliderSpeaks()
        composeRule.onNode(slider and adjustable and hasContentDescription(title) and hasStateDescription(interval))
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }

        composeRule.runOnIdle {
            changes.last() shouldBe 6f
        }
    }

    @Test
    fun `the description, and the reason only while disabled, are part of the slider's label`() {
        setContent(enabled = false, subtitle = subtitle, disabledReason = reason)

        assertOnlyTheSliderSpeaks()
        composeRule.onAllNodes(hasText(subtitle, substring = true)).assertCountEquals(0)
        composeRule.onNode(slider and hasContentDescription("$title, $subtitle, $reason")).assertExists()
    }

    @Test
    fun `an enabled row leaves the disabled reason out`() {
        setContent(enabled = true, disabledReason = reason)

        composeRule.onAllNodes(hasContentDescription(reason, substring = true)).assertCountEquals(0)
    }
}
