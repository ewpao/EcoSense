package com.ecosense.app.feature.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
class AdvisorReplyRenderingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun assistantReplyRendersAReadableDarkGlassSurface() {
        composeRule.setContent {
            EcoSenseTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(EcoSenseTheme.colors.bg)) {
                    AdvisorChatBubble("EcoSense", false, Modifier.testTag("rendered_reply"))
                }
            }
        }
        val textBounds = composeRule.onNodeWithTag("rendered_reply").fetchSemanticsNode().boundsInRoot
        val lightness = composeRule.runOnIdle {
            val content = composeRule.activity.findViewById<ViewGroup>(android.R.id.content)
            val composeView = (content.getChildAt(0) as ViewGroup).getChildAt(0)
            val image = Bitmap.createBitmap(composeView.width, composeView.height, Bitmap.Config.ARGB_8888)
            try {
                composeView.draw(Canvas(image))
                Color.luminance(image.getPixel((textBounds.right + 6).roundToInt(), textBounds.center.y.roundToInt()))
            } finally {
                image.recycle()
            }
        }
        assertThat(lightness).isGreaterThan(0.001f)
        assertThat(lightness).isLessThan(0.12f)
    }
}
