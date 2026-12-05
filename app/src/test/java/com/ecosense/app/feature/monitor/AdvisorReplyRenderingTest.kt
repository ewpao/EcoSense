package com.ecosense.app.feature.monitor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.feature.advisor.AiAdvisorScreen
import com.ecosense.app.feature.advisor.AiAdvisorState
import com.ecosense.app.feature.advisor.AiExperimentAttachment
import com.ecosense.app.feature.advisor.AiExperimentSummary
import com.ecosense.app.feature.advisor.AiRecordPickerDialog
import com.ecosense.app.feature.advisor.AiTurn
import com.ecosense.app.feature.advisor.AiWebSource
import com.ecosense.app.feature.advisor.ByokConnectionDialog
import com.ecosense.app.feature.advisor.ByokSettings
import com.ecosense.app.feature.advisor.ReferenceLibrary
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.shell.ManagedLocationItem
import com.ecosense.app.ui.shell.NoiseZoneSelector
import com.ecosense.app.ui.shell.SystemSettingsDialog
import com.ecosense.app.ui.shell.RecordChildren
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.glassCard
import com.ecosense.app.ui.theme.glassSheet
import com.google.common.truth.Truth.assertThat
import java.io.File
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
        val lightness = renderAdvisorSurface { image ->
            Color.luminance(image.getPixel((textBounds.right + 6).roundToInt(), textBounds.center.y.roundToInt()))
        }
        assertThat(lightness).isGreaterThan(0.001f)
        assertThat(lightness).isLessThan(0.12f)
    }

    @Test
    fun darkDrawerTileDoesNotShowARectangleFromThePageBehindIt() =
        assertDrawerTileHidesBackdrop(dark = true)

    @Test
    fun lightDrawerTileDoesNotShowARectangleFromThePageBehindIt() =
        assertDrawerTileHidesBackdrop(dark = false)

    private fun assertDrawerTileHidesBackdrop(dark: Boolean) {
        composeRule.setContent {
            EcoSenseTheme(darkTheme = dark) {
                Box(Modifier.width(200.dp).height(100.dp)) {
                    Row(Modifier.matchParentSize()) {
                        Box(Modifier.weight(1f).height(100.dp).background(ComposeColor.Black))
                        Box(Modifier.weight(1f).height(100.dp).background(ComposeColor.White))
                    }
                    Box(Modifier.matchParentSize().glassSheet(RoundedCornerShape(14.dp)),
                        contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Box(Modifier.width(160.dp).height(54.dp).glassCard()
                            .testTag("drawer_tile_under_test"))
                    }
                }
            }
        }
        val tile = composeRule.onNodeWithTag("drawer_tile_under_test").fetchSemanticsNode().boundsInRoot
        val (left, right) = renderAdvisorSurface { image ->
            val y = tile.center.y.roundToInt()
            image.getPixel((tile.left + tile.width / 4).roundToInt(), y) to
                image.getPixel((tile.right - tile.width / 4).roundToInt(), y)
        }
        assertThat(Color.alpha(left)).isEqualTo(255)
        assertThat(Color.alpha(right)).isEqualTo(255)
        assertThat(left).isEqualTo(right)
    }

    @Test
    fun realDarkDrawerRecordHasAUniformFaceAndVisibleTopRim() {
        val selectedId = mutableStateOf<String?>(null)
        var editCount = 0
        var deleteCount = 0
        composeRule.setContent {
            EcoSenseTheme(darkTheme = true) {
                Box(Modifier.width(272.dp).height(88.dp)
                    .background(EcoSenseTheme.colors.glassSheetBg),
                    contentAlignment = androidx.compose.ui.Alignment.Center) {
                    RecordChildren(
                        records = listOf(ManagedLocationItem("fixture", "噪声", null, "实测")),
                        itemName = "噪声", itemTag = "noise", selectedRecordId = selectedId.value,
                        enabled = true, onSelect = { selectedId.value = it.id },
                        onEdit = { editCount++ }, onDelete = { deleteCount++ }
                    )
                }
            }
        }
        val bounds = composeRule.onNodeWithTag("drawer_noise_surface_fixture", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        fun checkUniformFaceAndRim(): Int = renderAdvisorSurface { image ->
            val x = bounds.center.x.roundToInt()
            val face = image.getPixel(x, bounds.center.y.roundToInt())
            for (offset in listOf(0.20f, 0.32f, 0.58f, 0.68f, 0.81f, 0.90f)) {
                assertThat(image.getPixel(x, (bounds.top + bounds.height * offset).roundToInt()))
                    .isEqualTo(face)
            }
            assertThat(Color.red(image.getPixel(x, kotlin.math.ceil(bounds.top).toInt())))
                .isGreaterThan(Color.red(face))
            face
        }
        val idleFace = checkUniformFaceAndRim()
        writePreview("drawer-record-dark-idle.png")
        composeRule.onNodeWithTag("drawer_noise_fixture").performClick()
        val selectedFace = checkUniformFaceAndRim()
        assertThat(Color.red(selectedFace)).isGreaterThan(Color.red(idleFace))
        writePreview("drawer-record-dark-selected.png")
        composeRule.onNodeWithTag("noise_edit_fixture").performClick()
        composeRule.onNodeWithTag("noise_delete_fixture").performClick()
        composeRule.runOnIdle {
            assertThat(editCount).isEqualTo(1)
            assertThat(deleteCount).isEqualTo(1)
        }
    }

    @Test
    fun settingsRowsKeepTheirTopRimWithoutAnInnerBand() {
        var opened = 0
        composeRule.setContent {
            EcoSenseTheme(darkTheme = true) {
                SystemSettingsDialog(
                    onDismiss = {}, onOpenPermissions = {}, onOpenAiConnection = {},
                    onCheckUpdate = { opened++ }
                )
            }
        }
        assertFlatControlFace("system_settings_update", sampleFraction = 0.66f)
        assertFlatControlFace("system_settings_ai", sampleFraction = 0.72f)
        writePreview("dark-system-settings-controls.png")
        composeRule.onNodeWithTag("system_settings_update").performClick()
        composeRule.runOnIdle { assertThat(opened).isEqualTo(1) }
    }

    @Test
    fun darkNoiseSelectorAndDialogButtonKeepAFillAndStayInteractive() {
        var picked = ""
        var pressed = 0
        composeRule.setContent {
            EcoSenseTheme(darkTheme = true) {
                androidx.compose.foundation.layout.Column(
                    Modifier.width(272.dp).background(EcoSenseTheme.colors.glassSheetBg)
                ) {
                    NoiseZoneSelector("2", onChoose = { picked = it })
                    GlassDialogButton("完成", { pressed++ }, Modifier.width(180.dp).testTag("fixture_dialog_button"))
                }
            }
        }
        assertFlatControlFace("noise_zone_picker", sampleFraction = 0.52f)
        assertFlatControlFace("fixture_dialog_button", sampleFraction = 0.73f)
        composeRule.onNodeWithTag("noise_zone_picker").performClick()
        writePreview("dark-selector-and-dialog-controls.png")
        composeRule.onNodeWithTag("noise_zone_3").performClick()
        composeRule.onNodeWithTag("fixture_dialog_button").performClick()
        composeRule.runOnIdle {
            assertThat(picked).isEqualTo("3")
            assertThat(pressed).isEqualTo(1)
        }
    }

    private fun assertFlatControlFace(tag: String, sampleFraction: Float) {
        val area = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        renderAdvisorSurface { image ->
            val x = (area.left + area.width * sampleFraction).roundToInt()
            val face = image.getPixel(x, area.center.y.roundToInt())
            for (fraction in listOf(0.24f, 0.35f, 0.60f, 0.75f, 0.85f)) {
                val y = (area.top + area.height * fraction).roundToInt()
                assertThat(image.getPixel(x, y)).isEqualTo(face)
            }
            val rim = image.getPixel(x, kotlin.math.ceil(area.top).toInt())
            assertThat(Color.red(rim)).isGreaterThan(Color.red(face))
        }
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

    @Test
    fun experimentReplyKeepsMetricsVisibleAndMovesParametersIntoDetails() {
        val first = AiExperimentSummary("E1", PollutionType.NOISE, 60.0, 52.0, 8.0, "dB(A)",
            "接收点与实测基线相同。", true, "noise:false", mapOf("插入损失" to "8 dB"))
        val second = first.copy(ref = "E2", after = 45.0, reduction = 15.0, parameters = mapOf("插入损失" to "15 dB"))
        val fixtures = listOf(AiExperimentAttachment(first, "教室屏障 A"), AiExperimentAttachment(second, "教室屏障 B"))
        val turn = mutableStateOf(AiTurn("对比这两项实验", "工具原始解读", emptyList(), experimentAttachment = fixtures,
            interpretedExperimentRefs = listOf("E1", "E2")))
        composeRule.setContent {
            EcoSenseTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(EcoSenseTheme.colors.bg)) {
                    val state = AiAdvisorState(true, null, connectionBusy = false, onDevice = true, turns = listOf(turn.value))
                    AiAdvisorScreen(state, PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                        ReferenceLibrary(), onReference = {}, onPickRecords = {}, onEdit = {}, onSend = {}, onStop = {})
                }
            }
        }
        composeRule.onNodeWithTag("ai_experiment_summary_E1").assertIsDisplayed()
        composeRule.onAllNodesWithText("模型预测").assertCountEquals(2)
        composeRule.onNodeWithTag("ai_experiment_comparison_E1_E2").assertIsDisplayed()
        composeRule.onNodeWithText("工具原始解读").assertDoesNotExist()
        composeRule.onNodeWithText("接收点与实测基线相同。").assertDoesNotExist()
        writePreview("experiment-interpretation.png")
        composeRule.onNodeWithTag("ai_experiment_details_E1").performClick()
        composeRule.onNodeWithText("接收点与实测基线相同。").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_experiment_details_E1").performClick()
        composeRule.onNodeWithText("接收点与实测基线相同。").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_experiment_difference_E1_E2").performClick()
        composeRule.onNodeWithText("插入损失 · 8 dB → 15 dB").assertIsDisplayed()

        composeRule.runOnIdle { turn.value = turn.value.copy(interpretedExperimentRefs = emptyList()) }
        composeRule.onNodeWithTag("ai_experiment_attachments").assertIsDisplayed()
        composeRule.onNodeWithText("工具原始解读").assertIsDisplayed()
    }

    @Test
    fun experimentPickerAddsOnlyTheThreeSelectedItems() {
        val experiments = (1..4).map { index ->
            Experiment("e$index", PollutionType.NOISE, "隔声方案 $index", "点声源",
                60.0, 52.0, 8.0, "dB(A)", "", "", index.toLong())
        }
        var picked: Pair<List<String>, Boolean>? = null
        composeRule.setContent {
            EcoSenseTheme(darkTheme = false) {
                AiRecordPickerDialog(emptyList(), emptyList(), experiments,
                    AiAdvisorState(true, null, onDevice = true, connectionBusy = false),
                    onSetWebSearch = {}, onPick = { ids, experiment -> picked = ids to experiment }, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("ai_picker_experiments").performClick()
        for (index in 1..3) composeRule.onNodeWithTag("ai_choose_e$index").performClick().assertIsOn()
        composeRule.onNodeWithTag("ai_choose_e4").assertIsNotEnabled()
        composeRule.onNodeWithText("已选 3/3").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_use_experiments").performClick()
        composeRule.runOnIdle { assertThat(picked).isEqualTo(listOf("e1", "e2", "e3") to true) }
    }

    @Test
    fun connectionChooserSeparatesModeSelectionFromApiConfiguration() {
        val state = mutableStateOf(AiAdvisorState(true, null, onDevice = true, byokAvailable = true,
            connectionBusy = false))
        var saved: Triple<String, String, String>? = null
        var tested = 0
        var localConfigurations = 0
        composeRule.setContent {
            EcoSenseTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(EcoSenseTheme.colors.bg)) {
                    ByokConnectionDialog(state.value,
                        onSave = { address, model, key ->
                            saved = Triple(address, model, key)
                            state.value = state.value.copy(byokActive = true, onDevice = false,
                                byokSettings = ByokSettings.parse(address, model))
                        },
                        onToggle = { enabled -> state.value = state.value.copy(byokActive = enabled,
                            onDevice = !enabled) },
                        onClear = {}, onTest = { tested++ }, onDismiss = {},
                        onOpenLocalModels = { localConfigurations++ })
                }
            }
        }
        composeRule.onNodeWithTag("ai_local_select").assertIsSelected()
        composeRule.onNodeWithText("模型管理").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_local_configure").performClick()
        composeRule.runOnIdle { assertThat(localConfigurations).isEqualTo(1) }
        composeRule.onNodeWithTag("ai_local_select").assertIsSelected()
        composeRule.onNodeWithTag("ai_byok_base").assertDoesNotExist()
        writePreview("ai-mode-selection.png")
        composeRule.onNodeWithTag("ai_byok_configure").performClick()
        composeRule.onNodeWithTag("ai_connection_mode").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_byok_base").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_byok_save").assertIsNotEnabled()
        writePreview("ai-api-configuration.png")
        composeRule.onNodeWithTag("ai_byok_key").performTextInput("offline-ui-fixture")
        composeRule.onNodeWithTag("ai_byok_save").performClick()
        composeRule.runOnIdle {
            assertThat(saved).isEqualTo(Triple(ByokSettings.DeepSeek.baseUrl, ByokSettings.DeepSeek.model, "offline-ui-fixture"))
        }
        composeRule.onNodeWithTag("ai_byok_back").performClick()
        composeRule.onNodeWithTag("ai_byok_toggle").assertIsSelected()
        composeRule.onNodeWithTag("ai_test_connection").performClick()
        composeRule.runOnIdle { assertThat(tested).isEqualTo(1) }
        composeRule.onNodeWithTag("ai_local_select").performClick().assertIsSelected()
    }

    private fun writePreview(name: String) {
        val directory = System.getenv("ECOSENSE_LAYOUT_PREVIEWS")?.let(::File) ?: return
        directory.mkdirs()
        renderAdvisorSurface { image ->
            File(directory, name).outputStream().use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        }
    }

    private fun <T> renderAdvisorSurface(read: (Bitmap) -> T): T = composeRule.runOnIdle {
        val content = composeRule.activity.findViewById<ViewGroup>(android.R.id.content)
        val composeView = (content.getChildAt(0) as ViewGroup).getChildAt(0)
        val image = Bitmap.createBitmap(composeView.width, composeView.height, Bitmap.Config.ARGB_8888)
        try {
            composeView.draw(Canvas(image))
            read(image)
        } finally {
            image.recycle()
        }
    }
}
