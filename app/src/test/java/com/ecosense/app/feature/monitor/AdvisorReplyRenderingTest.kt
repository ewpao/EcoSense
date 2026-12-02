package com.ecosense.app.feature.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.ecosense.app.feature.advisor.AiAdvisorScreen
import com.ecosense.app.feature.advisor.AiAdvisorState
import com.ecosense.app.feature.advisor.AiRecordPickerDialog
import com.ecosense.app.feature.advisor.AiTurn
import com.ecosense.app.feature.advisor.AiWebSource
import com.ecosense.app.feature.advisor.ByokSettings
import com.ecosense.app.feature.advisor.ReferenceLibrary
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

    @Test
    fun webSearchSwitchAndCitationLinkWorkInTheAdvisor() {
        val searchEnabled = mutableStateOf(false)
        val toolsOpen = mutableStateOf(false)
        val source = AiWebSource("https://example.org/gb3096", "标准原文")
        val settings = ByokSettings.DeepSeek
        val state = AiAdvisorState(configured = true, serviceHost = settings.recipient, hasCredential = true,
            connectionBusy = false, byokActive = true, byokSettings = settings,
            turns = listOf(AiTurn("请搜索国标原文", "找到了标准。", emptyList(),
                webSearch = true, webSources = listOf(source))))
        var openedUrl: String? = null
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) { openedUrl = uri }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                EcoSenseTheme(darkTheme = true) {
                    val current = state.copy(webSearchEnabled = searchEnabled.value)
                    AiAdvisorScreen(current, PaddingValues(16.dp), ReferenceLibrary(),
                        onReference = {}, onPickRecords = { toolsOpen.value = true }, onEdit = {}, onSend = {}, onStop = {})
                    if (toolsOpen.value) AiRecordPickerDialog(emptyList(), emptyList(), emptyList(), current,
                        onSetWebSearch = { searchEnabled.value = it }, onPick = { _, _ -> },
                        onDismiss = { toolsOpen.value = false })
                }
            }
        }
        composeRule.onNodeWithTag("ai_web_search").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_chat_recipient").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_pick_records").performClick()
        composeRule.onNodeWithTag("ai_web_search").assertIsOff().performClick().assertIsOn()
        composeRule.onNodeWithText("关闭").performClick()
        composeRule.onNodeWithTag("ai_web_search").assertDoesNotExist()
        composeRule.onNodeWithText(source.title).performClick()
        composeRule.runOnIdle { assertThat(openedUrl).isEqualTo(source.url) }
    }
}
