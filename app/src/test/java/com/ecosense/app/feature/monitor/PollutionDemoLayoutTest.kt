package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w915dp-h590dp-land-xhdpi")
class PollutionDemoLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resizingAndStateRestorationPreserveDemoControls() {
        val wide = mutableStateOf(false)
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            EcoSenseTheme(darkTheme = false) {
                Box(Modifier.width(if (wide.value) 780.dp else 360.dp)) {
                    PollutionDemoPanel(PollutionType.LIGHT)
                }
            }
        }

        composeRule.onNodeWithTag("pollution_demo_layout_compact").assertIsDisplayed()
        assertCanvasAspect()
        val phase = composeRule.onNodeWithTag("pollution_demo_progress")
        val amount = composeRule.onNodeWithTag("pollution_demo_parameter")
        val play = composeRule.onNodeWithTag("pollution_demo_playback")
        amount.performSemanticsAction(SemanticsActions.SetProgress) { it(0.81f) }
        phase.performSemanticsAction(SemanticsActions.SetProgress) { it(0.62f) }

        composeRule.runOnIdle { wide.value = true }
        composeRule.onNodeWithTag("pollution_demo_layout_wide").assertIsDisplayed()
        assertCanvasAspect()
        restoration.emulateSavedInstanceStateRestore()
        assertThat(phase.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current)
            .isWithin(0.001f).of(0.62f)
        assertThat(amount.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current)
            .isWithin(0.001f).of(0.81f)
        play.assertContentDescriptionEquals("播放动画").performClick()
        restoration.emulateSavedInstanceStateRestore()
        play.assertContentDescriptionEquals("暂停动画")
    }

    private fun assertCanvasAspect() {
        val canvas = composeRule.onNodeWithTag("pollution_demo_canvas").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertThat(canvas.width / canvas.height).isWithin(0.02f).of(16f / 9f)
    }
}
