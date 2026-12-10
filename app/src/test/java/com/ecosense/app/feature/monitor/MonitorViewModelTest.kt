package com.ecosense.app.feature.monitor

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.FakeAudioCaptureFactory
import com.ecosense.app.FakeAudioCaptureSession
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.data.exchange.XlsxWorkbook
import com.ecosense.app.insertLegacyTeachingLocations
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.sensors.AudioCaptureFactory
import com.ecosense.app.core.sensors.AudioCaptureSession
import com.ecosense.app.core.sensors.LightSensorProvider
import com.ecosense.app.core.sensors.NoiseSensorProvider
import com.ecosense.app.core.sensors.SensorProviderRegistry
import com.ecosense.app.core.sensors.TemperatureSensorProvider
import com.ecosense.app.core.sensors.VibrationSensorProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MonitorViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val mainTestDispatcher = UnconfinedTestDispatcher()
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var context: Context
    private lateinit var db: EcoSenseDatabase
    private lateinit var dataStore: SettingsDataStore
    private lateinit var repo: MonitoringRepository
    private lateinit var audioFactory: FakeAudioCaptureFactory
    private lateinit var noiseProvider: NoiseSensorProvider
    private lateinit var viewModel: MonitorViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(mainTestDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EcoSenseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rawDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { java.io.File(tempFolder.root, "vm_test_settings.preferences_pb") }
        )
        dataStore = SettingsDataStore(context, rawDataStore)
        repo = MonitoringRepository(
            database = db,
            pointDao = db.monitoringPointDao(),
            sessionDao = db.monitoringSessionDao(),
            measurementDao = db.measurementDao(),
            standardDao = db.standardDao(),
            standardsEvaluator = StandardsEvaluator(),
            appContext = context
        )
        audioFactory = FakeAudioCaptureFactory()
        noiseProvider = NoiseSensorProvider(audioFactory, ioDispatcher = Dispatchers.IO)
        viewModel = newViewModel()
    }

    private fun newViewModel(): MonitorViewModel {
        val registry = SensorProviderRegistry(
            noiseProvider = noiseProvider,
            lightProvider = LightSensorProvider(context),
            vibrationProvider = VibrationSensorProvider(context),
            temperatureProvider = TemperatureSensorProvider(context)
        )
        return MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = registry,
            currentHourProvider = { 14 }, // DAYTIME
            ioDispatcher = Dispatchers.IO,
            suggestExcelLayout = { _, candidateCount -> 0.takeIf { candidateCount > 0 } }
        )
    }

    @After
    fun teardown() = runBlocking {
        if (::viewModel.isInitialized) closeAndJoin(viewModel)
        if (::dataStoreScope.isInitialized) dataStoreScope.cancel()
        if (::db.isInitialized) db.close()
        EcoSenseDatabase.resetForTests()
        Dispatchers.resetMain()
    }

    private suspend fun closeAndJoin(vm: MonitorViewModel) {
        vm.closeForTests()
        withTimeout(5000L) { vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin() }
    }

    private suspend fun awaitReady(): MonitorUiState = withTimeout(5000L) {
        viewModel.uiState.first { it.isReady }
    }

    @Test
    fun aiExcelImportWaitsForConfirmationBeforeSavingOriginalReadings() = runBlocking {
        awaitReady()
        val file = ByteArrayOutputStream().use { output ->
            XlsxWorkbook.write(output, listOf(XlsxWorkbook.OutputSheet("仪器记录") { row ->
                row(listOf("实验 A"))
                row(listOf("采集时刻", "A计权声级 (dBA)", "限值 (dBA)"))
                row(listOf("2026/11/29 8:07", 51.2, 55))
                row(listOf("2026/11/29 8:08", 48.9, 55))
            }))
            output.toByteArray()
        }
        val title = "AI 预览测试"
        val target = ExcelImportTarget(null, PollutionType.NOISE, "dB(A)", "LAeq", title)
        viewModel.beginAiExcelImport(target) { file.inputStream() }
        val review = withTimeout(5000L) {
            viewModel.excelAiImport.first { it?.preview != null }!!
        }
        assertThat(review.guidance).contains("端侧 AI")
        assertThat(review.layout?.valueColumn).isEqualTo(1)
        assertThat(viewModel.records.value.none { it.title == title }).isTrue()

        viewModel.confirmAiExcelImport()
        val stored = withTimeout(5000L) {
            viewModel.records.first { sessions -> sessions.any { it.title == title } }.first { it.title == title }
        }
        assertThat(repo.loadRecords(listOf(stored.id)).single().rows.map { it.value })
            .containsExactly(51.2, 48.9).inOrder()
        withTimeout(5000L) { viewModel.uiState.first { !it.isTransferringRecords } }
        assertThat(viewModel.excelAiImport.value).isNull()
    }

    @Test
    fun upgradedDatabase_usesActualReadingsWhileKeepingLegacySimulationRecords() = runBlocking {
        // Make the legacy data exist before the startup observers read the fixture.
        closeAndJoin(viewModel)
        db.insertLegacyTeachingLocations()
        dataStore.setActiveSiteId("lab-3f")
        val legacy = Measurement(
            id = "old-demo-reading", type = PollutionType.NOISE, value = 52.0, unit = "dB(A)",
            timestamp = 2_000_001L, source = DataSource.SIMULATION, calibrated = false,
            locationId = null, metricSubType = "LAeq"
        )
        repo.saveMeasurement(legacy)
        repo.saveMeasurement(legacy.copy(
            id = "manual-reading", value = 41.0, timestamp = 2_000_000L, source = DataSource.MANUAL
        ))
        viewModel = newViewModel()
        val state = withTimeout(5000L) {
            viewModel.uiState.first { it.isReady && it.activeSource == DataSource.MANUAL }
        }
        assertThat(state.points).isEmpty()
        assertThat(state.activePoint).isNull()
        assertThat(state.currentValue).isEqualTo(41.0)
        assertThat(state.heroEvaluation.status).isEqualTo(EvaluationStatus.UNABLE_TO_EVALUATE)
        assertThat(repo.getPointById("lab-3f")).isNotNull()
        assertThat(db.measurementDao().getById(legacy.id)?.value).isEqualTo(52.0)
        assertThat(db.measurementDao().count()).isEqualTo(12)
    }

    @Test
    fun permissionDenied_doesNotCrash_andOffersManualEntryWithoutStartingASession() = runBlocking {
        awaitReady()
        audioFactory.hasPermission = false

        viewModel.startHardwareMonitoring()
        val afterDenied = withTimeout(3000L) {
            viewModel.uiState.first { it.requestAudioPermissionSignal > 0L }
        }
        assertThat(afterDenied.isMonitoring).isFalse()

        viewModel.onAudioPermissionResult(granted = false)
        val bannerState = withTimeout(3000L) {
            viewModel.uiState.first { it.fallbackBannerMessage != null }
        }
        assertThat(bannerState.fallbackBannerMessage).contains("手动录入")

        val sensorRowsBefore = repo.getPagedMeasurements(source = DataSource.SENSOR, limit = 50, offset = 0)
        assertThat(sensorRowsBefore).isEmpty()

        viewModel.openManualInputSheet()
        val manual = withTimeout(3000L) { viewModel.uiState.first { it.showManualInputSheet } }
        assertThat(manual.isMonitoring).isFalse()
        assertThat(db.monitoringSessionDao().getPagedFiltered(limit = 20, offset = 0)).isEmpty()
    }

    @Test
    fun liveNoiseSession_startCollectStop_preservesOneSummaryAndMeasuredWindows() = runBlocking {
        awaitReady()

        viewModel.startHardwareMonitoring()
        withTimeout(5000L) {
            viewModel.uiState.first {
                it.isMonitoring &&
                    it.activeSource == DataSource.SENSOR &&
                    it.currentValue != null &&
                    it.leqValue != null
            }
        }
        delay(150L)
        viewModel.stopMonitoring(saveSession = true)
        withTimeout(5000L) {
            viewModel.uiState.first { !it.isMonitoring }
        }
        val sessions = withTimeout(5000L) {
            var loaded = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            while (loaded.isEmpty()) {
                delay(20L)
                loaded = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            }
            loaded
        }
        assertThat(sessions).hasSize(1)
        val session = sessions.single()
        assertThat(session.source).isEqualTo(DataSource.SENSOR)
        assertThat(session.calibrated).isFalse()

        val sessionMeasurements = db.measurementDao().getBySessionId(session.id)
        val summary = sessionMeasurements.single { it.isSessionSummary }
        assertThat(summary.source).isEqualTo(DataSource.SENSOR)
        assertThat(summary.metricSubType).isEqualTo("LAeq")
        assertThat(summary.unit).isEqualTo("dB(A)")
        assertThat(sessionMeasurements.filterNot { it.isSessionSummary }).isNotEmpty()
    }

    @Test
    fun stoppedNoiseRecordShowsTheSameDistinctStatisticsAsAnalysis() = runBlocking {
        awaitReady()
        val time = 1_797_001_234_567L
        val session = MonitoringSession(
            id = "saved-noise-statistics", pollutionType = PollutionType.NOISE, source = DataSource.SENSOR,
            pointId = null, startTime = time - 3_000, endTime = time, durationSec = 3,
            unit = "dB(A)", minValue = 42.0, maxValue = 54.0, avgValue = 48.0, leqValue = 51.3,
            calibrated = true
        )
        val summary = Measurement(
            id = "saved-noise-summary", type = PollutionType.NOISE, value = 51.3, unit = "dB(A)",
            timestamp = time, locationId = null, source = DataSource.SENSOR, calibrated = true,
            sessionId = session.id, metricSubType = "LAeq", isSessionSummary = true
        )
        repo.saveSessionWithMeasurements(session, listOf(
            summary,
            summary.copy(id = "saved-noise-min", value = 42.0, timestamp = time - 3_000, isSessionSummary = false),
            summary.copy(id = "saved-noise-max", value = 54.0, timestamp = time - 1_000, isSessionSummary = false)
        ))
        val state = withTimeout(5000L) {
            viewModel.uiState.first { !it.isMonitoring && it.currentValue == summary.value && it.minValue != null }
        }
        val analysis = requireNotNull(viewModel.loadRecord(session.id)).session
        assertThat(state.minValue).isEqualTo(analysis.minValue)
        assertThat(state.maxValue).isEqualTo(analysis.maxValue)
        assertThat(state.avgValue).isEqualTo(analysis.avgValue)
        assertThat(state.leqValue).isEqualTo(analysis.leqValue)
        assertThat(state.elapsedSec).isEqualTo(analysis.durationSec)
        assertThat(state.trendSeries).containsExactly(42.0, 54.0).inOrder()
    }

    @Test
    fun continuousCapturePassesThirtySecondsAndTimedCaptureStopsAtItsOwnDeadline(): Unit = runBlocking {
        val elapsed = AtomicLong(0)
        val timedVm = MonitorViewModel(
            monitoringRepository = repo, settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(noiseProvider, LightSensorProvider(context),
                VibrationSensorProvider(context), TemperatureSensorProvider(context)),
            elapsedClockMs = elapsed::get
        )
        try {
            withTimeout(5000L) { timedVm.uiState.first { it.isReady } }
            timedVm.startHardwareMonitoring()
            withTimeout(5000L) { timedVm.uiState.first { it.isMonitoring && it.currentValue != null } }
            elapsed.set(31_000)
            mainTestDispatcher.scheduler.advanceTimeBy(251L)
            val continuous = withTimeout(5000L) { timedVm.uiState.first { it.elapsedSec >= 31 } }
            assertThat(continuous.isMonitoring).isTrue()
            timedVm.stopMonitoring()
            val saved = withTimeout(5000L) { timedVm.records.first { it.size == 1 } }.single()
            assertThat(saved.durationSec).isEqualTo(31)

            dataStore.setSamplingDefaults(44100, 2)
            withTimeout(5000L) { timedVm.uiState.first { it.targetDurationSec == 2 } }
            timedVm.startHardwareMonitoring()
            withTimeout(5000L) { timedVm.uiState.first { it.isMonitoring && it.currentValue != null } }
            elapsed.addAndGet(2000)
            mainTestDispatcher.scheduler.advanceTimeBy(251L)
            withTimeout(5000L) { timedVm.uiState.first { !it.isMonitoring } }
            val sessions = withTimeout(5000L) { timedVm.records.first { it.size == 2 } }
            assertThat(sessions.map { it.durationSec }).containsExactly(31, 2)
        } finally {
            closeAndJoin(timedVm)
        }
    }

    @Test
    fun finishingScreenCommitsCaptureAfterViewModelCancellation(): Unit = runBlocking {
        awaitReady()
        val stopStarted = CountDownLatch(1)
        val releaseStop = CountDownLatch(1)
        audioFactory.onStopHook = {
            stopStarted.countDown()
            releaseStop.await(3, TimeUnit.SECONDS)
        }
        try {
            viewModel.startHardwareMonitoring()
            withTimeout(5000L) { viewModel.uiState.first { it.isMonitoring && it.currentValue != null } }
            viewModel.finishActiveMonitoring()
            assertThat(withContext(Dispatchers.IO) { stopStarted.await(3, TimeUnit.SECONDS) }).isTrue()
            viewModel.viewModelScope.cancel()
            viewModel.closeForTests()
        } finally {
            releaseStop.countDown()
        }
        val sessions = withTimeout(5000L) {
            repo.observeSessions().first { records -> records.any { it.source == DataSource.SENSOR } }
        }
        val session = sessions.single { it.source == DataSource.SENSOR }
        val measurements = db.measurementDao().getBySessionId(session.id)
        assertThat(measurements.count { it.isSessionSummary }).isEqualTo(1)
        assertThat(measurements.any { !it.isSessionSummary }).isTrue()
    }

    @Test
    fun disablingAWeighting_producesSplRawAndUnableToEvaluate(): Unit = runBlocking {
        awaitReady()
        val sine = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.1, 44100, 8820)
        val localFactory = FakeAudioCaptureFactory {
            FakeAudioCaptureSession(
                reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                    repeat(6) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                }
            )
        }
        val vm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = NoiseSensorProvider(localFactory, ioDispatcher = Dispatchers.IO),
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) {
                vm.uiState.first { it.isReady }
            }

            vm.setAWeightingEnabled(false)
            withTimeout(3000L) {
                vm.uiState.first { !it.aWeightingEnabled }
            }

            vm.startHardwareMonitoring()
            val rawLiveState = withTimeout(5000L) {
                vm.uiState.first { it.isMonitoring && it.currentValue != null && it.currentUnit == "dB" }
            }
            assertThat(rawLiveState.heroEvaluation.status).isEqualTo(EvaluationStatus.UNABLE_TO_EVALUATE)
            assertThat(rawLiveState.heroEvaluation.reason).contains("暂无法评价")

            vm.stopMonitoring(saveSession = true)
            withTimeout(5000L) {
                vm.uiState.first { !it.isMonitoring }
            }
        } finally {
            closeAndJoin(vm)
        }
    }

    @Test
    fun manualInputAndCalibrationSave_persistToRoomAndDataStore() = runBlocking {
        awaitReady()
        viewModel.saveLocation(null, "手工测量试验地点") {}
        val location = withTimeout(5000L) {
            viewModel.uiState.first { it.activePoint != null && !it.isManagingLocations }
        }
        viewModel.setNoiseZone(requireNotNull(location.activePoint).id, "1")
        withTimeout(5000L) {
            viewModel.uiState.first { it.activePoint?.noiseZoneCode == "1" && !it.isManagingLocations }
        }

        viewModel.submitManualMeasurement(
            type = PollutionType.NOISE,
            rawValueText = "41.5",
            unit = "dB(A)",
            metricSubType = "LAeq",
            dayPeriod = DayPeriod.DAYTIME,
            calibrated = true
        )
        val manualState = withTimeout(5000L) {
            viewModel.uiState.first { it.activeSource == DataSource.MANUAL && it.currentValue == 41.5 }
        }
        assertThat(manualState.heroEvaluation.status).isEqualTo(EvaluationStatus.COMPLIANT)
        assertThat(manualState.heroEvaluation.caveat).isNull()

        val savedManual = repo.getPagedMeasurements(source = DataSource.MANUAL, limit = 10, offset = 0)
        assertThat(savedManual).hasSize(1)
        assertThat(savedManual.single().value).isWithin(1e-6).of(41.5)

        viewModel.saveCalibrationSettings(
            offsetDb = 94.5,
            isCalibrated = true,
            aWeightingEnabled = true,
            sampleRateHz = 48000,
            durationSec = 60
        )
        val calState = withTimeout(5000L) {
            viewModel.uiState.first { it.isCalibrated && it.calibrationOffsetDb == 94.5 }
        }
        assertThat(calState.sampleRateHz).isEqualTo(48000)
        assertThat(calState.targetDurationSec).isEqualTo(60)
        val settings = dataStore.settingsFlow.first()
        assertThat(settings.noiseIsCalibrated).isTrue()
        assertThat(settings.noiseCalibrationOffsetDb).isWithin(1e-6).of(94.5)
        assertThat(settings.defaultSampleRateHz).isEqualTo(48000)
        assertThat(settings.defaultMeasureDurationSec).isEqualTo(60)
    }

    @Test
    fun zeroSampleSecondSessionStop_doesNotPersistGhostDuplicateSession() = runBlocking {
        awaitReady()

        // Session 1: collects samples and persists 1 session
        viewModel.startHardwareMonitoring()
        withTimeout(5000L) {
            viewModel.uiState.first { it.isMonitoring && it.currentValue != null }
        }
        viewModel.stopMonitoring(saveSession = true)
        withTimeout(5000L) {
            viewModel.uiState.first { !it.isMonitoring }
        }
        withTimeout(5000L) {
            while (db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0).isEmpty()) {
                delay(20L)
            }
        }

        // Session 2: use a slow/zero-read provider, then immediately stop before any sample emits
        var emitZero = true
        val sine = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.05, 44100, 4410)
        val hybridFactory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
                if (emitZero) {
                    return object : AudioCaptureSession {
                        override val audioSourceName: String = "UNPROCESSED"
                        override val isUnprocessed: Boolean = true
                        override val actualSampleRateHz: Int = 44100
                        override fun startRecording() = Unit
                        override fun read(buffer: ShortArray, offset: Int, size: Int): Int = 0
                        override fun stop() = Unit
                        override fun release() = Unit
                    }
                }
                return FakeAudioCaptureSession(
                    reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                        repeat(10) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                    }
                )
            }
        }
        val hybridVm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = NoiseSensorProvider(hybridFactory, ioDispatcher = Dispatchers.IO),
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) { hybridVm.uiState.first { it.isReady } }
            // Session A on hybridVm produces 1 real session
            emitZero = false
            hybridVm.startHardwareMonitoring()
            withTimeout(5000L) { hybridVm.uiState.first { it.isMonitoring && it.currentValue != null } }
            hybridVm.stopMonitoring(saveSession = true)
            withTimeout(5000L) { hybridVm.uiState.first { !it.isMonitoring } }
            val afterSessionA = withTimeout(5000L) {
                var list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
                while (list.size < 2) {
                    delay(20L)
                    list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
                }
                list
            }
            assertThat(afterSessionA).hasSize(2)

            // Session B emits 0 samples and is stopped immediately -> must NOT create a ghost 3rd session
            emitZero = true
            hybridVm.startHardwareMonitoring()
            hybridVm.stopMonitoring(saveSession = true)
            delay(200L)
            val afterZeroStop = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            assertThat(afterZeroStop).hasSize(2)
        } finally {
            closeAndJoin(hybridVm)
        }
    }

    @Test
    fun toggleDayPeriodAndNighttimeHour_updateIdleHeroEvaluationToNighttimeLimits() = runBlocking {
        awaitReady()
        viewModel.saveLocation(null, "声环境试验地点") {}
        val location = withTimeout(5000L) {
            viewModel.uiState.first { it.activePoint != null && !it.isManagingLocations }
        }
        viewModel.setNoiseZone(requireNotNull(location.activePoint).id, "1")
        withTimeout(5000L) {
            viewModel.uiState.first { it.activePoint?.noiseZoneCode == "1" && !it.isManagingLocations }
        }
        viewModel.submitManualMeasurement(
            type = PollutionType.NOISE,
            rawValueText = "48.2",
            unit = "dB(A)",
            metricSubType = "LAeq",
            dayPeriod = DayPeriod.DAYTIME,
            calibrated = true
        )
        val dayState = withTimeout(5000L) {
            viewModel.uiState.first { it.heroEvaluation.limitMax == 55.0 }
        }
        assertThat(dayState.dayPeriod).isEqualTo(DayPeriod.DAYTIME)
        assertThat(dayState.heroEvaluation.status).isEqualTo(EvaluationStatus.WARNING)
        assertThat(dayState.heroEvaluation.limitMax).isWithin(1e-6).of(55.0)

        viewModel.toggleDayPeriod()
        val toggledNight = withTimeout(3000L) {
            viewModel.uiState.first {
                it.dayPeriod == DayPeriod.NIGHTTIME &&
                    it.heroEvaluation.status == EvaluationStatus.EXCEEDED
            }
        }
        assertThat(toggledNight.heroEvaluation.limitMax).isWithin(1e-6).of(45.0)
        assertThat(toggledNight.heroEvaluation.standardId).isEqualTo("GB3096-2008_1_NIGHT")

        // Automatic 23:00 nighttime
        val nightVm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = NoiseSensorProvider(audioFactory, ioDispatcher = Dispatchers.IO),
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 23 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            val autoNight = withTimeout(5000L) {
                nightVm.uiState.first { it.isReady }
            }
            assertThat(autoNight.dayPeriod).isEqualTo(DayPeriod.NIGHTTIME)
            assertThat(autoNight.heroEvaluation.status).isEqualTo(EvaluationStatus.EXCEEDED)
            assertThat(autoNight.heroEvaluation.limitMax).isWithin(1e-6).of(45.0)
        } finally {
            closeAndJoin(nightVm)
        }
    }

    @Test
    fun nonFiniteInputsAndNegativeManualNoise_areRejectedSafelyWithoutCrashing() = runBlocking {
        val initial = awaitReady()

        viewModel.updateControlDistance(Double.NaN)
        viewModel.updateControlDistance(Double.POSITIVE_INFINITY)
        assertThat(viewModel.uiState.value.controlDistanceMeters)
            .isWithin(1e-6).of(initial.controlDistanceMeters)

        viewModel.saveCalibrationSettings(Double.NaN, true, true, 44100, 30)
        viewModel.previewThresholds(Double.NaN, 25.0)
        viewModel.updateThresholds(Double.NaN, 25.0)
        viewModel.updateThresholds(55.0, Double.NEGATIVE_INFINITY)

        viewModel.submitManualMeasurement(
            type = PollutionType.NOISE,
            rawValueText = "-50.0",
            unit = "dB(A)",
            metricSubType = "LAeq",
            dayPeriod = DayPeriod.DAYTIME,
            calibrated = true
        )
        viewModel.submitManualMeasurement(
            type = PollutionType.ELECTROMAGNETIC,
            rawValueText = "10.0",
            unit = "V/m",
            metricSubType = "EMF_E",
            dayPeriod = DayPeriod.DAYTIME,
            calibrated = true,
            frequencyBandHz = Double.NaN
        )
        delay(150L)

        val manualSaved = repo.getPagedMeasurements(source = DataSource.MANUAL, limit = 10, offset = 0)
        assertThat(manualSaved).isEmpty()
        val settings = dataStore.settingsFlow.first()
        assertThat(settings.noiseCalibrationOffsetDb).isWithin(1e-6).of(90.0)
        assertThat(settings.noiseWarningThresholdDb).isWithin(1e-6).of(55.0)
    }

    @Test
    fun tab2Controls_updateThresholdsPreviewAndPersist_togglePolicies_andComputeAttenuation() = runBlocking {
        awaitReady()

        // Live preview updates UI state without writing DataStore
        viewModel.previewThresholds(48.0, 20.0)
        val previewState = withTimeout(3000L) {
            viewModel.uiState.first { it.noiseWarningThresholdDb == 48.0 && it.lightWarningThresholdLx == 20.0 }
        }
        assertThat(previewState.noiseWarningThresholdDb).isWithin(1e-6).of(48.0)
        assertThat(dataStore.settingsFlow.first().noiseWarningThresholdDb).isWithin(1e-6).of(55.0)

        // Commit persists to DataStore
        val persistedThresholds = withTimeout(3000L) {
            val sub = async(start = CoroutineStart.UNDISPATCHED) {
                dataStore.settingsFlow.first {
                    it.noiseWarningThresholdDb == 48.0 && it.lightWarningThresholdLx == 20.0
                }
            }
            viewModel.updateThresholds(48.0, 20.0)
            sub.await()
        }
        assertThat(persistedThresholds.noiseWarningThresholdDb).isWithin(1e-6).of(48.0)
        assertThat(persistedThresholds.lightWarningThresholdLx).isWithin(1e-6).of(20.0)

        val persistedPolicy = withTimeout(3000L) {
            val sub = async(start = CoroutineStart.UNDISPATCHED) {
                dataStore.settingsFlow.first { !it.policyNightStrict }
            }
            viewModel.togglePolicy("night", false)
            sub.await()
        }
        assertThat(persistedPolicy.policyNightStrict).isFalse()

        viewModel.updateControlDistance(1.0)
        assertThat(viewModel.uiState.value.controlAttenuationDb).isWithin(1e-6).of(0.0)
        viewModel.updateControlDistance(10.0)
        assertThat(viewModel.uiState.value.controlAttenuationDb).isWithin(1e-6).of(-20.0)
    }

    @Test
    fun selectFactorImmediatelyAfterStartHardwareMonitoring_stopsCaptureAndPreventsCrossFactorBleed(): Unit = runBlocking {
        val queuedExecutor = Executors.newSingleThreadExecutor()
        val queuedMain = queuedExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(queuedMain)
        val noiseProvider = NoiseSensorProvider(audioFactory, ioDispatcher = Dispatchers.IO)
        val queuedVm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = noiseProvider,
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) {
                queuedVm.uiState.first { it.isReady }
            }

            withContext(queuedMain) {
                queuedVm.startHardwareMonitoring()
                queuedVm.selectFactor(PollutionType.LIGHT)
            }
            delay(300L)

            val settled = queuedVm.uiState.value
            assertThat(settled.activeFactor).isEqualTo(PollutionType.LIGHT)
            assertThat(settled.isMonitoring).isFalse()
            assertThat(settled.currentUnit).isNotEqualTo("dB(A)")
            assertThat(noiseProvider.hasActiveJobForTests()).isFalse()

            // Rapid double-tap startOrStopMonitoring on the same Main turn must also stop cleanly
            withContext(queuedMain) {
                queuedVm.selectFactor(PollutionType.NOISE)
                queuedVm.startOrStopMonitoring()
                queuedVm.startOrStopMonitoring()
            }
            delay(300L)
            assertThat(queuedVm.uiState.value.isMonitoring).isFalse()
            assertThat(noiseProvider.hasActiveJobForTests()).isFalse()
        } finally {
            withContext(queuedMain) {
                closeAndJoin(queuedVm)
            }
            Dispatchers.setMain(mainTestDispatcher)
            queuedMain.close()
            queuedExecutor.shutdownNow()
        }
    }

    @Test
    fun normalFlowCompletionOnReadError_resetsLiveState_withoutBreakingZeroSampleOrTokenGuards(): Unit = runBlocking {
        awaitReady()
        val sine = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.1, 44100, 8820)
        val sessionIndex = AtomicInteger(0)
        val session1ReleaseLatch = CountDownLatch(1)
        val session1StartedLatch = CountDownLatch(1)

        val factory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
                return when (sessionIndex.incrementAndGet()) {
                    1 -> FakeAudioCaptureSession(
                        reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                            add(FakeAudioCaptureSession.ReadResult.ErrorCode(-3))
                        }
                    )
                    2 -> FakeAudioCaptureSession(
                        reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                            repeat(4) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                            add(FakeAudioCaptureSession.ReadResult.ErrorCode(-6))
                        }
                    )
                    3 -> object : AudioCaptureSession {
                        override val audioSourceName: String = "UNPROCESSED"
                        override val isUnprocessed: Boolean = true
                        override val actualSampleRateHz: Int = 44100
                        override fun startRecording() {
                            session1StartedLatch.countDown()
                        }
                        override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
                            session1ReleaseLatch.await(3, TimeUnit.SECONDS)
                            return -3
                        }
                        override fun stop() = Unit
                        override fun release() = Unit
                    }
                    else -> FakeAudioCaptureSession(
                        reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                            repeat(6) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                        }
                    )
                }
            }
        }

        val noiseProvider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.IO)
        val vm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = noiseProvider,
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) { vm.uiState.first { it.isReady } }

            // 1) Zero-sample read() < 0 completes normally: must reset isMonitoring=false and persist 0 sessions
            vm.startHardwareMonitoring()
            withTimeout(3000L) {
                while (noiseProvider.hasActiveJobForTests() || vm.uiState.value.isMonitoring) {
                    delay(20L)
                }
            }
            assertThat(vm.uiState.value.isMonitoring).isFalse()
            assertThat(db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0))
                .isEmpty()

            // 2) Sampled stream ending on read() < 0 (-6): must reset isMonitoring=false and save 1 session
            vm.startHardwareMonitoring()
            val savedAfterError = withTimeout(5000L) {
                var list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
                while (list.isEmpty() || vm.uiState.value.isMonitoring || noiseProvider.hasActiveJobForTests()) {
                    delay(20L)
                    list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
                }
                list
            }
            assertThat(savedAfterError).hasSize(1)
            assertThat(vm.uiState.value.isMonitoring).isFalse()

            // 3) Old session returning -3 after rapid stop -> start must NOT kill new session (token guard)
            vm.startHardwareMonitoring()
            assertThat(session1StartedLatch.await(3, TimeUnit.SECONDS)).isTrue()
            vm.stopMonitoring(saveSession = true)
            vm.startHardwareMonitoring()
            session1ReleaseLatch.countDown()

            val activeSession2 = withTimeout(5000L) {
                vm.uiState.first { it.isMonitoring && it.currentValue != null }
            }
            delay(150L)
            assertThat(vm.uiState.value.isMonitoring).isTrue()
            assertThat(activeSession2.currentValue).isNotNull()

            vm.stopMonitoring(saveSession = true)
            withTimeout(3000L) { vm.uiState.first { !it.isMonitoring } }
        } finally {
            session1ReleaseLatch.countDown()
            closeAndJoin(vm)
        }
    }

    @Test
    fun submitManualMeasurement_whileMonitoringActive_rejectsInvalidWithoutStopping_andStopsCaptureOnValidSubmission(): Unit = runBlocking {
        awaitReady()

        viewModel.startHardwareMonitoring()
        withTimeout(5000L) {
            viewModel.uiState.first {
                it.isMonitoring &&
                    it.activeSource == DataSource.SENSOR &&
                    it.currentValue != null
            }
        }
        assertThat(noiseProvider.hasActiveJobForTests()).isTrue()

        // Invalid input must reject cleanly without stopping active hardware monitoring
        viewModel.submitManualMeasurement(
            type = PollutionType.LIGHT,
            rawValueText = "NaN",
            unit = "lx",
            metricSubType = "ILLUMINANCE_V",
            dayPeriod = DayPeriod.PRE_CURFEW,
            calibrated = true,
            isVerticalWindowPlane = true
        )
        delay(100L)
        assertThat(viewModel.uiState.value.isMonitoring).isTrue()
        assertThat(viewModel.uiState.value.activeFactor).isEqualTo(PollutionType.NOISE)
        assertThat(noiseProvider.hasActiveJobForTests()).isTrue()
        assertThat(repo.getPagedMeasurements(source = DataSource.MANUAL, limit = 10, offset = 0)).isEmpty()

        // Valid manual submission on another factor must stop active capture cleanly and persist both
        viewModel.submitManualMeasurement(
            type = PollutionType.LIGHT,
            rawValueText = "18.0",
            unit = "lx",
            metricSubType = "ILLUMINANCE_V",
            dayPeriod = DayPeriod.PRE_CURFEW,
            calibrated = true,
            isVerticalWindowPlane = true
        )
        val settled = withTimeout(5000L) {
            viewModel.uiState.first {
                it.activeFactor == PollutionType.LIGHT &&
                    !it.isMonitoring &&
                    it.activeSource == DataSource.MANUAL &&
                    it.currentUnit == "lx" &&
                    it.currentValue == 18.0
            }
        }
        withTimeout(3000L) {
            while (noiseProvider.hasActiveJobForTests()) {
                delay(20L)
            }
        }

        assertThat(settled.activeFactor).isEqualTo(PollutionType.LIGHT)
        assertThat(settled.isMonitoring).isFalse()
        assertThat(settled.currentUnit).isEqualTo("lx")
        assertThat(noiseProvider.hasActiveJobForTests()).isFalse()

        val savedSensorSessions = withTimeout(3000L) {
            var list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            while (list.isEmpty()) {
                delay(20L)
                list = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            }
            list
        }
        assertThat(savedSensorSessions).hasSize(1)
        assertThat(savedSensorSessions.single().pollutionType).isEqualTo(PollutionType.NOISE)

        val savedManualMeasurements = repo.getPagedMeasurements(source = DataSource.MANUAL, limit = 10, offset = 0)
        assertThat(savedManualMeasurements).hasSize(1)
        assertThat(savedManualMeasurements.single().type).isEqualTo(PollutionType.LIGHT)
        assertThat(savedManualMeasurements.single().value).isWithin(1e-6).of(18.0)
        assertThat(savedManualMeasurements.single().unit).isEqualTo("lx")
        assertThat(savedManualMeasurements.single().isVerticalWindowPlane).isTrue()
    }

    @Test
    fun submitManualMeasurement_doubleCallWhileStopSuspended_persistsSingleManualSessionAndAllowsSubsequent(): Unit = runBlocking {
        val queuedExecutor = Executors.newSingleThreadExecutor()
        val queuedMain = queuedExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(queuedMain)
        val sine = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.05, 44100, 4410)
        val stopEnteredLatch = CountDownLatch(1)
        val stopReleaseLatch = CountDownLatch(1)

        val blockingFactory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
                val delegate = FakeAudioCaptureSession(
                    reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                        repeat(12) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                    }
                )
                return object : AudioCaptureSession by delegate {
                    override fun stop() {
                        delegate.stop()
                        stopEnteredLatch.countDown()
                        stopReleaseLatch.await(3, TimeUnit.SECONDS)
                    }
                }
            }
        }

        val localNoiseProvider = NoiseSensorProvider(blockingFactory, ioDispatcher = Dispatchers.IO)
        val vm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = localNoiseProvider,
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) { vm.uiState.first { it.isReady } }
            withContext(queuedMain) { vm.startHardwareMonitoring() }
            withTimeout(5000L) {
                vm.uiState.first { it.isMonitoring && it.currentValue != null }
            }

            withContext(queuedMain) {
                vm.openManualInputSheet()
                assertThat(vm.uiState.value.showManualInputSheet).isTrue()

                // First call stops NOISE and queues pendingStopJob + manualSubmitJob
                vm.submitManualMeasurement(
                    type = PollutionType.LIGHT,
                    rawValueText = "18.0",
                    unit = "lx",
                    metricSubType = "ILLUMINANCE_V",
                    dayPeriod = DayPeriod.PRE_CURFEW,
                    calibrated = true,
                    isVerticalWindowPlane = true
                )
            }
            assertThat(stopEnteredLatch.await(3, TimeUnit.SECONDS)).isTrue()
            assertThat(vm.uiState.value.showManualInputSheet).isFalse()
            assertThat(vm.uiState.value.isSubmittingManual).isTrue()

            // Re-opening sheet or double-submitting while stop() / save is in flight must be rejected cleanly
            vm.openManualInputSheet()
            assertThat(vm.uiState.value.showManualInputSheet).isFalse()
            vm.submitManualMeasurement(
                type = PollutionType.LIGHT,
                rawValueText = "18.0",
                unit = "lx",
                metricSubType = "ILLUMINANCE_V",
                dayPeriod = DayPeriod.PRE_CURFEW,
                calibrated = true,
                isVerticalWindowPlane = true
            )

            stopReleaseLatch.countDown()
            val settled = withTimeout(5000L) {
                vm.uiState.first {
                    !it.isSubmittingManual &&
                        it.activeFactor == PollutionType.LIGHT &&
                        !it.isMonitoring &&
                        it.activeSource == DataSource.MANUAL &&
                        it.currentValue == 18.0
                }
            }
            assertThat(settled.showManualInputSheet).isFalse()
            assertThat(localNoiseProvider.hasActiveJobForTests()).isFalse()

            val sensorSessions = db.monitoringSessionDao().getPagedFiltered(source = DataSource.SENSOR, limit = 20, offset = 0)
            assertThat(sensorSessions).hasSize(1)
            val manualSessions = db.monitoringSessionDao().getPagedFiltered(source = DataSource.MANUAL, limit = 20, offset = 0)
            assertThat(manualSessions).hasSize(1)
            val manualMeas = db.measurementDao().getPagedFiltered(source = DataSource.MANUAL, limit = 20, offset = 0)
            assertThat(manualMeas).hasSize(1)

            // Subsequent sequential submission works once in-flight guard resets
            withContext(queuedMain) {
                vm.submitManualMeasurement(
                    type = PollutionType.LIGHT,
                    rawValueText = "22.5",
                    unit = "lx",
                    metricSubType = "ILLUMINANCE_V",
                    dayPeriod = DayPeriod.PRE_CURFEW,
                    calibrated = true,
                    isVerticalWindowPlane = true
                )
            }
            withTimeout(5000L) {
                vm.uiState.first { !it.isSubmittingManual && it.currentValue == 22.5 }
            }
            assertThat(db.monitoringSessionDao().getPagedFiltered(source = DataSource.MANUAL, limit = 20, offset = 0))
                .hasSize(2)
            assertThat(db.measurementDao().getPagedFiltered(source = DataSource.MANUAL, limit = 20, offset = 0))
                .hasSize(2)
        } finally {
            stopReleaseLatch.countDown()
            withContext(queuedMain) { closeAndJoin(vm) }
            Dispatchers.setMain(mainTestDispatcher)
            queuedMain.close()
            queuedExecutor.shutdownNow()
        }
    }

    @Test
    fun submitManualMeasurement_concurrentStartOrStopAndSelectFactorDuringSuspendedJoin_noOrphanedCaptureOrOverwrite(): Unit = runBlocking {
        val queuedExecutor = Executors.newSingleThreadExecutor()
        val queuedMain = queuedExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(queuedMain)
        val sine = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.05, 44100, 4410)
        val stopIndex = AtomicInteger(0)
        val stop1Entered = CountDownLatch(1)
        val stop1Release = CountDownLatch(1)
        val stop2Entered = CountDownLatch(1)
        val stop2Release = CountDownLatch(1)

        val blockingFactory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
                val idx = stopIndex.incrementAndGet()
                val delegate = FakeAudioCaptureSession(
                    reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                        repeat(12) { add(FakeAudioCaptureSession.ReadResult.Samples(sine)) }
                    }
                )
                return object : AudioCaptureSession by delegate {
                    override fun stop() {
                        delegate.stop()
                        if (idx == 1) {
                            stop1Entered.countDown()
                            stop1Release.await(3, TimeUnit.SECONDS)
                        } else if (idx == 2) {
                            stop2Entered.countDown()
                            stop2Release.await(3, TimeUnit.SECONDS)
                        }
                    }
                }
            }
        }

        val localNoiseProvider = NoiseSensorProvider(blockingFactory, ioDispatcher = Dispatchers.IO)
        val vm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = localNoiseProvider,
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) { vm.uiState.first { it.isReady } }

            // Subcase A: startOrStopMonitoring() during suspended submitManualMeasurement(LIGHT) must not orphan NOISE
            withContext(queuedMain) { vm.startHardwareMonitoring() }
            withTimeout(5000L) { vm.uiState.first { it.isMonitoring && it.currentValue != null } }
            withContext(queuedMain) {
                vm.submitManualMeasurement(
                    type = PollutionType.LIGHT,
                    rawValueText = "18.0",
                    unit = "lx",
                    metricSubType = "ILLUMINANCE_V",
                    dayPeriod = DayPeriod.PRE_CURFEW,
                    calibrated = true,
                    isVerticalWindowPlane = true
                )
            }
            assertThat(stop1Entered.await(3, TimeUnit.SECONDS)).isTrue()
            vm.startOrStopMonitoring()
            stop1Release.countDown()

            withTimeout(5000L) {
                vm.uiState.first {
                    !it.isSubmittingManual &&
                        it.activeFactor == PollutionType.LIGHT &&
                        it.currentValue == 18.0
                }
            }
            assertThat(vm.uiState.value.activeFactor).isEqualTo(PollutionType.LIGHT)
            assertThat(vm.uiState.value.isMonitoring).isFalse()
            assertThat(localNoiseProvider.hasActiveJobForTests()).isFalse()

            // Subcase B: selectFactor(THERMAL) during suspended submitManualMeasurement(LIGHT) must be preserved
            withContext(queuedMain) {
                vm.selectFactor(PollutionType.NOISE)
                vm.startHardwareMonitoring()
            }
            withTimeout(5000L) { vm.uiState.first { it.isMonitoring && it.currentValue != null } }
            withContext(queuedMain) {
                vm.submitManualMeasurement(
                    type = PollutionType.LIGHT,
                    rawValueText = "19.5",
                    unit = "lx",
                    metricSubType = "ILLUMINANCE_V",
                    dayPeriod = DayPeriod.PRE_CURFEW,
                    calibrated = true,
                    isVerticalWindowPlane = true
                )
            }
            assertThat(stop2Entered.await(3, TimeUnit.SECONDS)).isTrue()
            vm.selectFactor(PollutionType.THERMAL)
            stop2Release.countDown()

            withTimeout(5000L) {
                vm.uiState.first {
                    !it.isSubmittingManual &&
                        it.activeFactor == PollutionType.THERMAL &&
                        db.monitoringSessionDao().getPagedFiltered(source = DataSource.MANUAL, limit = 20, offset = 0).size == 2
                }
            }
            delay(100L)
            assertThat(vm.uiState.value.activeFactor).isEqualTo(PollutionType.THERMAL)
            assertThat(vm.uiState.value.isMonitoring).isFalse()
            assertThat(localNoiseProvider.hasActiveJobForTests()).isFalse()
        } finally {
            stop1Release.countDown()
            stop2Release.countDown()
            withContext(queuedMain) { closeAndJoin(vm) }
            Dispatchers.setMain(mainTestDispatcher)
            queuedMain.close()
            queuedExecutor.shutdownNow()
        }
    }

    @Test
    fun saveCalibrationSettings_doubleSubmit_closesSheetImmediatelyAndPersistsOnce(): Unit = runBlocking {
        val queuedExecutor = Executors.newSingleThreadExecutor()
        val queuedMain = queuedExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(queuedMain)
        val queuedVm = MonitorViewModel(
            monitoringRepository = repo,
            settingsDataStore = dataStore,
            sensorRegistry = SensorProviderRegistry(
                noiseProvider = NoiseSensorProvider(audioFactory, ioDispatcher = Dispatchers.IO),
                lightProvider = LightSensorProvider(context),
                vibrationProvider = VibrationSensorProvider(context),
                temperatureProvider = TemperatureSensorProvider(context)
            ),
            currentHourProvider = { 14 },
            ioDispatcher = Dispatchers.IO
        )
        try {
            withTimeout(5000L) { queuedVm.uiState.first { it.isReady } }

            withContext(queuedMain) {
                queuedVm.openCalibrationSheet()
                assertThat(queuedVm.uiState.value.showCalibrationSheet).isTrue()

                queuedVm.saveCalibrationSettings(
                    offsetDb = 95.0,
                    isCalibrated = true,
                    aWeightingEnabled = true,
                    sampleRateHz = 48000,
                    durationSec = 60
                )
                assertThat(queuedVm.uiState.value.showCalibrationSheet).isFalse()

                // Rapid second call on same Main turn is ignored while first save is in flight
                queuedVm.saveCalibrationSettings(
                    offsetDb = 82.0,
                    isCalibrated = false,
                    aWeightingEnabled = false,
                    sampleRateHz = 16000,
                    durationSec = 10
                )
            }

            withTimeout(3000L) {
                queuedVm.uiState.first {
                    !it.isSavingCalibration &&
                        it.isCalibrated &&
                        it.calibrationOffsetDb == 95.0 &&
                        it.sampleRateHz == 48000
                }
            }
            val settings = dataStore.settingsFlow.first()
            assertThat(settings.noiseCalibrationOffsetDb).isWithin(1e-6).of(95.0)
            assertThat(settings.noiseIsCalibrated).isTrue()
            assertThat(settings.defaultSampleRateHz).isEqualTo(48000)

            // Subsequent sequential save still works cleanly
            queuedVm.saveCalibrationSettings(
                offsetDb = 91.0,
                isCalibrated = true,
                aWeightingEnabled = true,
                sampleRateHz = 44100,
                durationSec = 30
            )
            withTimeout(3000L) {
                queuedVm.uiState.first { !it.isSavingCalibration && it.calibrationOffsetDb == 91.0 }
            }
        } finally {
            withContext(queuedMain) { closeAndJoin(queuedVm) }
            Dispatchers.setMain(mainTestDispatcher)
            queuedMain.close()
            queuedExecutor.shutdownNow()
        }
    }
}
