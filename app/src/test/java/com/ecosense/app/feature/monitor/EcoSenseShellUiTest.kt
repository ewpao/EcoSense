package com.ecosense.app.feature.monitor

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Insets
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.EcoSenseRoute
import com.ecosense.app.FakeAudioCaptureFactory
import com.ecosense.app.MainActivity
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.sensors.LightSensorProvider
import com.ecosense.app.core.sensors.NoiseSensorProvider
import com.ecosense.app.core.sensors.SensorProviderRegistry
import com.ecosense.app.core.sensors.TemperatureSensorProvider
import com.ecosense.app.core.sensors.VibrationSensorProvider
import com.ecosense.app.feature.advisor.AiAdvisorViewModel
import com.ecosense.app.feature.advisor.MemoryAiCredentials
import com.ecosense.app.feature.advisor.MonitoringAiRecordSource
import com.ecosense.app.feature.advisor.RecordingAiGateway
import com.ecosense.app.feature.advisor.aiJson
import com.ecosense.app.feature.advisor.fakeInvite
import com.ecosense.app.ui.shell.EcoSenseTab
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class EcoSenseShellUiTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var context: Context
    private lateinit var db: EcoSenseDatabase
    private lateinit var repository: MonitoringRepository
    private lateinit var dataStore: SettingsDataStore
    private lateinit var audioFactory: FakeAudioCaptureFactory
    private lateinit var viewModel: MonitorViewModel
    private lateinit var advisor: AiAdvisorViewModel
    private lateinit var noiseLab: NoiseLabViewModel
    private lateinit var aiGateway: RecordingAiGateway

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EcoSenseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rawDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { java.io.File(tempFolder.root, "ui_test_settings.preferences_pb") }
        )
        dataStore = SettingsDataStore(context, rawDataStore)
        repository = MonitoringRepository(
            database = db,
            pointDao = db.monitoringPointDao(),
            sessionDao = db.monitoringSessionDao(),
            measurementDao = db.measurementDao(),
            standardDao = db.standardDao(),
            standardsEvaluator = StandardsEvaluator(),
            appContext = context
        )
        audioFactory = FakeAudioCaptureFactory()
        val registry = SensorProviderRegistry(
            noiseProvider = NoiseSensorProvider(audioFactory, ioDispatcher = Dispatchers.IO),
            lightProvider = LightSensorProvider(context),
            vibrationProvider = VibrationSensorProvider(context),
            temperatureProvider = TemperatureSensorProvider(context)
        )
        viewModel = MonitorViewModel(
            monitoringRepository = repository,
            settingsDataStore = dataStore,
            sensorRegistry = registry,
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        aiGateway = RecordingAiGateway()
        advisor = AiAdvisorViewModel(
            aiGateway, MemoryAiCredentials(), MonitoringAiRecordSource(repository),
            referenceLibrary = com.ecosense.app.feature.advisor.ReferenceLibrary.fromAssets(context)
        )

        noiseLab = NoiseLabViewModel(ExperimentRepository(db, db.experimentDao(), context))
        composeRule.setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            EcoSenseTheme(darkTheme = state.isDarkTheme) {
                EcoSenseRoute(viewModel, advisor, noiseLab)
            }
        }
        try {
            composeRule.waitUntil(3000L) {
                shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("btn_factor_picker").fetchSemanticsNodes().isNotEmpty() &&
                    viewModel.uiState.value.isReady
            }
        } catch (t: Throwable) {
            val nodes = composeRule.onAllNodesWithTag("btn_factor_picker").fetchSemanticsNodes().size
            val s = viewModel.uiState.value
            throw AssertionError(
                "Timed out waiting ready: nodes=$nodes, isReady=${s.isReady}, points=${s.points.size}, active=${s.activePoint?.id}",
                t
            )
        }
    }

    @After
    fun teardown() {
        viewModel.closeForTests()
        advisor.viewModelScope.cancel()
        noiseLab.viewModelScope.cancel()
        dataStoreScope.cancel()
        db.close()
        EcoSenseDatabase.resetForTests()
    }

    @Test
    fun restoredAdvisorIsIdleWhileMonitoringAndAnalysisRemainAvailable() {
        composeRule.onNodeWithTag("hero_value").assertIsDisplayed()
        val drawerButton = composeRule.onNodeWithTag("btn_drawer").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val monitorButton = composeRule.onNodeWithTag("btn_monitor_menu").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertThat(drawerButton.width).isEqualTo(monitorButton.width)
        assertThat(drawerButton.height).isEqualTo(monitorButton.height)
        assertThat(drawerButton.center.y).isEqualTo(monitorButton.center.y)
        composeRule.onNodeWithTag("nav_control").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_ask").performClick()
        composeRule.onNodeWithTag("ai_advisor_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_factor_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_advisor_menu").assertIsDisplayed()
        assertThat(aiGateway.requests).isEmpty()
        assertThat(aiGateway.statusChecks.get()).isEqualTo(0)
        composeRule.onNodeWithTag("nav_analysis").performClick()
        composeRule.onNodeWithTag("record_analysis_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_analysis_pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_monitor_menu").assertDoesNotExist()
        composeRule.onNodeWithText("数据分析").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_monitor").performClick()
        composeRule.onNodeWithTag("hero_value").assertIsDisplayed()
    }

    @Test
    fun advisorHeaderOpensDialogueManagementAndReadsLocalReference() {
        composeRule.onNodeWithTag("nav_ask").performClick()
        val original = advisor.state.value.activeConversation
        val newButton = composeRule.onNodeWithTag("btn_advisor_new").assertIsDisplayed()
        val menuButton = composeRule.onNodeWithTag("btn_advisor_menu").assertIsDisplayed()
        assertThat(newButton.fetchSemanticsNode().boundsInRoot.right)
            .isAtMost(menuButton.fetchSemanticsNode().boundsInRoot.left)
        newButton.performClick()
        assertThat(advisor.state.value.conversations).hasSize(2)
        assertThat(advisor.state.value.activeConversation).isNotEqualTo(original)
        composeRule.onNodeWithTag("btn_advisor_menu").performClick()
        composeRule.onNodeWithTag("advisor_menu_conversations").performClick()
        composeRule.onNodeWithTag("advisor_conversation_$original").performClick()
        assertThat(advisor.state.value.activeConversation).isEqualTo(original)

        composeRule.onNodeWithTag("btn_advisor_menu").performClick()
        composeRule.onNodeWithTag("advisor_menu_library").performClick()
        composeRule.onNodeWithTag("advisor_reference_noise-quality").performClick()
        composeRule.onNodeWithTag("advisor_article_content").assertTextContains("55/45", substring = true)
    }

    @Suppress("DEPRECATION")
    @Test
    fun advisorComposerOverlaysTheChatAndDocksAboveKeyboardInsets() {
        val activityInfo = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertThat(activityInfo.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
            .isEqualTo(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        composeRule.runOnIdle { WindowCompat.setDecorFitsSystemWindows(composeRule.activity.window, false) }
        composeRule.onNodeWithTag("nav_ask").performClick()
        val composer = composeRule.onNodeWithTag("advisor_composer")
        val stream = composeRule.onNodeWithTag("chat_stream")
        val header = composeRule.onNodeWithTag("btn_advisor_new")
        val headerTop = header.fetchSemanticsNode().boundsInRoot.top
        val rootBottom = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        assertThat(stream.fetchSemanticsNode().boundsInRoot.bottom)
            .isGreaterThan(composer.fetchSemanticsNode().boundsInRoot.bottom)

        val keyboardPixels = with(composeRule.density) { 260.dp.roundToPx() }
        val expectedGap = with(composeRule.density) { 8.dp.toPx() }
        composeRule.runOnIdle {
            val content = composeRule.activity.window.decorView.findViewById<ViewGroup>(android.R.id.content)
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboardPixels))
                .setVisible(WindowInsets.Type.ime(), true).build()
            content.dispatchApplyWindowInsets(insets)
        }
        composeRule.onNodeWithTag("nav_ask").assertDoesNotExist()
        assertThat(header.fetchSemanticsNode().boundsInRoot.top).isEqualTo(headerTop)
        val keyboardTop = rootBottom - keyboardPixels
        assertThat(keyboardTop - composer.fetchSemanticsNode().boundsInRoot.bottom).isWithin(2f).of(expectedGap)
        assertThat(stream.fetchSemanticsNode().boundsInRoot.bottom)
            .isGreaterThan(composer.fetchSemanticsNode().boundsInRoot.bottom)
    }

    @Test
    fun stoppedWaveModeExplainsWhenMicrophoneDataIsAvailable() {
        composeRule.onNodeWithTag("chart_mode_wave").performScrollTo().performClick()
        composeRule.onNodeWithText("开始采集后显示实时波形").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun drawerLocationActionsStayVisibleWhenScrollingTheRecords() = runBlocking {
        repeat(15) { index ->
            repository.upsertPoint(MonitoringPoint(
                id = "test-point-$index", name = "测试地点 $index", zoneCategory = "", noiseZoneCode = "",
                lightZoneCode = "", vibZoneCode = "", mapX = 0.0, mapY = 0.0, createdAt = index.toLong()
            ))
        }
        waitUntil { viewModel.uiState.value.points.size == 15 }
        composeRule.onNodeWithTag("btn_drawer").performClick()
        val addLocation = composeRule.onNodeWithTag("drawer_add_location").assertIsDisplayed()
        val top = addLocation.fetchSemanticsNode().boundsInRoot.top
        val lowest = viewModel.uiState.value.points.last().id
        composeRule.onNodeWithTag("site_item_$lowest").performScrollTo()
        addLocation.assertIsDisplayed()
        assertThat(addLocation.fetchSemanticsNode().boundsInRoot.top).isEqualTo(top)
        assertThat(composeRule.onNodeWithTag("drawer_batch_delete").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot.top).isEqualTo(top)
    }

    @Test
    fun advisorUsesExplicitAttachmentPreviewAndLocalEvaluation() = runBlocking {
        val site = "private-point-id"
        val stamp = 1_797_001_234_567L
        repository.upsertPoint(MonitoringPoint(
            id = site, name = "课程内部实验位置", zoneCategory = "", noiseZoneCode = "2",
            lightZoneCode = "", vibZoneCode = "", mapX = 0.0, mapY = 0.0, createdAt = stamp
        ))
        listOf(false, true).forEachIndexed { index, calibrated ->
            val id = "ai-record-${index + 1}"
            val pointId = if (calibrated) site else null
            val level = if (calibrated) 48.0 else 52.0
            val session = MonitoringSession(
                id = id, pollutionType = PollutionType.NOISE, source = DataSource.MANUAL, pointId = pointId,
                startTime = stamp, endTime = stamp + 30_000, durationSec = 30,
                unit = "dB(A)", minValue = level, maxValue = level, avgValue = level,
                leqValue = level, calibrated = calibrated, title = "课程内部记录${index + 1}"
            )
            val summary = Measurement(
                id = "private-measurement-$id", type = PollutionType.NOISE, value = level, unit = "dB(A)",
                timestamp = stamp + 30_000, source = DataSource.MANUAL, calibrated = calibrated,
                locationId = pointId, sessionId = id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME
            )
            repository.saveSessionWithMeasurements(session, listOf(summary))
        }
        waitUntil { viewModel.records.value.size == 2 }

        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_settings").performClick()
        composeRule.onNodeWithTag("system_settings_ai").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_token_input").performScrollTo().performTextInput(fakeInvite)
        composeRule.onNodeWithTag("ai_save_token").performScrollTo().performClick()
        waitUntil { advisor.state.value.hasCredential }
        assertThat(aiGateway.statusChecks.get()).isEqualTo(0)
        composeRule.onNodeWithTag("ai_test_connection").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_allowance").assertTextContains("19/20", substring = true)
        composeRule.onNodeWithText("完成").performScrollTo().performClick()
        composeRule.onNodeWithTag("system_settings_done").performScrollTo().performClick()
        composeRule.onNodeWithTag("nav_analysis").performClick()
        waitUntil {
            composeRule.onAllNodesWithTag("analysis_ask_ai").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("analysis_ask_ai").performScrollTo().performClick()
        waitUntil { advisor.reportStates.value["ai-record-1"]?.note != null }
        composeRule.onNodeWithTag("analysis_report_card").assertExists()
        composeRule.onNodeWithTag("record_analysis_screen").assertExists()
        assertThat(aiGateway.requests.single().records).hasSize(1)
        aiGateway.requests.clear()

        composeRule.onNodeWithTag("nav_ask").performClick()
        composeRule.onNodeWithTag("ai_pick_records").performClick()
        composeRule.onNodeWithTag("ai_choose_ai-record-1").performClick()
        composeRule.onNodeWithTag("ai_choose_ai-record-2").performClick()
        composeRule.onNodeWithTag("ai_use_records").performScrollTo().performClick()
        composeRule.onNodeWithTag("ai_question").performTextInput("解释为什么 R1 暂无法评价")
        composeRule.onNodeWithTag("ai_send").performClick()
        waitUntil { advisor.state.value.preview != null }
        assertThat(aiGateway.requests).isEmpty()

        val prepared = requireNotNull(advisor.state.value.preview).request
        assertThat(prepared.records.map { it.evaluation.status }).containsExactly("UNABLE_TO_EVALUATE", "COMPLIANT").inOrder()
        assertThat(prepared.records.map { it.mean }).containsExactly(52.0, 48.0).inOrder()
        val wire = aiJson.encodeToString(prepared)
        listOf("课程内部", "private-", "ai-record-", stamp.toString()).forEach { assertThat(wire).doesNotContain(it) }
        composeRule.onNodeWithTag("ai_confirm_send").performScrollTo().performClick()
        waitUntil { advisor.state.value.turns.size == 1 }
        assertThat(aiGateway.requests.single()).isEqualTo(prepared)
        assertThat(aiGateway.statusChecks.get()).isEqualTo(1)
        assertThat(db.monitoringSessionDao().count()).isEqualTo(2)
    }

    @Test
    fun drawerThemeToggle_persistsLightAndDarkMode() = runBlocking {
        composeRule.onNodeWithTag("btn_theme_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_theme_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_theme_toggle").performClick()
        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.isDarkTheme
        }
        assertThat(dataStore.settingsFlow.first().themeMode).isEqualTo("dark")

        composeRule.onNodeWithTag("drawer_theme_toggle").performClick()
        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.isDarkTheme
        }
        assertThat(dataStore.settingsFlow.first().themeMode).isEqualTo("light")
    }

    @Test
    fun drawer_addRenameSelectAndDeleteCustomLocation_whileKeepingRecords() = runBlocking {
        assertThat(viewModel.uiState.value.points).isEmpty()
        composeRule.onNodeWithTag("monitor_location").assertTextEquals("未选择地点")
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_panel").assertIsDisplayed()
        composeRule.onNodeWithText("外观").assertDoesNotExist()
        composeRule.onNodeWithText("常用国标参考").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_campus_map").assertDoesNotExist()

        addLocation("东侧教室", noiseZone = "1")
        waitUntil { viewModel.uiState.value.activePoint?.name == "东侧教室" }
        val first = requireNotNull(viewModel.uiState.value.activePoint)
        assertThat(first.noiseZoneCode).isEqualTo("1")
        composeRule.onNodeWithTag("site_item_${first.id}").assertIsSelected()
        composeRule.onNodeWithTag("location_edit_${first.id}").performClick()
        composeRule.onNodeWithTag("location_zone_picker").assertTextContains("1 类", substring = true)
        composeRule.onNodeWithTag("location_name_input").performTextReplacement("东侧实验室")
        composeRule.onNodeWithTag("location_save").performClick()
        waitUntil { viewModel.uiState.value.activePoint?.name == "东侧实验室" }

        addLocation("西侧试验位")
        waitUntil { viewModel.uiState.value.points.size == 2 }
        val second = viewModel.uiState.value.points.single { it.name == "西侧试验位" }
        composeRule.onNodeWithTag("site_item_${second.id}").performScrollTo().performClick()
        waitUntil { viewModel.uiState.value.activePoint?.id == second.id }
        composeRule.onNodeWithTag("monitor_location").assertTextContains("西侧试验位", substring = true)

        composeRule.runOnIdle {
            viewModel.submitManualMeasurement(PollutionType.NOISE, "42.5", "dB(A)", "LAeq", DayPeriod.DAYTIME, false)
        }
        waitUntil { viewModel.uiState.value.activeSource == DataSource.MANUAL }
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("location_delete_${second.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("location_confirm_delete").performClick()
        waitUntil { viewModel.uiState.value.points.none { it.id == second.id } }
        val measurement = db.measurementDao().getPagedFiltered(source = DataSource.MANUAL, limit = 10, offset = 0)
            .single()
        assertThat(measurement.locationId).isNull()
        assertThat(measurement.value).isWithin(0.001).of(42.5)
        assertThat(viewModel.uiState.value.activePoint).isNull()
    }

    @Test
    fun glassFactorMenuUpdatesTheIndependentAnimationForAllFiveFactors() {
        composeRule.onNodeWithTag("btn_station_sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("factor_tile_NOISE").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_demo_mode").assertDoesNotExist()
        PollutionType.entries.forEach { factor ->
            composeRule.onNodeWithTag("btn_factor_picker").performClick()
            composeRule.onNodeWithTag("factor_glass_menu").assertIsDisplayed()
            val selected = viewModel.uiState.value.activeFactor
            composeRule.onNodeWithTag("factor_menu_${selected.name}").assertIsSelected()
            composeRule.onNodeWithTag("factor_menu_${factor.name}").performClick()
            waitUntil { viewModel.uiState.value.activeFactor == factor }
            composeRule.onNodeWithTag("factor_glass_menu").assertDoesNotExist()
            composeRule.onNodeWithTag("btn_factor_picker").assertTextContains(factor.labelZh, substring = true)
            composeRule.onNodeWithTag("pollution_demo_${factor.name}").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-xhdpi")
    fun demoCanvasKeepsItsDesignAspectInLandscape() {
        val canvas = composeRule.onNodeWithTag("pollution_demo_canvas").performScrollTo()
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertThat(canvas.width / canvas.height).isWithin(0.02f).of(16f / 9f)
    }

    @Test
    fun animationPlaybackAndScrubbing_doNotChangeMonitoringOrWriteRecords() = runBlocking {
        val play = composeRule.onNodeWithTag("pollution_demo_playback").performScrollTo()
        play.assertContentDescriptionEquals("播放动画").performClick()
        play.assertContentDescriptionEquals("暂停动画")
        val progress = composeRule.onNodeWithTag("pollution_demo_progress").performScrollTo()
        progress.performSemanticsAction(SemanticsActions.SetProgress) { it(0.62f) }
        val position = progress.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertThat(position).isWithin(0.001f).of(0.62f)
        play.assertContentDescriptionEquals("播放动画")
        assertThat(viewModel.uiState.value.isMonitoring).isFalse()
        assertThat(viewModel.uiState.value.currentValue).isNull()
        assertThat(db.measurementDao().count()).isEqualTo(0)
    }

    private fun addLocation(name: String, noiseZone: String? = null) {
        composeRule.onNodeWithTag("drawer_add_location").performClick()
        composeRule.onNodeWithTag("location_name_input").performTextInput(name)
        if (noiseZone != null) {
            composeRule.onNodeWithTag("location_zone_picker").performScrollTo().performClick()
            composeRule.onNodeWithTag("location_zone_unset").assertIsSelected()
            composeRule.onNodeWithTag("location_zone_$noiseZone").performScrollTo().performClick()
            composeRule.onNodeWithTag("location_zone_choices").assertDoesNotExist()
        }
        composeRule.onNodeWithTag("location_save").performScrollTo().performClick()
        waitUntil { viewModel.uiState.value.points.any { it.name == name } && !viewModel.uiState.value.isManagingLocations }
    }

    private fun waitUntil(condition: () -> Boolean) {
        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }

    @Test
    fun hardwareMissing_keepsManualInputAvailable() {
        audioFactory.hasHardware = false
        composeRule.onNodeWithTag("btn_start_stop").performClick()
        composeRule.onNodeWithTag("fallback_banner").assertIsDisplayed()

        composeRule.onNodeWithTag("fallback_btn_manual").performScrollTo().performClick()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
        assertThat(viewModel.uiState.value.isMonitoring).isFalse()
    }

    @Test
    fun manualInputFlow_savesAndUpdatesHeroWithManualProvenance() {
        composeRule.onNodeWithTag("btn_manual_input").performClick()
        composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput("41.5")
        composeRule.onNodeWithTag("manual_save_btn").performScrollTo().performClick()

        composeRule.waitUntil(3000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.showManualInputSheet &&
                viewModel.uiState.value.currentValue == 41.5
        }
        composeRule.onNodeWithTag("hero_value").assertTextContains("41.5", substring = true)
        composeRule.onNodeWithTag("hero_provenance_badge").assertTextContains("手动", substring = true)
        composeRule.onNodeWithTag("hero_status_badge").assertTextContains("暂无法评价", substring = true)
    }

    @Test
    fun locationGroupOffersDirectZoneSelectionMultipleRecordsAndMultiExport() {
        composeRule.onNodeWithTag("btn_drawer").performClick()
        addLocation("东楼")
        waitUntil { viewModel.uiState.value.activePoint?.name == "东楼" }
        val id = requireNotNull(viewModel.uiState.value.activePoint).id
        composeRule.onNodeWithTag("site_item_$id").performScrollTo().performClick()
        composeRule.onNodeWithTag("monitor_zone_picker").performScrollTo().performClick()
        composeRule.onNodeWithTag("monitor_zone_2").performScrollTo().performClick()
        waitUntil { viewModel.uiState.value.activePoint?.noiseZoneCode == "2" }

        listOf("上午记录" to "44", "晚间记录" to "48").forEachIndexed { index, (title, value) ->
            composeRule.onNodeWithTag("btn_drawer").performClick()
            composeRule.onNodeWithTag("location_add_record_$id").performScrollTo().performClick()
            composeRule.onNodeWithTag("manual_import_excel").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("manual_record_title").performScrollTo().performTextInput(title)
            composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput(value)
            composeRule.onNodeWithTag("manual_save_btn").performScrollTo().performClick()
            waitUntil { viewModel.records.value.count { it.pointId == id } == index + 1 && !viewModel.uiState.value.isSubmittingManual }
        }
        val morning = viewModel.records.value.single { it.title == "上午记录" }
        val evening = viewModel.records.value.single { it.title == "晚间记录" }
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_record_${morning.id}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("record_edit_${morning.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("record_title_input").performTextReplacement("早间记录")
        composeRule.onNodeWithTag("record_title_save").performClick()
        waitUntil { viewModel.records.value.any { it.id == morning.id && it.title == "早间记录" } }
        composeRule.onNodeWithTag("drawer_record_${evening.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("record_analysis_screen").assertIsDisplayed()
        waitUntil {
            composeRule.onAllNodesWithTag("analysis_record_title").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("analysis_record_title").assertTextEquals("晚间记录")
        composeRule.onNodeWithTag("analysis_select_${morning.id}").performScrollTo().performClick()
        waitUntil {
            composeRule.onAllNodesWithTag("analysis_record_title").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("analysis_record_title").assertTextEquals("早间记录")

        composeRule.onNodeWithTag("nav_monitor").performClick()
        composeRule.onNodeWithTag("btn_monitor_menu").performClick()
        composeRule.onNodeWithTag("monitor_menu_export").performClick()
        composeRule.onNodeWithText("东楼 · 已选 2 条").assertIsDisplayed()
        composeRule.onNodeWithTag("export_record_${morning.id}").performClick()
        composeRule.onNodeWithText("东楼 · 已选 1 条").assertIsDisplayed()
    }

    @Test
    fun drawerBatchDeleteRemovesSelectedRecordsAcrossLocationsAndTheirSamples(): Unit = runBlocking {
        composeRule.onNodeWithTag("btn_drawer").performClick()
        addLocation("东楼")
        addLocation("西楼")
        val points = viewModel.uiState.value.points.associateBy { it.name }
        val east = requireNotNull(points["东楼"]).id
        val west = requireNotNull(points["西楼"]).id
        val records = listOf("east-remove" to east, "west-remove" to west, "west-keep" to west)
        records.forEachIndexed { index, (id, pointId) ->
            val startTime = 1000L + index * 2000L
            val value = 40.0 + index
            val session = MonitoringSession(
                id = id, pollutionType = PollutionType.NOISE, source = DataSource.MANUAL,
                pointId = pointId, startTime = startTime, endTime = startTime + 1000L, durationSec = 1,
                unit = "dB(A)", minValue = value, maxValue = value, avgValue = value, title = id
            )
            val summary = Measurement(
                id = "$id-summary", type = session.pollutionType, value = value, unit = session.unit,
                timestamp = session.endTime, source = session.source, calibrated = false,
                locationId = pointId, sessionId = id
            )
            repository.saveSessionWithMeasurements(session, listOf(
                summary, summary.copy(id = "$id-window", timestamp = startTime, isSessionSummary = false)
            ))
        }
        waitUntil { viewModel.records.value.size == 3 }
        composeRule.onNodeWithTag("drawer_batch_delete").performClick()
        composeRule.onNodeWithTag("batch_delete_record_east-remove").performClick()
        composeRule.onNodeWithTag("batch_delete_record_west-remove").performClick()
        composeRule.onNodeWithTag("batch_delete_review").performClick()
        composeRule.onNodeWithText("确认批量删除").assertIsDisplayed()
        assertThat(db.monitoringSessionDao().count()).isEqualTo(3)

        composeRule.onNodeWithTag("batch_delete_confirm").performClick()
        waitUntil {
            viewModel.records.value.map { it.id } == listOf("west-keep") &&
                !viewModel.uiState.value.isManagingLocations
        }
        composeRule.onNodeWithText("确认批量删除").assertDoesNotExist()
        assertThat(db.measurementDao().getBySessionId("east-remove")).isEmpty()
        assertThat(db.measurementDao().getBySessionId("west-remove")).isEmpty()
        assertThat(db.measurementDao().getBySessionId("west-keep")).hasSize(2)
        assertThat(viewModel.uiState.value.points.map { it.name }).containsExactly("东楼", "西楼")
    }

    @Test
    fun drawerSettingsCopiesFeedbackAndShowsDeveloper() {
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_appreciation").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_settings").performClick()
        composeRule.onNodeWithText("系统设置").assertIsDisplayed()
        composeRule.onNodeWithTag("calibration_sheet").assertDoesNotExist()
        composeRule.onNodeWithText("外观").assertDoesNotExist()
        composeRule.onNodeWithText("开发者名单").assertIsDisplayed()
        composeRule.onNodeWithText("ewpao").assertIsDisplayed()
        composeRule.onNodeWithTag("system_settings_feedback").performClick()
        composeRule.runOnIdle {
            val clipboard = composeRule.activity.getSystemService(android.content.ClipboardManager::class.java)
            assertThat(clipboard?.primaryClip?.getItemAt(0)?.text?.toString()).isEqualTo("ewpaoltf@gmail.com")
            assertThat(shadowOf(context as Application).nextStartedActivity).isNull()
        }
        composeRule.onNodeWithTag("system_settings_permissions").performClick()
        val launched = shadowOf(context as Application).nextStartedActivity
        assertThat(launched.action).isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        assertThat(launched.data?.schemeSpecificPart).isEqualTo(context.packageName)
        composeRule.onNodeWithTag("system_settings_done").performClick()
        composeRule.onNodeWithText("系统设置").assertDoesNotExist()
    }

    @Test
    fun advisorHeaderOverlaysTheScrollableMessageViewport() {
        composeRule.onNodeWithTag("nav_ask").performClick()
        val header = composeRule.onNodeWithTag("btn_advisor_new").fetchSemanticsNode().boundsInRoot
        val stream = composeRule.onNodeWithTag("chat_stream").fetchSemanticsNode().boundsInRoot
        assertThat(stream.top).isLessThan(header.top)
        assertThat(stream.bottom).isGreaterThan(header.bottom)
    }

    @Test
    fun monitorLabSavesAndAnalysisEvaluatesTheShieldedExperimentWithoutMonitoringData() {
        composeRule.onNodeWithTag("noise_lab_expand").performScrollTo().performClick()
        composeRule.onNodeWithTag("lab_barrier").performScrollTo().performClick()
        composeRule.onNodeWithTag("lab_curve").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lab_before").assertTextEquals("65.0 dB")
        composeRule.onNodeWithTag("lab_after").assertTextEquals("55.0 dB")
        composeRule.onNodeWithTag("lab_reduction").assertTextEquals("10.0 dB")
        composeRule.onNodeWithTag("lab_save").performScrollTo().performClick()
        waitUntil { noiseLab.state.value.saved && noiseLab.history.value.size == 1 }
        val saved = noiseLab.history.value.single()
        assertThat(saved.beforeValue).isEqualTo(65.0)
        assertThat(saved.afterValue).isEqualTo(55.0)
        assertThat(saved.noiseLabParameters()?.rMeters).isEqualTo(10.0)
        composeRule.onNodeWithTag("lab_review").performScrollTo().performClick()
        composeRule.onNodeWithTag("nav_analysis").assertIsSelected()
        composeRule.onNodeWithTag("noise_lab_card").assertDoesNotExist()
        composeRule.onNodeWithTag("analysis_experiment_${saved.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("experiment_evaluation_outcome").assertTextEquals("模型预测声级降低 10.0 dB")
        composeRule.onNodeWithTag("lab_after").assertTextEquals("55.0 dB")
        composeRule.onNodeWithTag("lab_curve").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_analysis_pdf").assertIsDisplayed().performClick()
        val exportIntent = shadowOf(composeRule.activity).nextStartedActivityForResult.intent
        assertThat(exportIntent.action).isEqualTo(Intent.ACTION_CREATE_DOCUMENT)
        assertThat(exportIntent.getStringExtra(Intent.EXTRA_TITLE)).startsWith("EcoSense-实验报告-噪声治理实验")
        composeRule.onNodeWithTag("analysis_mode_records").performScrollTo().performClick()
        composeRule.onNodeWithTag("experiment_evaluation_card").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_analysis_pdf").assertIsNotEnabled()
        composeRule.onNodeWithTag("analysis_mode_experiments").performClick()
        composeRule.onNodeWithTag("experiment_evaluation_outcome").assertTextEquals("模型预测声级降低 10.0 dB")
    }

    @Test
    fun locationDrawerManagesExperimentsIndependentlyAndDetachesOnLocationDeletion() {
        composeRule.onNodeWithTag("btn_drawer").performClick()
        addLocation("教学场地")
        waitUntil { viewModel.uiState.value.activePoint?.name == "教学场地" }
        val pointId = requireNotNull(viewModel.uiState.value.activePoint).id
        composeRule.onNodeWithTag("drawer_mode_experiments").performClick()
        composeRule.onNodeWithTag("location_add_experiment_$pointId").performScrollTo().performClick()
        composeRule.onNodeWithTag("lab_save").performScrollTo().performClick()
        waitUntil { noiseLab.history.value.size == 1 }
        val first = noiseLab.history.value.single()
        assertThat(first.pointId).isEqualTo(pointId)
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("experiment_edit_${first.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("experiment_title_input").performTextReplacement("屏障对照")
        composeRule.onNodeWithTag("experiment_title_save").performClick()
        waitUntil { noiseLab.history.value.single().title == "屏障对照" && !viewModel.uiState.value.isManagingLocations }
        composeRule.onNodeWithTag("drawer_experiment_${first.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("analysis_experiment_${first.id}").assertIsDisplayed()

        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("location_add_experiment_$pointId").performScrollTo().performClick()
        composeRule.onNodeWithTag("lab_save").performScrollTo().performClick()
        waitUntil { noiseLab.history.value.size == 2 }
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_mode_records").performClick()
        composeRule.onNodeWithTag("drawer_experiment_${first.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_mode_experiments").performClick()
        composeRule.onNodeWithTag("drawer_batch_delete").performClick()
        composeRule.onNodeWithTag("batch_delete_experiment_${first.id}").performClick()
        composeRule.onNodeWithTag("batch_delete_review").performClick()
        composeRule.onNodeWithTag("batch_delete_confirm").performClick()
        waitUntil { noiseLab.history.value.size == 1 && !viewModel.uiState.value.isManagingLocations }
        val remaining = noiseLab.history.value.single()
        assertThat(remaining.id).isNotEqualTo(first.id)
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("location_delete_$pointId").performScrollTo().performClick()
        composeRule.onNodeWithTag("location_confirm_delete").performClick()
        waitUntil { noiseLab.history.value.single().pointId == null }
        composeRule.onNodeWithTag("drawer_experiment_${remaining.id}").performScrollTo().assertIsDisplayed()
        assertThat(noiseLab.history.value.single().parameters).isNotEmpty()
        assertThat(viewModel.records.value).isEmpty()
    }

    @Test
    fun monitorMenuAllowsCustomCaptureDurationForNonNoiseFactors() {
        composeRule.onNodeWithTag("btn_factor_picker").performClick()
        composeRule.onNodeWithTag("factor_menu_LIGHT").performClick()
        waitUntil { viewModel.uiState.value.activeFactor == PollutionType.LIGHT }
        composeRule.onNodeWithTag("monitor_capture_duration").assertTextContains("连续采集", substring = true)
        composeRule.onNodeWithTag("btn_monitor_menu").performClick()
        composeRule.onNodeWithTag("monitor_menu_export").assertIsDisplayed()
        composeRule.onNodeWithTag("monitor_menu_sampling").performClick()
        composeRule.onNodeWithTag("calibration_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("calibration_offset_slider").assertDoesNotExist()
        composeRule.onNodeWithText("采样率").assertDoesNotExist()
        composeRule.onNodeWithText("自定义").performScrollTo().performClick()
        composeRule.onNodeWithTag("capture_custom_duration").performScrollTo().performTextInput("125")
        composeRule.onNodeWithTag("calibration_save_btn").performScrollTo().performClick()
        waitUntil { viewModel.uiState.value.targetDurationSec == 125 }
        composeRule.onNodeWithTag("monitor_capture_duration").assertTextContains("125 秒", substring = true)
    }

    @Test
    fun calibrationSheet_openToggleCalibratedAndSave_updatesSettings() = runBlocking {
        composeRule.onNodeWithTag("hero_calibration_caveat").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_calibration").performClick()
        composeRule.onNodeWithTag("calibration_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("calibration_offset_slider").assertIsDisplayed()

        composeRule.onNodeWithTag("calibration_is_calibrated_switch").performScrollTo().performClick()
        composeRule.onNodeWithText("48000 Hz").performScrollTo().performClick()
        composeRule.onNodeWithTag("calibration_save_btn").performScrollTo().performClick()

        composeRule.waitUntil(3000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.showCalibrationSheet && viewModel.uiState.value.isCalibrated
        }
        composeRule.onNodeWithTag("calibration_sheet").assertDoesNotExist()
        assertThat(viewModel.uiState.value.isCalibrated).isTrue()

        val settings = dataStore.settingsFlow.first()
        assertThat(settings.noiseIsCalibrated).isTrue()
        assertThat(settings.defaultSampleRateHz).isEqualTo(48000)
    }

    @Test
    fun manualSheetCanBeDismissedByDraggingTheHandle() {
        composeRule.onNodeWithTag("btn_manual_input").performClick()
        val handle = composeRule.onNodeWithTag("manual_input_sheet_handle")
        val originalTop = handle.fetchSemanticsNode().boundsInRoot.top
        handle.performTouchInput {
            swipe(center, center + Offset(0f, 30.dp.toPx()), durationMillis = 250)
        }
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
        assertThat(handle.fetchSemanticsNode().boundsInRoot.top).isEqualTo(originalTop)
        handle.performTouchInput {
            swipe(center, center + Offset(0f, 150.dp.toPx()), durationMillis = 220)
        }
        composeRule.onNodeWithTag("manual_input_sheet").assertDoesNotExist()
    }

    @Test
    fun calibrationHandleCanDragWithoutInterceptingTheOffsetSlider() {
        composeRule.onNodeWithTag("btn_calibration").performClick()
        val slider = composeRule.onNodeWithTag("calibration_offset_slider")
        val sliderProgress = SemanticsProperties.ProgressBarRangeInfo
        val before = slider.fetchSemanticsNode().config[sliderProgress].current
        slider.performTouchInput {
            swipe(Offset(width * 0.48f, center.y), Offset(width * 0.80f, center.y), durationMillis = 220)
        }
        assertThat(slider.fetchSemanticsNode().config[sliderProgress].current).isGreaterThan(before)
        composeRule.onNodeWithTag("calibration_sheet_handle").performTouchInput {
            swipe(center, center + Offset(0f, 150.dp.toPx()), durationMillis = 220)
        }
        composeRule.onNodeWithTag("calibration_sheet").assertDoesNotExist()
    }

    @Test
    fun manualInputSheet_rejectsNaNAndNegativeNoise_cleanlyWithoutClosing() {
        composeRule.onNodeWithTag("btn_manual_input").performClick()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()

        composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput("NaN")
        composeRule.onNodeWithTag("manual_save_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("manual_error_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()

        composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextReplacement("-10.0")
        composeRule.onNodeWithTag("manual_save_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("manual_error_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
    }

    @Test
    fun manualInputSheet_doubleTapSave_persistsSingleManualSession() = runBlocking {
        composeRule.onNodeWithTag("btn_start_stop").performClick()
        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.isMonitoring && viewModel.uiState.value.currentValue != null
        }

        composeRule.onNodeWithTag("btn_manual_input").performClick()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput("41.5")

        // Double-tap manual_save_btn in a single gesture dispatch before sheet recomposes out
        composeRule.onNodeWithTag("manual_save_btn")
            .performScrollTo()
            .performTouchInput {
                click()
                advanceEventTime(20L)
                click()
            }

        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.showManualInputSheet &&
                !viewModel.uiState.value.isSubmittingManual &&
                !viewModel.uiState.value.isMonitoring &&
                viewModel.uiState.value.activeSource == DataSource.MANUAL &&
                viewModel.uiState.value.currentValue == 41.5
        }
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)

        val manualSessions = db.monitoringSessionDao().getPagedFiltered(
            source = DataSource.MANUAL,
            limit = 20,
            offset = 0
        )
        val manualMeasurements = db.measurementDao().getPagedFiltered(
            source = DataSource.MANUAL,
            limit = 20,
            offset = 0
        )
        assertThat(manualSessions).hasSize(1)
        assertThat(manualMeasurements).hasSize(1)
        assertThat(manualMeasurements.single().value).isWithin(1e-6).of(41.5)

        // After the brief post-save guard window, normal navigation works
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_analysis").performClick()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.ANALYSIS)
    }

    @Test
    fun manualInputSheet_doubleTapSaveWithBlockedStop_absorbsSecondTapAndAllowsSubsequentNav() = runBlocking {
        val stopEnteredLatch = CountDownLatch(1)
        val stopReleaseLatch = CountDownLatch(1)
        audioFactory.onStopHook = {
            stopEnteredLatch.countDown()
            stopReleaseLatch.await(3, TimeUnit.SECONDS)
        }

        try {
            composeRule.onNodeWithTag("btn_start_stop").performClick()
            composeRule.waitUntil(5000L) {
                shadowOf(Looper.getMainLooper()).idle()
                viewModel.uiState.value.isMonitoring && viewModel.uiState.value.currentValue != null
            }

            composeRule.onNodeWithTag("btn_manual_input").performClick()
            composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput("42.0")

            composeRule.onNodeWithTag("manual_save_btn")
                .performScrollTo()
                .performTouchInput {
                    click()
                    advanceEventTime(20L)
                    click()
                }

            assertThat(stopEnteredLatch.await(3, TimeUnit.SECONDS)).isTrue()
            composeRule.onNodeWithTag("manual_input_sheet").assertDoesNotExist()
            assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)
            assertThat(viewModel.uiState.value.isSubmittingManual).isTrue()

            stopReleaseLatch.countDown()
            composeRule.waitUntil(5000L) {
                shadowOf(Looper.getMainLooper()).idle()
                !viewModel.uiState.value.showManualInputSheet &&
                    !viewModel.uiState.value.isSubmittingManual &&
                    !viewModel.uiState.value.isMonitoring &&
                    viewModel.uiState.value.activeSource == DataSource.MANUAL &&
                    viewModel.uiState.value.currentValue == 42.0
            }
            assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)

            val sensorSessions = db.monitoringSessionDao().getPagedFiltered(
                source = DataSource.SENSOR,
                limit = 20,
                offset = 0
            )
            val manualSessions = db.monitoringSessionDao().getPagedFiltered(
                source = DataSource.MANUAL,
                limit = 20,
                offset = 0
            )
            val manualMeasurements = db.measurementDao().getPagedFiltered(
                source = DataSource.MANUAL,
                limit = 20,
                offset = 0
            )
            assertThat(sensorSessions).hasSize(1)
            assertThat(manualSessions).hasSize(1)
            assertThat(manualMeasurements).hasSize(1)
            assertThat(manualMeasurements.single().value).isWithin(1e-6).of(42.0)

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("nav_analysis").performClick()
            assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.ANALYSIS)
        } finally {
            stopReleaseLatch.countDown()
            audioFactory.onStopHook = null
        }
    }

    @Test
    fun calibrationSheet_doubleTapSave_absorbsSecondTapPersistsOnceAndAllowsSubsequentNav() = runBlocking {
        composeRule.onNodeWithTag("btn_calibration").performClick()
        composeRule.onNodeWithTag("calibration_sheet").assertIsDisplayed()

        composeRule.onNodeWithTag("calibration_is_calibrated_switch").performScrollTo().performClick()
        composeRule.onNodeWithText("48000 Hz").performScrollTo().performClick()

        composeRule.onNodeWithTag("calibration_save_btn")
            .performScrollTo()
            .performTouchInput {
                click()
                advanceEventTime(20L)
                click()
            }

        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.showCalibrationSheet &&
                !viewModel.uiState.value.isSavingCalibration &&
                viewModel.uiState.value.isCalibrated &&
                viewModel.uiState.value.sampleRateHz == 48000
        }
        composeRule.onNodeWithTag("calibration_sheet").assertDoesNotExist()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)

        val settings = dataStore.settingsFlow.first()
        assertThat(settings.noiseIsCalibrated).isTrue()
        assertThat(settings.defaultSampleRateHz).isEqualTo(48000)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_analysis").performClick()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.ANALYSIS)
    }

    @Test
    fun manualInputSheet_doubleTapSaveImmediate_absorbsSecondTapPersistsOnceAndAllowsSubsequentNav() = runBlocking {
        composeRule.onNodeWithTag("btn_manual_input").performClick()
        composeRule.onNodeWithTag("manual_input_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_value_input").performScrollTo().performTextInput("43.2")

        composeRule.onNodeWithTag("manual_save_btn")
            .performScrollTo()
            .performTouchInput {
                click()
                advanceEventTime(20L)
                click()
            }

        composeRule.waitUntil(5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.showManualInputSheet &&
                !viewModel.uiState.value.isSubmittingManual &&
                viewModel.uiState.value.activeSource == DataSource.MANUAL &&
                viewModel.uiState.value.currentValue == 43.2
        }
        composeRule.onNodeWithTag("manual_input_sheet").assertDoesNotExist()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)

        val manualSessions = db.monitoringSessionDao().getPagedFiltered(
            source = DataSource.MANUAL,
            limit = 20,
            offset = 0
        )
        val manualMeasurements = db.measurementDao().getPagedFiltered(
            source = DataSource.MANUAL,
            limit = 20,
            offset = 0
        )
        assertThat(manualSessions).hasSize(1)
        assertThat(manualMeasurements).hasSize(1)
        assertThat(manualMeasurements.single().value).isWithin(1e-6).of(43.2)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_analysis").performClick()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.ANALYSIS)
    }

    @Test
    fun drawer_fastTapAfterDismiss_absorbedAndAllowsPostCooldownNav() {
        val navAnalysisCenter = composeRule.onNodeWithTag("nav_analysis").fetchSemanticsNode().boundsInRoot.center
        composeRule.onNodeWithTag("btn_drawer").performClick()
        composeRule.onNodeWithTag("drawer_panel").assertIsDisplayed()
        val drawerCloseCenter = composeRule.onNodeWithTag("drawer_close").fetchSemanticsNode().boundsInRoot.center
        composeRule.onRoot().performTouchInput {
            click(drawerCloseCenter)
            advanceEventTime(20L)
            click(navAnalysisCenter)
        }
        composeRule.onNodeWithTag("drawer_panel").assertDoesNotExist()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.MONITOR)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_analysis").performClick()
        assertThat(viewModel.uiState.value.activeTab).isEqualTo(EcoSenseTab.ANALYSIS)
    }
}
