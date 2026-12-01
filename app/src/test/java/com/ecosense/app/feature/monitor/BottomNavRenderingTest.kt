package com.ecosense.app.feature.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.ecosense.app.ui.shell.BottomFloatingNav
import com.ecosense.app.ui.shell.EcoSenseTab
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomNavRenderingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pressingAnUnselectedTabTintsOnlyTheRoundedArea() {
        rule.setContent {
            EcoSenseTheme(darkTheme = true) {
                var active by remember { mutableStateOf(EcoSenseTab.MONITOR) }
                Box(Modifier.fillMaxSize().background(EcoSenseTheme.colors.bg)) {
                    BottomFloatingNav(active, { active = it }, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        val tab = rule.onNodeWithTag("nav_analysis")
        val bounds = tab.fetchSemanticsNode().boundsInRoot
        val y = (bounds.top + 3f).roundToInt()
        val cornerX = (bounds.left + 2f).roundToInt()
        val insideX = bounds.center.x.roundToInt()
        fun pixels() = rule.runOnIdle {
            val content = rule.activity.findViewById<ViewGroup>(android.R.id.content)
            val view = (content.getChildAt(0) as ViewGroup).getChildAt(0)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(bitmap))
                bitmap.getPixel(cornerX, y) to bitmap.getPixel(insideX, y)
            } finally {
                bitmap.recycle()
            }
        }
        val idle = pixels()
        tab.performTouchInput { down(center) }
        val pressed = pixels()
        tab.performTouchInput { up() }
        tab.assertIsSelected()
        assertThat(pressed.first).isEqualTo(idle.first)
        assertThat(Color.luminance(pressed.second)).isGreaterThan(Color.luminance(idle.second))
    }
}
