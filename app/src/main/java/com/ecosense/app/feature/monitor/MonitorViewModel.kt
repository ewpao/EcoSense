package com.ecosense.app.feature.monitor

import android.Manifest
import android.content.Context
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosense.app.core.data.exchange.CourseExport
import com.ecosense.app.core.data.exchange.ExportFormat
import com.ecosense.app.core.data.exchange.ExcelAiPreview
import com.ecosense.app.core.data.exchange.ExcelAiWorkbook
import com.ecosense.app.core.data.exchange.ExcelImportLayout
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.data.exchange.MonitoringExcel
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.preferences.MAX_CAPTURE_DURATION_SEC
import com.ecosense.app.core.data.preferences.UserSettings
import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.LIGHT_ZONE_LABELS
import com.ecosense.app.core.model.LIGHT_ZONE_NOTE
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.NOISE_ZONE_CODES
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.recordsAt
import com.ecosense.app.core.physics.CampusCoordinate
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.sensors.SamplingConfig
import com.ecosense.app.core.sensors.SensorCapability
import com.ecosense.app.core.sensors.SensorProvider
import com.ecosense.app.core.sensors.SensorProviderRegistry
import com.ecosense.app.core.sensors.SensorReadingEvent
import com.ecosense.app.feature.advisor.AnalysisNote
import com.ecosense.app.feature.advisor.ReferenceArticle
import com.ecosense.app.ui.shell.EcoSenseTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal data class ExcelAiImportState(
    val workbook: ExcelAiWorkbook? = null,
    val layout: ExcelImportLayout? = null,
    val preview: ExcelAiPreview? = null,
    val working: Boolean = true,
    val guidance: String? = null,
    val error: String? = null
)

class MonitorViewModel(
    private val monitoringRepository: MonitoringRepository,
    private val settingsDataStore: SettingsDataStore,
    private val sensorRegistry: SensorProviderRegistry,
    private val currentHourProvider: () -> Int = { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val elapsedClockMs: () -> Long = SystemClock::elapsedRealtime,
    private val suggestExcelLayout: suspend (String, Int) -> Int? = { _, _ -> null }
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MonitorUiState(
            chatMessages = initialAdvisorMessages(),
            strategyToggles = buildStrategyToggles(UserSettings())
        )
    )
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()
    private val _records = MutableStateFlow<List<MonitoringSession>>(emptyList())
    val records: StateFlow<List<MonitoringSession>> = _records.asStateFlow()
    private val _vibrationWindow = MutableStateFlow<com.ecosense.app.core.physics.VibrationWindow?>(null)
    val vibrationWindow = _vibrationWindow.asStateFlow()
    private val _excelAiImport = MutableStateFlow<ExcelAiImportState?>(null)
    internal val excelAiImport = _excelAiImport.asStateFlow()
    private var excelAiJob: Job? = null

    private val activeFactorFlow = MutableStateFlow(PollutionType.NOISE)
    private val dayPeriodOverrideFlow = MutableStateFlow<DayPeriod?>(null)
    private val liveStateFlow = MutableStateFlow(LiveSessionSnapshot())
    private val thresholdPreviewFlow = MutableStateFlow<Pair<Double, Double>?>(null)

    private var initJob: Job? = null
    private var collectionJob: Job? = null
    private var captureTimer: Job? = null
    private var pendingStopJob: Job? = null
    private var manualSubmitJob: Job? = null
    private val isManualSubmitInFlight = AtomicBoolean(false)
    private var calibrationSaveJob: Job? = null
    private val isCalibrationSaveInFlight = AtomicBoolean(false)
    private var activeProvider: SensorProvider? = null
    private val sessionToken = AtomicLong(0L)
    private val sessionLock = Any()

    private var recording = RecordingBuffer()
    private var queuedNoiseRetest: ((MonitoringSession?) -> Unit)? = null
    private var activeNoiseRetest: ((MonitoringSession?) -> Unit)? = null
    private var sessionStartMs: Long = 0L
    private var sessionStartElapsedMs: Long = 0L
    private var sessionClippingAny: Boolean = false
    private var sessionAgcAny: Boolean = false
    private var sessionSampleRateHz: Int = 44100
    private var sessionPollutionType: PollutionType = PollutionType.NOISE
    private var sessionSource: DataSource = DataSource.SENSOR
    private var sessionPoint: MonitoringPoint? = null
    private var sessionCalibrated: Boolean = false
    private var sessionOffsetDb: Double = 90.0
    private var sessionDayPeriod: DayPeriod = DayPeriod.DAYTIME
    private var sessionLastUnit: String = "dB(A)"
    private var sessionLastSubType: String = "LAeq"

    init {
        initJob = viewModelScope.launch {
            withContext(ioDispatcher) {
                monitoringRepository.ensureSeeded()
            }
            launch {
                monitoringRepository.observeSessions().collect { sessions ->
                    _records.value = sessions.filter { it.source != DataSource.SIMULATION }
                }
            }
            val initialHour = currentHourProvider()
            val defaultPeriod = resolveDefaultDayPeriod(initialHour)
            _uiState.update { it.copy(dayPeriod = defaultPeriod) }

            val selectionFlow = combine(
                settingsDataStore.settingsFlow,
                monitoringRepository.observePoints(),
                monitoringRepository.observeMeasurementsForPoint(pointId = null, type = null),
                activeFactorFlow
            ) { settings, allPoints, allMeasurements, activeFactor ->
                val points = allPoints.filterNot { it.isPreset }
                val activePoint = points.firstOrNull { it.id == settings.activeSiteId }
                val pointMeasurements = allMeasurements.filter {
                    it.locationId == activePoint?.id && it.type == activeFactor && it.source != DataSource.SIMULATION
                }
                val latest = pointMeasurements.firstOrNull()
                val latestTrend = when {
                    latest == null -> emptyList()
                    latest.sessionId != null -> withContext(ioDispatcher) {
                        monitoringRepository.recentSampleValues(latest, limit = 24).ifEmpty { listOf(latest.value) }
                    }
                    else -> pointMeasurements.asSequence()
                        .filter {
                            it.sessionId == null && it.source == latest.source && it.unit == latest.unit &&
                                it.metricSubType == latest.metricSubType && it.frequencyBandHz == latest.frequencyBandHz
                        }
                        .take(24).map { it.value }.toList().asReversed()
                }
                MonitorSelection(settings, points, activePoint, activeFactor, latest, latestTrend)
            }

            combine(
                selectionFlow, dayPeriodOverrideFlow, liveStateFlow, thresholdPreviewFlow, records
            ) { selection, periodOverride, live, thresholdPreview, savedSessions ->
                MonitorDisplayInputs(selection, periodOverride, live, thresholdPreview, savedSessions)
            }.collect { (selection, periodOverride, live, thresholdPreview, savedSessions) ->
                val (settings, points, activePoint, activeFactor, latest, latestTrend) = selection
                val dayPeriod = periodOverride ?: resolveDefaultDayPeriod(currentHourProvider())

                // Active hero factor measurement + evaluation
                val isLiveMatching = live.isActive && live.pollutionType == activeFactor
                val isAwaitingFirstLiveEvent = isLiveMatching && live.lastEvent == null
                val activeMeasurement = when {
                    isAwaitingFirstLiveEvent -> null
                    isLiveMatching && live.lastEvent != null -> {
                        eventToMeasurement(
                            event = live.lastEvent,
                            pointId = activePoint?.id,
                            dayPeriod = dayPeriod
                        )
                    }
                    else -> latest?.let { applyEvaluationPeriod(it, dayPeriod) }
                }
                val savedSession = activeMeasurement?.sessionId?.let { sessionId ->
                    savedSessions.firstOrNull { it.id == sessionId }
                }
                val standaloneMeasurement = activeMeasurement?.takeIf { it.sessionId == null }
                val standaloneValue = standaloneMeasurement?.value
                val standaloneLeq = standaloneMeasurement?.takeIf {
                    it.type == PollutionType.NOISE && it.metricSubType == "LAeq"
                }?.value

                val heroEval = when {
                    isAwaitingFirstLiveEvent -> EvaluationResult(
                        status = EvaluationStatus.UNABLE_TO_EVALUATE,
                        reason = "正在采集中，等待首帧分析数据..."
                    )
                    activeMeasurement != null -> withContext(ioDispatcher) {
                        monitoringRepository.evaluateMeasurement(activeMeasurement, activePoint)
                    }
                    else -> EvaluationResult(
                        status = EvaluationStatus.UNABLE_TO_EVALUATE,
                        reason = "暂无${activeFactor.labelZh}记录，可开始采集或手动录入"
                    )
                }

                val distance = _uiState.value.controlDistanceMeters
                val attenEval = NoiseControlModel.evaluate(
                    l0Db = 85.0,
                    r0Meters = 1.0,
                    rMeters = distance,
                    barrierOn = false,
                    insertionLossDb = 0.0
                )

                val currentCap = sensorRegistry.checkCapability(activeFactor)
                val effectiveNoiseThreshold = thresholdPreview?.first ?: settings.noiseWarningThresholdDb
                val effectiveLightThreshold = thresholdPreview?.second ?: settings.lightWarningThresholdLx

                _uiState.update { prev ->
                    prev.copy(
                        isReady = true,
                        isDarkTheme = settings.themeMode == "dark",
                        points = points,
                        activePoint = activePoint,
                        activeFactor = activeFactor,
                        dayPeriod = dayPeriod,
                        calibrationOffsetDb = settings.noiseCalibrationOffsetDb,
                        isCalibrated = settings.noiseIsCalibrated,
                        aWeightingEnabled = settings.noiseAWeightingEnabled,
                        sampleRateHz = settings.defaultSampleRateHz,
                        targetDurationSec = settings.defaultMeasureDurationSec,
                        isMonitoring = isLiveMatching,
                        activeSource = if (isLiveMatching) live.source else activeMeasurement?.source,
                        activeCapability = currentCap,
                        elapsedSec = if (isLiveMatching) live.elapsedSec else savedSession?.durationSec ?: 0,
                        currentValue = if (isLiveMatching) live.lastEvent?.value else activeMeasurement?.value,
                        currentUnit = if (isLiveMatching) {
                            live.lastEvent?.unit ?: defaultUnitFor(activeFactor, settings.noiseAWeightingEnabled)
                        } else {
                            activeMeasurement?.unit ?: defaultUnitFor(activeFactor, settings.noiseAWeightingEnabled)
                        },
                        currentDbfs = if (isLiveMatching) live.lastEvent?.rawDbfs else null,
                        currentCalibrated = if (isLiveMatching) {
                            live.lastEvent?.calibrated ?: false
                        } else {
                            activeMeasurement?.calibrated ?: false
                        },
                        minValue = if (isLiveMatching) live.minValue else savedSession?.minValue ?: standaloneValue,
                        maxValue = if (isLiveMatching) live.maxValue else savedSession?.maxValue ?: standaloneValue,
                        avgValue = if (isLiveMatching) live.avgValue else savedSession?.avgValue ?: standaloneValue,
                        leqValue = if (isLiveMatching) live.leqValue else savedSession?.leqValue ?: standaloneLeq,
                        waveformPreview = if (isLiveMatching) live.lastEvent?.waveformPreview.orEmpty() else emptyList(),
                        trendSeries = if (isLiveMatching) live.recentValues else latestTrend,
                        clippingDetected = if (isLiveMatching) live.clippingDetected else false,
                        agcAnomalyDetected = if (isLiveMatching) live.agcAnomalyDetected else false,
                        anomalyMessage = if (isLiveMatching) live.anomalyMessage else null,
                        audioSourceInfo = if (isLiveMatching) live.lastEvent?.audioSourceInfo else null,
                        heroEvaluation = heroEval,
                        noiseWarningThresholdDb = effectiveNoiseThreshold,
                        lightWarningThresholdLx = effectiveLightThreshold,
                        controlAttenuationDb = -attenEval.attenuationDb,
                        strategyToggles = buildStrategyToggles(settings)
                    )
                }
            }
        }
    }

    fun selectTab(tab: EcoSenseTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectRecord(record: MonitoringSession) {
        selectFactor(record.pollutionType)
        selectPoint(record.pointId?.takeIf { id -> _uiState.value.points.any { it.id == id } })
        _uiState.update { it.copy(activeTab = EcoSenseTab.ANALYSIS, analysisRecordId = record.id) }
    }

    suspend fun loadRecord(id: String): MonitoringRecord? =
        withContext(ioDispatcher) { monitoringRepository.loadRecords(listOf(id)).firstOrNull() }

    internal suspend fun loadHistoryPage(
        filter: com.ecosense.app.core.data.repository.SessionFilter, limit: Int
    ): List<MonitoringSession> = withContext(ioDispatcher) {
        monitoringRepository.getPagedSessions(filter, limit = limit, offset = 0, excludeSimulation = true)
    }

    internal suspend fun loadRecordEvaluation(record: MonitoringRecord) = withContext(ioDispatcher) {
        val summary = record.summary ?: record.rows.singleOrNull() ?: return@withContext null
        val point = record.session.pointId?.let { monitoringRepository.getPointById(it) }
        monitoringRepository.evaluateMeasurement(summary, point, record.session)
    }

    fun renameRecord(id: String, name: String, onSaved: () -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > 60) return
        manageLocations("记录改名失败，请重试") {
            check(withContext(ioDispatcher) { monitoringRepository.renameRecord(id, trimmed) })
            onSaved()
            showToast("记录已改名")
        }
    }

    fun deleteRecord(id: String) {
        manageLocations("删除记录失败，请重试") {
            withContext(ioDispatcher) { monitoringRepository.deleteSession(id) }
            _uiState.update { if (it.analysisRecordId == id) it.copy(analysisRecordId = null) else it }
            showToast("已删除记录")
        }
    }

    fun deleteRecords(ids: Set<String>, onDeleted: () -> Unit) {
        if (ids.isEmpty()) return
        manageLocations("批量删除失败，请重试") {
            val deleted = withContext(ioDispatcher) { monitoringRepository.deleteSessions(ids) }
            _uiState.update { state ->
                if (state.analysisRecordId in ids) state.copy(analysisRecordId = null) else state
            }
            onDeleted()
            showToast("已删除 $deleted 条记录")
        }
    }

    fun setNoiseZone(pointId: String, code: String) {
        if (liveStateFlow.value.isActive) {
            showToast("请先结束本次采集")
            return
        }
        if (code.isNotEmpty() && code !in NOISE_ZONE_CODES) return
        manageLocations("保存声环境功能区失败，请重试") {
            check(withContext(ioDispatcher) { monitoringRepository.setNoiseZone(pointId, code) })
        }
    }

    fun setLightZone(pointId: String, code: String) {
        if (liveStateFlow.value.isActive) {
            showToast("请先结束本次采集")
            return
        }
        if (code !in LIGHT_ZONE_LABELS) return
        manageLocations("保存光环境分区失败，请重试") {
            check(withContext(ioDispatcher) { monitoringRepository.setLightZone(pointId, code) })
        }
    }

    fun addRecordAt(pointId: String) {
        selectPoint(pointId)
        selectTab(EcoSenseTab.MONITOR)
        openManualInputSheet(pointId)
    }

    fun beginExcelImport(target: ExcelImportTarget, input: () -> InputStream) {
        runRecordTransfer(
            "导入失败",
            onSuccess = { _uiState.update { it.copy(showManualInputSheet = false) } },
            onFailure = { message -> showToast("$message 可试用「AI 分析导入」。") }
        ) {
            val imported = input().use { MonitoringExcel.read(it, target, clockMs()) }
            saveImportedRecords(imported, target)
        }
    }

    internal fun beginAiExcelImport(target: ExcelImportTarget, input: () -> InputStream) {
        if (_excelAiImport.value != null || _uiState.value.isTransferringRecords) return
        _excelAiImport.value = ExcelAiImportState()
        excelAiJob = viewModelScope.launch {
            try {
                val (workbook, options) = withContext(ioDispatcher) {
                    val workbook = input().use { ExcelAiWorkbook(it, target) }
                    workbook to workbook.candidates()
                }
                val selected = if (options.isEmpty()) null else try {
                    val question = withContext(ioDispatcher) { workbook.prompt(options) }
                    suggestExcelLayout(question, options.size)?.let(options::getOrNull)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                val layout = selected ?: options.firstOrNull() ?: withContext(ioDispatcher) {
                    workbook.defaultLayout(workbook.sheets.first().index)
                }
                val guidance = if (selected == null) {
                    "模型未能确定映射。请核对或手动调整列与行范围。"
                } else {
                    "端侧 AI 已建议映射。请核对工作表、读数列和时间列。"
                }
                val state = ExcelAiImportState(workbook, layout, guidance = guidance)
                _excelAiImport.value = state
                checkExcelLayout(state, layout)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _excelAiImport.value = ExcelAiImportState(
                    working = false, error = error.message?.take(120) ?: "无法读取工作簿"
                )
            }
        }
    }

    internal fun selectAiExcelSheet(sheet: Int) {
        val state = _excelAiImport.value ?: return
        val workbook = state.workbook ?: return
        if (state.working || _uiState.value.isTransferringRecords ||
            state.layout?.sheet == sheet || workbook.sheets.none { it.index == sheet }) return
        _excelAiImport.value = state.copy(working = true, preview = null, error = null)
        excelAiJob = viewModelScope.launch {
            val layout = withContext(ioDispatcher) { workbook.defaultLayout(sheet) }
            checkExcelLayout(state.copy(guidance = "请核对新工作表的列与行范围。"), layout)
        }
    }

    internal fun previewAiExcel(layout: ExcelImportLayout) {
        val state = _excelAiImport.value ?: return
        if (state.working || state.workbook == null || _uiState.value.isTransferringRecords) return
        _excelAiImport.value = state.copy(layout = layout, preview = null, working = true, error = null)
        excelAiJob = viewModelScope.launch { checkExcelLayout(state, layout) }
    }

    private suspend fun checkExcelLayout(state: ExcelAiImportState, layout: ExcelImportLayout) {
        val workbook = requireNotNull(state.workbook)
        val next = state.copy(layout = layout, working = false, preview = null, error = null)
        try {
            val preview = withContext(ioDispatcher) { workbook.preview(layout, clockMs()) }
            _excelAiImport.value = next.copy(preview = preview)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _excelAiImport.value = next.copy(error = error.message?.take(120) ?: "无法预览所选的列")
        }
    }

    internal fun dismissAiExcelImport() {
        if (_uiState.value.isTransferringRecords) return
        excelAiJob?.cancel()
        _excelAiImport.value = null
    }

    internal fun confirmAiExcelImport() {
        val state = _excelAiImport.value ?: return
        val workbook = state.workbook ?: return
        val preview = state.preview ?: return
        if (state.working) return
        runRecordTransfer("导入失败", onSuccess = {
            _excelAiImport.value = null
            _uiState.update { it.copy(showManualInputSheet = false) }
        }, onFailure = { message -> _excelAiImport.value = state.copy(error = message) }) {
            saveImportedRecords(preview.records, workbook.target)
        }
    }

    private suspend fun saveImportedRecords(imported: List<MonitoringRecord>, target: ExcelImportTarget): String {
        val point = target.pointId?.let { monitoringRepository.getPointById(it) }
        val evaluated = imported.map { record ->
            val summary = record.summary
            if (summary == null) record else {
                val result = monitoringRepository.evaluateMeasurement(summary, point)
                record.copy(session = record.session.copy(
                    evaluationStatus = result.status, standardId = result.standardId
                ))
            }
        }
        monitoringRepository.saveRecords(evaluated, requireLocationId = target.pointId)
        return "已导入 ${evaluated.size} 条记录，共 ${evaluated.sumOf { it.rows.size }} 行读数"
    }

    internal fun beginMonitoringExport(format: ExportFormat, ids: List<String>, cacheDir: File, destination: ExportDestination) {
        require(format != ExportFormat.PDF)
        beginFileExport(format, cacheDir, destination) { output ->
            val all = _records.value
            val sessions = ids.distinct().map { id ->
                all.firstOrNull { it.id == id } ?: error("选择的记录已被删除")
            }
            require(sessions.isNotEmpty()) { "请选择要导出的记录" }
            val points = _uiState.value.points
            val location = points.firstOrNull { it.id == sessions.first().pointId }
            val allowed = recordsAt(all, location?.id, points).mapTo(HashSet()) { it.id }
            require(sessions.all { it.id in allowed }) { "请在同一地点内选择记录" }
            suspend fun load(id: String): MonitoringRecord {
                val record = requireExportRecord(id)
                val actualLocation = record.session.pointId?.takeIf { pointId -> points.any { it.id == pointId } }
                require(actualLocation == location?.id) { "记录的地点已变化，请重新选择" }
                return record
            }
            when (format) {
                ExportFormat.EXCEL -> MonitoringExcel.write(output, sessions, location?.name, ::load)
                ExportFormat.CSV -> CourseExport.writeCsv(output, sessions, location?.name, ::load)
                ExportFormat.JSON -> CourseExport.writeJson(output, sessions.map { it.id }, location?.name, ::load)
                ExportFormat.PDF -> error("请在分析页导出 PDF")
            }
        }
    }

    internal fun beginRecordReportExport(
        context: Context,
        format: ExportFormat,
        id: String,
        note: AnalysisNote?,
        references: List<ReferenceArticle>,
        destination: ExportDestination
    ) {
        require(format == ExportFormat.PDF || format == ExportFormat.JSON)
        beginFileExport(format, context.cacheDir, destination) { output ->
            val record = requireExportRecord(id)
            val point = record.session.pointId?.let { monitoringRepository.getPointById(it) }
            if (format == ExportFormat.JSON) {
                CourseExport.writeJson(output, listOf(id), point?.name, { record })
                return@beginFileExport
            }
            val summary = record.summary ?: record.rows.firstOrNull()
            val evaluation = summary?.let { monitoringRepository.evaluateMeasurement(it, point, record.session) }
            val data = AnalysisPdfData(record, point?.name, evaluation, note, references, clockMs())
            AnalysisPdf.write(context, output, data)
        }
    }

    internal fun beginExperimentExport(
        context: Context, format: ExportFormat, experiment: Experiment, backgroundIds: List<String>, destination: ExportDestination
    ) {
        require(format == ExportFormat.PDF || format == ExportFormat.JSON)
        beginFileExport(format, context.cacheDir, destination) { output ->
            val location = experiment.pointId?.let { monitoringRepository.getPointById(it)?.name }
            val ids = backgroundIds.distinct()
            suspend fun background(id: String): MonitoringRecord {
                val record = requireExportRecord(id)
                require(record.session.pollutionType == experiment.pollutionType &&
                    record.session.pointId == experiment.pointId) { "背景记录需与实验同地点、同因子" }
                return record
            }
            if (format == ExportFormat.JSON) {
                CourseExport.writeJson(output, ids, location, ::background, experiment, experiment.usesMeasuredBaseline)
                return@beginFileExport
            }
            val linked = monitoringRepository.loadRecords(listOfNotNull(experiment.baselineRecordId, experiment.retestRecordId))
                .associateBy { it.session.id }
            val verification = experiment.noiseVerification(
                linked[experiment.baselineRecordId]?.noiseContext(), linked[experiment.retestRecordId]?.noiseContext()
            )
            val references = ids.map { id ->
                val record = linked[id] ?: background(id)
                require(record.session.pollutionType == experiment.pollutionType && record.session.pointId == experiment.pointId) {
                    "背景记录需与实验同地点、同因子"
                }
                ExperimentReportRecord(record.session, record.summary?.metricSubType ?: record.rows.firstOrNull()?.metricSubType)
            }
            AnalysisPdf.writeExperiment(context, output, experiment, clockMs(), location, verification, references)
        }
    }

    private suspend fun requireExportRecord(id: String): MonitoringRecord =
        monitoringRepository.loadRecords(listOf(id)).singleOrNull() ?: error("所选记录已不可用")

    private fun beginFileExport(
        format: ExportFormat, cacheDir: File, destination: ExportDestination, render: suspend (OutputStream) -> Unit
    ) {
        var shared: File? = null
        runRecordTransfer("导出 ${format.label} 失败", onSuccess = {
            if (destination is ExportDestination.Share) destination.deliver(checkNotNull(shared))
        }) {
            val directory = if (destination is ExportDestination.Share) {
                File(cacheDir, "exports").apply {
                    check(isDirectory || mkdirs()) { "无法创建分享缓存" }
                    val cutoff = clockMs() - 24 * 60 * 60 * 1000L
                    listFiles()?.filter { it.isFile && it.name.startsWith("ecosense-share-") && it.lastModified() < cutoff }
                        ?.forEach { it.delete() }
                }
            } else cacheDir
            val prefix = if (destination is ExportDestination.Share) "ecosense-share-" else "ecosense-export-"
            val temp = File.createTempFile(prefix, ".${format.extension}", directory)
            try {
                temp.outputStream().buffered().use { render(it) }
                when (destination) {
                    is ExportDestination.Save -> destination.open().use { output -> temp.inputStream().use { it.copyTo(output) } }
                    is ExportDestination.Share -> shared = temp
                }
            } finally {
                if (shared != temp) temp.delete()
            }
            if (shared == null) "已保存 ${format.label} 文件" else "已生成 ${format.label} 文件，可在系统菜单中分享"
        }
    }

    private fun runRecordTransfer(
        errorLabel: String,
        onSuccess: () -> Unit = {},
        onFailure: (String) -> Unit = ::showToast,
        transfer: suspend () -> String
    ) {
        if (_uiState.value.isTransferringRecords) return
        _uiState.update { it.copy(isTransferringRecords = true) }
        viewModelScope.launch {
            try {
                val message = withContext(ioDispatcher) { transfer() }
                onSuccess()
                showToast(message)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                onFailure("$errorLabel，请检查文件是否有效。${error.message.orEmpty().take(80)}")
            } finally {
                _uiState.update { it.copy(isTransferringRecords = false) }
            }
        }
    }

    fun selectPoint(pointId: String?) {
        val point = _uiState.value.points.firstOrNull { it.id == pointId }
        if (pointId != null && point == null) return
        if (_uiState.value.activePoint?.id == pointId) return
        manageLocations("切换地点失败，请重试") {
            finishActiveMonitoring()
            settingsDataStore.setActiveSiteId(pointId.orEmpty())
            if (point != null) showToast("已切换至 ${point.name}")
        }
    }

    fun saveLocation(pointId: String?, name: String, onSaved: () -> Unit) =
        saveLocationInternal(pointId, name, null, onSaved)

    internal fun placeCampusLocation(pointId: String?, name: String, coordinate: CampusCoordinate, onSaved: () -> Unit) {
        if (!coordinate.isInViewport()) return
        saveLocationInternal(pointId, name, coordinate, onSaved)
    }

    private fun saveLocationInternal(
        pointId: String?, name: String, coordinate: CampusCoordinate?, onSaved: () -> Unit
    ) {
        val trimmedName = name.trim()
        val points = _uiState.value.points
        val existing = points.firstOrNull { it.id == pointId }
        if (pointId != null && existing == null) {
            showToast("地点已不存在")
            return
        }
        if (trimmedName.isEmpty() || trimmedName.length > 40) {
            showToast("请输入 1–40 个字符的地点名称")
            return
        }
        if (points.any { it.id != pointId && it.name.equals(trimmedName, ignoreCase = true) }) {
            showToast("已有同名地点")
            return
        }
        manageLocations("保存地点失败，请重试") {
            if (existing != null) {
                val updated = withContext(ioDispatcher) {
                    if (coordinate == null) monitoringRepository.renamePoint(existing.id, trimmedName)
                    else monitoringRepository.updatePointPlacement(
                        existing.id, trimmedName, coordinate.longitude, coordinate.latitude
                    )
                }
                check(updated)
            } else {
                val point = MonitoringPoint(
                    id = UUID.randomUUID().toString(), name = trimmedName, zoneCategory = "",
                    noiseZoneCode = "", lightZoneCode = "", vibZoneCode = "",
                    mapX = coordinate?.longitude ?: 0.0, mapY = coordinate?.latitude ?: 0.0,
                    createdAt = clockMs()
                )
                withContext(ioDispatcher) { monitoringRepository.upsertPoint(point) }
                if (_uiState.value.activePoint == null || coordinate != null) {
                    finishActiveMonitoring()
                    settingsDataStore.setActiveSiteId(point.id)
                }
            }
            showToast("地点已保存")
            onSaved()
        }
    }

    fun deleteLocation(pointId: String) {
        if (_uiState.value.points.none { it.id == pointId }) return
        manageLocations("删除地点失败，请重试") {
            val selected = settingsDataStore.settingsFlow.first().activeSiteId == pointId
            if (selected) finishActiveMonitoring()
            pendingStopJob?.join()
            manualSubmitJob?.join()
            withContext(ioDispatcher) { monitoringRepository.deletePoint(pointId) }
            if (selected) settingsDataStore.setActiveSiteId("")
            showToast("已删除地点，监测记录已保留")
        }
    }

    fun finishActiveMonitoring() {
        if (liveStateFlow.value.isActive) stopMonitoring(saveSession = true)
    }

    internal fun manageLocations(errorMessage: String, task: suspend () -> Unit) {
        if (_uiState.value.isManagingLocations) return
        _uiState.update { it.copy(isManagingLocations = true) }
        viewModelScope.launch {
            try {
                task()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                showToast(errorMessage)
            } finally {
                _uiState.update { it.copy(isManagingLocations = false) }
            }
        }
    }

    fun toggleTheme() {
        val nextDark = !_uiState.value.isDarkTheme
        setDarkTheme(nextDark)
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setThemeMode(if (dark) "dark" else "light")
        }
    }

    fun selectFactor(type: PollutionType) {
        if (activeFactorFlow.value == type) return
        if (liveStateFlow.value.isActive) {
            stopMonitoring(saveSession = true)
        }
        activeFactorFlow.value = type
        _uiState.update { it.copy(fallbackBannerMessage = null) }
    }

    fun setChartMode(mode: ChartMode) {
        _uiState.update { it.copy(chartMode = mode) }
    }

    fun toggleDayPeriod() {
        val next = if (_uiState.value.dayPeriod == DayPeriod.DAYTIME) {
            DayPeriod.NIGHTTIME
        } else {
            DayPeriod.DAYTIME
        }
        dayPeriodOverrideFlow.value = next
        showToast("已切换为${next.labelZh}评价时段")
    }

    fun startOrStopMonitoring() {
        if (liveStateFlow.value.isActive) {
            stopMonitoring(saveSession = true)
            return
        }
        startHardwareMonitoring()
    }

    fun startHardwareMonitoring() {
        if (_uiState.value.isManagingLocations) {
            finishQueuedRetest()
            return
        }
        val factor = activeFactorFlow.value
        if (factor != PollutionType.NOISE) finishQueuedRetest()
        val provider = sensorRegistry.getHardwareProvider(factor)
        if (provider == null) {
            finishQueuedRetest()
            val cap = sensorRegistry.checkCapability(factor)
            val reason = (cap as? SensorCapability.MissingHardware)?.reason
                ?: "${factor.labelZh}无可用硬件传感器，请手动录入"
            _uiState.update {
                it.copy(
                    fallbackBannerMessage = reason,
                    toastMessage = reason
                )
            }
            return
        }

        when (val cap = provider.checkCapability()) {
            is SensorCapability.Available -> {
                beginProviderSession(provider)
            }
            is SensorCapability.PermissionRequired -> {
                if (cap.permission == Manifest.permission.RECORD_AUDIO) {
                    _uiState.update {
                        it.copy(
                            requestAudioPermissionSignal = it.requestAudioPermissionSignal + 1L,
                            fallbackBannerMessage = cap.rationale
                        )
                    }
                } else {
                    finishQueuedRetest()
                    _uiState.update { it.copy(fallbackBannerMessage = cap.rationale) }
                }
            }
            is SensorCapability.MissingHardware -> {
                finishQueuedRetest()
                _uiState.update {
                    it.copy(
                        fallbackBannerMessage = "${cap.reason}。可手动录入外部仪器数值。",
                        toastMessage = cap.reason
                    )
                }
            }
        }
    }

    internal fun startNoiseRetest(onSaved: (MonitoringSession?) -> Unit): Boolean {
        if (activeFactorFlow.value != PollutionType.NOISE || liveStateFlow.value.isActive ||
            _uiState.value.isSubmittingManual || queuedNoiseRetest != null) return false
        queuedNoiseRetest = onSaved
        startHardwareMonitoring()
        return true
    }

    private fun finishQueuedRetest() {
        val callback = queuedNoiseRetest
        queuedNoiseRetest = null
        callback?.invoke(null)
    }

    fun onAudioPermissionResult(granted: Boolean) {
        if (granted) {
            _uiState.update { it.copy(fallbackBannerMessage = null) }
            startHardwareMonitoring()
        } else {
            finishQueuedRetest()
            _uiState.update {
                it.copy(
                    fallbackBannerMessage = "未授予麦克风权限，可手动录入外部声级计读数。",
                    toastMessage = "麦克风权限被拒绝，可手动录入"
                )
            }
        }
    }

    private fun beginProviderSession(provider: SensorProvider) {
        activeNoiseRetest = queuedNoiseRetest
        queuedNoiseRetest = null
        if (provider.pollutionType == PollutionType.VIBRATION) _vibrationWindow.value = null
        captureTimer?.cancel()
        val prevStop = pendingStopJob
        val prevManual = manualSubmitJob
        val prevProvider = activeProvider
        val prevJob = collectionJob
        activeProvider = null
        collectionJob = null
        val token = sessionToken.incrementAndGet()

        synchronized(sessionLock) {
            recording = RecordingBuffer()
            sessionStartMs = 0L
            sessionClippingAny = false
            sessionAgcAny = false
        }

        liveStateFlow.value = LiveSessionSnapshot(
            isActive = true,
            pollutionType = provider.pollutionType,
            source = provider.defaultSource
        )
        _uiState.update { it.copy(fallbackBannerMessage = null) }

        activeProvider = provider
        collectionJob = viewModelScope.launch {
            prevStop?.join()
            prevManual?.join()
            if (prevProvider != null || prevJob != null) {
                withContext(NonCancellable) {
                    try {
                        prevProvider?.stop()
                    } catch (_: Throwable) {
                    }
                    prevJob?.cancelAndJoin()
                }
            }
            if (token != sessionToken.get()) return@launch

            val settings = settingsDataStore.settingsFlow.first()
            val currentPoint = settings.activeSiteId.takeIf(String::isNotEmpty)?.let { id ->
                withContext(ioDispatcher) { monitoringRepository.getPointById(id) }?.takeUnless { it.isPreset }
            }

            synchronized(sessionLock) {
                if (token != sessionToken.get()) return@launch
                recording = RecordingBuffer()
                sessionStartMs = clockMs()
                sessionStartElapsedMs = elapsedClockMs()
                sessionClippingAny = false
                sessionAgcAny = false
                sessionSampleRateHz = settings.defaultSampleRateHz
                sessionPollutionType = provider.pollutionType
                sessionSource = provider.defaultSource
                sessionPoint = currentPoint
                sessionCalibrated = settings.noiseIsCalibrated
                sessionOffsetDb = settings.noiseCalibrationOffsetDb
                sessionDayPeriod = _uiState.value.dayPeriod
                sessionLastUnit = defaultUnitFor(provider.pollutionType, settings.noiseAWeightingEnabled)
                sessionLastSubType = if (provider.pollutionType == PollutionType.NOISE) {
                    if (settings.noiseAWeightingEnabled) "LAeq" else "SPL_RAW"
                } else {
                    ""
                }
            }

            val config = SamplingConfig(
                sampleRateHz = settings.defaultSampleRateHz,
                emitIntervalMs = 150L,
                windowDurationMs = 200L,
                calibrationOffsetDb = settings.noiseCalibrationOffsetDb,
                isCalibrated = sessionCalibrated,
                aWeightingEnabled = settings.noiseAWeightingEnabled,
                pointId = currentPoint?.id,
                saveRawAudio = false
            )

            val targetDurationSec = settings.defaultMeasureDurationSec
            captureTimer = viewModelScope.launch {
                while (isActive && token == sessionToken.get()) {
                    val elapsed = elapsedSeconds()
                    if (targetDurationSec > 0 && elapsed >= targetDurationSec) {
                        stopMonitoring(saveSession = true)
                        return@launch
                    }
                    liveStateFlow.update { state -> state.copy(elapsedSec = elapsed) }
                    delay(250L)
                }
            }
            try {
                provider.observeReadings(config).collect { event ->
                    synchronized(sessionLock) {
                        if (token != sessionToken.get() || sessionStartMs <= 0L) return@collect
                        handleReadingEvent(event)
                    }
                }
                val shouldFinalizeNormalCompletion = synchronized(sessionLock) {
                    token == sessionToken.get() && liveStateFlow.value.isActive
                }
                if (shouldFinalizeNormalCompletion) {
                    stopMonitoring(saveSession = true)
                }
            } catch (t: SecurityException) {
                if (token == sessionToken.get()) {
                    _uiState.update {
                        it.copy(
                            fallbackBannerMessage = "音频权限受限：${t.message ?: "请授予权限或手动录入"}",
                            toastMessage = "采集已中止：缺少录音权限"
                        )
                    }
                    stopMonitoring(saveSession = true)
                }
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                if (token == sessionToken.get()) {
                    _uiState.update {
                        it.copy(
                            fallbackBannerMessage = "传感器采集异常：${t.message ?: "硬件不可用"}，可手动录入",
                            toastMessage = "采集已安全停止"
                        )
                    }
                    stopMonitoring(saveSession = true)
                }
            }
        }
    }

    private fun elapsedSeconds(): Int =
        ((elapsedClockMs() - sessionStartElapsedMs).coerceAtLeast(0L) / 1000L)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun handleReadingEvent(event: SensorReadingEvent) {
        if (!(event.value * event.value).isFinite()) return
        val summary = recording.add(event, sessionStartMs)
        if (event.acceleration != null) recording.vibrationWindow()?.let { _vibrationWindow.value = it }
        sessionLastUnit = event.unit
        sessionLastSubType = event.metricSubType
        sessionCalibrated = event.calibrated
        if (event.clippingDetected) sessionClippingAny = true
        if (event.agcAnomalyDetected) sessionAgcAny = true

        liveStateFlow.value = LiveSessionSnapshot(
            isActive = true,
            pollutionType = event.pollutionType,
            source = event.source,
            lastEvent = event,
            elapsedSec = elapsedSeconds(),
            minValue = summary.min,
            maxValue = summary.max,
            avgValue = summary.mean,
            leqValue = summary.leq,
            recentValues = recording.recentValues(),
            clippingDetected = sessionClippingAny,
            agcAnomalyDetected = sessionAgcAny,
            anomalyMessage = event.anomalyMessage ?: if (sessionClippingAny) "检测到麦克风削波，建议降低声源近距增益" else null
        )
    }

    fun stopMonitoring(saveSession: Boolean = true) {
        captureTimer?.cancel()
        captureTimer = null
        val wasActive = liveStateFlow.value.isActive
        val providerToStop = activeProvider
        val jobToCancel = collectionJob
        val prevStop = pendingStopJob
        val retest = activeNoiseRetest
        activeNoiseRetest = null
        activeProvider = null
        collectionJob = null

        val captured: RecordingBuffer
        val startMs: Long
        val endMs: Long
        val durationSec: Int
        val pollutionType: PollutionType
        val source: DataSource
        val point: MonitoringPoint?
        val calibrated: Boolean
        val offsetDb: Double
        val clipping: Boolean
        val unit: String
        val subType: String
        val dayPeriod: DayPeriod
        val sampleRate: Int

        synchronized(sessionLock) {
            sessionToken.incrementAndGet()
            jobToCancel?.cancel()

            captured = recording
            startMs = sessionStartMs
            val elapsedMs = (elapsedClockMs() - sessionStartElapsedMs).coerceAtLeast(0L)
            endMs = startMs + elapsedMs
            durationSec = elapsedSeconds().coerceAtLeast(if (captured.summary() != null) 1 else 0)
            pollutionType = sessionPollutionType
            source = sessionSource
            point = sessionPoint
            calibrated = sessionCalibrated
            offsetDb = sessionOffsetDb
            clipping = sessionClippingAny
            unit = sessionLastUnit
            subType = sessionLastSubType
            dayPeriod = sessionDayPeriod
            sampleRate = sessionSampleRateHz

            recording = RecordingBuffer()
            sessionStartMs = 0L
            sessionClippingAny = false
            sessionAgcAny = false
        }

        liveStateFlow.value = LiveSessionSnapshot()
        val vibration = if (wasActive && pollutionType == PollutionType.VIBRATION) {
            captured.vibrationWindow(force = true).also { _vibrationWindow.value = it }
        } else null

        // Finish releasing the sensor and committing the captured record even if the screen closes.
        pendingStopJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + ioDispatcher) {
                prevStop?.join()
                try {
                    providerToStop?.stop()
                } catch (_: Throwable) {
                }

                if (!wasActive || !saveSession || captured.summary() == null) {
                    if (retest != null) withContext(Dispatchers.Main.immediate) { retest(null) }
                    return@withContext
                }
                val summary = requireNotNull(captured.summary())
                var savedForRetest: MonitoringSession? = null
                try {
                    val sessionId = UUID.randomUUID().toString()
                    val summaryMeasurement = Measurement(
                        id = UUID.randomUUID().toString(),
                        type = pollutionType,
                        value = summary.leq ?: summary.mean,
                        unit = unit,
                        timestamp = endMs,
                        source = source,
                        calibrated = calibrated,
                        locationId = point?.id,
                        sessionId = sessionId,
                        metricSubType = subType,
                        dayPeriod = dayPeriod,
                        isSuddenPeak = false
                    )
                    val eval = monitoringRepository.evaluateMeasurement(summaryMeasurement, point)
                    val session = MonitoringSession(
                        id = sessionId,
                        pollutionType = pollutionType,
                        source = source,
                        pointId = point?.id,
                        startTime = startMs,
                        endTime = endMs,
                        durationSec = durationSec,
                        sampleRateHz = if (pollutionType == PollutionType.NOISE) sampleRate
                            else vibration?.spectrum?.sampleRateHz?.let { kotlin.math.round(it).toInt() },
                        unit = unit,
                        minValue = summary.min,
                        maxValue = summary.max,
                        avgValue = summary.mean,
                        rmsValue = summary.rms,
                        leqValue = summary.leq,
                        dominantFreqHz = vibration?.spectrum?.peakHz,
                        calibrated = calibrated,
                        calibrationOffset = if (pollutionType == PollutionType.NOISE) offsetDb else 0.0,
                        clippingDetected = clipping,
                        evaluationStatus = eval.status,
                        standardId = eval.standardId,
                        notes = if (pollutionType == PollutionType.VIBRATION) {
                            val detail = vibration?.unavailable ?: if (vibration?.spectrum?.peakHz != null)
                                "主频取自结束时的有效振动窗口" else "缺少带时间戳的三轴加速度数据，暂无法计算主频。"
                            "离线采集会话汇总 · $detail"
                        } else "离线采集会话汇总"
                    )
                    val samples = captured.samples().map { sample ->
                        summaryMeasurement.copy(
                            id = UUID.randomUUID().toString(),
                            timestamp = startMs + sample.offsetMs,
                            value = sample.value,
                            isSessionSummary = false,
                            sampleDurationSec = sample.acousticSeconds
                        )
                    }
                    monitoringRepository.saveSessionWithMeasurements(session, listOf(summaryMeasurement) + samples)
                    savedForRetest = session
                    showToast("已保存${source.labelZh}监测记录")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    showToast("保存采集记录失败")
                } finally {
                    if (retest != null) withContext(Dispatchers.Main.immediate) { retest(savedForRetest) }
                }
            }
        }
    }

    fun openCalibrationSheet() {
        if (isCalibrationSaveInFlight.get()) {
            showToast("正在保存采样设置，请稍候")
            return
        }
        _uiState.update { it.copy(showCalibrationSheet = true) }
    }

    fun dismissCalibrationSheet() {
        _uiState.update { it.copy(showCalibrationSheet = false) }
    }

    fun saveCalibrationSettings(
        offsetDb: Double,
        isCalibrated: Boolean,
        aWeightingEnabled: Boolean,
        sampleRateHz: Int,
        durationSec: Int
    ) {
        if (!offsetDb.isFinite() || sampleRateHz <= 0 || durationSec !in 0..MAX_CAPTURE_DURATION_SEC) {
            showToast("校准或采样参数无效")
            return
        }
        if (!isCalibrationSaveInFlight.compareAndSet(false, true)) {
            return
        }
        _uiState.update { it.copy(showCalibrationSheet = false, isSavingCalibration = true) }
        calibrationSaveJob = viewModelScope.launch {
            try {
                settingsDataStore.saveCalibrationAndSampling(
                    offsetDb = offsetDb,
                    isCalibrated = isCalibrated,
                    aWeightingEnabled = aWeightingEnabled,
                    sampleRateHz = sampleRateHz,
                    durationSec = durationSec
                )
                showToast("采样设置已保存")
            } finally {
                isCalibrationSaveInFlight.set(false)
                _uiState.update { it.copy(isSavingCalibration = false) }
            }
        }
    }

    fun setAWeightingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setNoiseAWeighting(enabled)
        }
    }

    fun openManualInputSheet(pointId: String? = _uiState.value.activePoint?.id) {
        if (isManualSubmitInFlight.get()) {
            showToast("正在保存手动录入记录，请稍候")
            return
        }
        _uiState.update { it.copy(showManualInputSheet = true, manualPointId = pointId) }
    }

    fun dismissManualInputSheet() {
        _uiState.update { it.copy(showManualInputSheet = false) }
    }

    fun submitManualMeasurement(
        type: PollutionType,
        rawValueText: String,
        unit: String,
        metricSubType: String,
        dayPeriod: DayPeriod,
        calibrated: Boolean,
        frequencyBandHz: Double? = null,
        isIndoor: Boolean? = null,
        season: String? = null,
        isVerticalWindowPlane: Boolean? = null,
        title: String = "",
        instrument: String = "",
        measurementSetup: String = ""
    ) {
        val parsed = rawValueText.trim().toDoubleOrNull()
        if (parsed == null || !parsed.isFinite()) {
            showToast("请输入有效数值")
            return
        }
        if (type != PollutionType.THERMAL && parsed < 0.0) {
            showToast("${type.labelZh}物理量数值不能为负")
            return
        }
        if (frequencyBandHz != null && (!frequencyBandHz.isFinite() || frequencyBandHz <= 0.0)) {
            showToast("频率必须为有效正数")
            return
        }
        if (!isManualSubmitInFlight.compareAndSet(false, true)) {
            return
        }

        val stopJobToAwait = if (liveStateFlow.value.isActive) {
            stopMonitoring(saveSession = true)
            pendingStopJob
        } else {
            pendingStopJob
        }
        val state = _uiState.value
        val targetPoint = if (state.showManualInputSheet) {
            state.points.firstOrNull { it.id == state.manualPointId }
        } else {
            state.activePoint
        }
        activeFactorFlow.value = type
        _uiState.update {
            it.copy(
                showManualInputSheet = false,
                isSubmittingManual = true,
                fallbackBannerMessage = null
            )
        }

        manualSubmitJob = viewModelScope.launch {
            try {
                stopJobToAwait?.join()
                val manualProvider = sensorRegistry.getManualProvider(type)
                val event = manualProvider.submitReading(
                    value = parsed,
                    unit = unit,
                    metricSubType = metricSubType,
                    calibrated = calibrated,
                    frequencyBandHz = frequencyBandHz
                )
                val point = targetPoint
                val sessionId = UUID.randomUUID().toString()
                val measurement = Measurement(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    value = event.value,
                    unit = event.unit,
                    timestamp = event.timestampMs,
                    source = DataSource.MANUAL,
                    calibrated = calibrated,
                    locationId = point?.id,
                    sessionId = sessionId,
                    metricSubType = metricSubType,
                    frequencyBandHz = frequencyBandHz,
                    dayPeriod = dayPeriod,
                    isIndoor = isIndoor,
                    season = season,
                    isVerticalWindowPlane = isVerticalWindowPlane,
                    isSuddenPeak = false
                )
                val eval = withContext(ioDispatcher) {
                    monitoringRepository.evaluateMeasurement(measurement, point)
                }
                val session = MonitoringSession(
                    id = sessionId,
                    pollutionType = type,
                    source = DataSource.MANUAL,
                    pointId = point?.id,
                    startTime = event.timestampMs,
                    endTime = event.timestampMs,
                    durationSec = 1,
                    unit = event.unit,
                    minValue = event.value,
                    maxValue = event.value,
                    avgValue = event.value,
                    calibrated = calibrated,
                    evaluationStatus = eval.status,
                    standardId = eval.standardId,
                    notes = buildString {
                        append("外部仪器手动录入")
                        if (type == PollutionType.LIGHT) {
                            appendLine().append(LIGHT_ZONE_NOTE)
                                .append(point?.lightZoneCode?.takeIf(String::isNotBlank) ?: "未指定")
                        }
                        instrument.trim().take(60).takeIf(String::isNotEmpty)?.let { append("\n仪器 ").append(it) }
                        measurementSetup.trim().take(120).takeIf(String::isNotEmpty)?.let { append("\n测点条件 ").append(it) }
                    },
                    title = title.trim().take(60)
                )
                withContext(ioDispatcher) {
                    monitoringRepository.saveSessionWithMeasurements(session, listOf(measurement))
                }
                showToast("已保存手动录入记录")
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                showToast("保存手动录入记录失败")
            } finally {
                isManualSubmitInFlight.set(false)
                _uiState.update { it.copy(isSubmittingManual = false) }
            }
        }
    }

    // Tab 2 Controls
    fun previewThresholds(noiseThresholdDb: Double, lightThresholdLx: Double) {
        if (!noiseThresholdDb.isFinite() || !lightThresholdLx.isFinite() || lightThresholdLx < 0.0) {
            return
        }
        thresholdPreviewFlow.value = noiseThresholdDb to lightThresholdLx
    }

    fun commitThresholdPreview() {
        val (noiseDb, lightLx) = thresholdPreviewFlow.value ?: return
        updateThresholds(noiseDb, lightLx)
    }

    fun updateThresholds(noiseThresholdDb: Double, lightThresholdLx: Double) {
        if (!noiseThresholdDb.isFinite() || !lightThresholdLx.isFinite() || lightThresholdLx < 0.0) {
            showToast("预警阈值必须为有效有限数值")
            return
        }
        val targetPair = noiseThresholdDb to lightThresholdLx
        thresholdPreviewFlow.value = targetPair
        viewModelScope.launch {
            settingsDataStore.setThresholds(noiseThresholdDb, lightThresholdLx)
            if (thresholdPreviewFlow.value == targetPair) {
                thresholdPreviewFlow.value = null
            }
        }
    }

    fun togglePolicy(policyId: String, enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setPolicyToggle(policyId, enabled)
            val title = _uiState.value.strategyToggles.firstOrNull { it.id == policyId }?.title ?: "策略"
            showToast("$title${if (enabled) "已开启" else "已关闭"}")
        }
    }

    fun updateControlDistance(distanceMeters: Double) {
        if (!distanceMeters.isFinite()) {
            showToast("控制距离必须为有效有限数值")
            return
        }
        val clamped = distanceMeters.coerceIn(1.0, 50.0)
        val eval = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = clamped,
            barrierOn = false,
            insertionLossDb = 0.0
        )
        _uiState.update {
            it.copy(
                controlDistanceMeters = clamped,
                controlAttenuationDb = -eval.attenuationDb
            )
        }
    }

    // Tab 3 Ask Shell
    fun updateAskComposerInput(text: String) {
        _uiState.update { it.copy(askComposerInput = text) }
    }

    fun insertCurrentSnapshotToComposer() {
        val s = _uiState.value
        val siteName = s.activePoint?.name ?: "实验楼 3F"
        val valText = s.currentValue?.let { formatFactorValue(s.activeFactor, it) } ?: "--"
        val snapshotPrompt = "分析 $siteName 当前 ${s.activeFactor.labelZh} $valText ${s.currentUnit} 的控制建议"
        _uiState.update { it.copy(askComposerInput = snapshotPrompt) }
    }

    fun sendAskQuestion(overrideQuestion: String? = null) {
        val raw = (overrideQuestion ?: _uiState.value.askComposerInput).trim()
        if (raw.isEmpty()) return

        val stateSnapshot = _uiState.value
        val reply = buildOfflineP0AdvisorReply(raw, stateSnapshot)
        val userMsg = ChatMessageUi(id = UUID.randomUUID().toString(), isUser = true, text = raw)
        val aiMsg = ChatMessageUi(id = UUID.randomUUID().toString(), isUser = false, text = reply)

        _uiState.update {
            it.copy(
                askComposerInput = if (overrideQuestion == null) "" else it.askComposerInput,
                chatMessages = it.chatMessages + userMsg + aiMsg
            )
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun dismissToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    @VisibleForTesting
    internal fun closeForTests() {
        onCleared()
    }

    override fun onCleared() {
        super.onCleared()
        initJob?.cancel()
        initJob = null
        pendingStopJob?.cancel()
        pendingStopJob = null
        manualSubmitJob?.cancel()
        manualSubmitJob = null
        isManualSubmitInFlight.set(false)
        calibrationSaveJob?.cancel()
        calibrationSaveJob = null
        isCalibrationSaveInFlight.set(false)
        val provider = activeProvider
        activeProvider = null
        collectionJob?.cancel()
        captureTimer?.cancel()
        collectionJob = null
        if (provider != null) {
            kotlinx.coroutines.CoroutineScope(ioDispatcher).launch {
                try {
                    provider.stop()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun applyEvaluationPeriod(
        measurement: Measurement,
        effectiveDayPeriod: DayPeriod
    ): Measurement {
        return when (measurement.type) {
            PollutionType.NOISE, PollutionType.VIBRATION -> {
                if (effectiveDayPeriod == DayPeriod.DAYTIME || effectiveDayPeriod == DayPeriod.NIGHTTIME) {
                    measurement.copy(dayPeriod = effectiveDayPeriod)
                } else {
                    measurement
                }
            }
            else -> measurement
        }
    }

    private fun eventToMeasurement(
        event: SensorReadingEvent,
        pointId: String?,
        dayPeriod: DayPeriod
    ): Measurement = Measurement(
        id = "live_preview_${event.pollutionType.name}",
        type = event.pollutionType,
        value = event.value,
        unit = event.unit,
        timestamp = event.timestampMs,
        source = event.source,
        calibrated = event.calibrated,
        locationId = pointId,
        metricSubType = event.metricSubType,
        frequencyBandHz = event.frequencyBandHz,
        dayPeriod = dayPeriod,
        isSuddenPeak = false
    )

    private fun buildOfflineP0AdvisorReply(q: String, state: MonitorUiState): String {
        val siteName = state.activePoint?.name ?: "实验楼 3F"
        val currentVal = state.currentValue?.let { formatFactorValue(state.activeFactor, it) } ?: "--"
        return when {
            q.contains("3096") -> {
                "根据《声环境质量标准》（GB 3096—2008），1 类声环境功能区（居住、文教科研）限值为：\n\n" +
                    "• 昼间（06:00–22:00）：≤ 55 dB(A)\n" +
                    "• 夜间（22:00–06:00）：≤ 45 dB(A)\n" +
                    "• 突发噪声最大声级不得超过限值 15 dB。"
            }
            q.contains("电磁") || q.contains("8702") -> {
                "依据 GB 8702—2014，工频（50 Hz）公众曝露控制限值为电场强度 4000 V/m、磁感应强度 100 μT；高频段（0.1–3 MHz）电场限值 40 V/m。\n\n" +
                    "1. 污染源控制：合理布局配电与发射设备并加强接地屏蔽；\n" +
                    "2. 传播途径控制：保持安全距离并采用金属网/屏蔽罩衰减；\n" +
                    "3. 接收端防护：严禁以手机磁力计替代专业射频场强仪评价。"
            }
            q.contains("振动") || q.contains("隔振") -> {
                "针对实验室低频风机振动控制，建议按五段式工程原则实施：\n\n" +
                    "1. 污染源控制：核对风机转子动平衡并降低激振频率；\n" +
                    "2. 传播途径控制：依据单自由度传递率模型，选取固有频率远低于激振频率（频率比 r > √2）的弹簧/橡胶隔振器；\n" +
                    "3. 接收端防护：精密仪器台加装独立浮筑隔振基础。"
            }
            else -> {
                "已结合「$siteName」当前监测数据整理建议：\n\n" +
                    "• 当前 ${state.activeFactor.labelZh}：$currentVal ${state.currentUnit}（${state.heroEvaluation.status.labelZh}）\n" +
                    "1. 污染源控制：优先降噪减振或限制高功率设备运行时段；\n" +
                    "2. 传播途径控制：设置隔声屏障、吸声饰面或拉大空间距离；\n" +
                    "3. 接收端防护与评价：完整五段式知识库检索引擎将在 M5 全面接入。"
            }
        }
    }

    private fun resolveDefaultDayPeriod(hourOfDay: Int): DayPeriod {
        return if (hourOfDay in 6..21) DayPeriod.DAYTIME else DayPeriod.NIGHTTIME
    }

    private fun defaultUnitFor(type: PollutionType, aWeightingEnabled: Boolean): String {
        return if (type == PollutionType.NOISE && !aWeightingEnabled) "dB" else type.defaultUnit
    }

    private fun formatFactorValue(type: PollutionType, value: Double): String {
        return when (type) {
            PollutionType.NOISE -> String.format(Locale.US, "%.1f", value)
            PollutionType.LIGHT -> String.format(Locale.US, "%.0f", value)
            PollutionType.VIBRATION -> String.format(Locale.US, "%.2f", value)
            PollutionType.THERMAL -> String.format(Locale.US, "%.1f", value)
            PollutionType.ELECTROMAGNETIC -> String.format(Locale.US, "%.2f", value)
        }
    }

    private data class LiveSessionSnapshot(
        val isActive: Boolean = false,
        val pollutionType: PollutionType = PollutionType.NOISE,
        val source: DataSource? = null,
        val lastEvent: SensorReadingEvent? = null,
        val elapsedSec: Int = 0,
        val minValue: Double? = null,
        val maxValue: Double? = null,
        val avgValue: Double? = null,
        val leqValue: Double? = null,
        val recentValues: List<Double> = emptyList(),
        val clippingDetected: Boolean = false,
        val agcAnomalyDetected: Boolean = false,
        val anomalyMessage: String? = null
    )

    private data class MonitorDisplayInputs(
        val selection: MonitorSelection,
        val periodOverride: DayPeriod?,
        val live: LiveSessionSnapshot,
        val thresholdPreview: Pair<Double, Double>?,
        val savedSessions: List<MonitoringSession>
    )

    private data class MonitorSelection(
        val settings: UserSettings,
        val points: List<MonitoringPoint>,
        val activePoint: MonitoringPoint?,
        val activeFactor: PollutionType,
        val latest: Measurement?,
        val latestTrend: List<Double>
    )

    companion object {
        private fun buildStrategyToggles(settings: UserSettings): List<StrategyToggleUi> = listOf(
            StrategyToggleUi(
                id = "night",
                title = "夜间严控模式",
                description = "22:00 后自动切入 45 dB 噪声阈值",
                enabled = settings.policyNightStrict
            ),
            StrategyToggleUi(
                id = "spectrum",
                title = "低频频谱识别",
                description = "分离 100 Hz 以下风机与变压器噪声",
                enabled = settings.policyLowFreqSpectrum
            ),
            StrategyToggleUi(
                id = "glare",
                title = "室外眩光遮蔽提醒",
                description = "干扰光超限时推送百叶遮光建议",
                enabled = settings.policyOutdoorGlareAlert
            ),
            StrategyToggleUi(
                id = "emf",
                title = "电磁曝露预警",
                description = "场强达到国标 60% 时静默提示",
                enabled = settings.policyEmfExposureAlert
            )
        )

        private fun initialAdvisorMessages(): List<ChatMessageUi> = listOf(
            ChatMessageUi(
                id = "init_q",
                isUser = true,
                text = "实验楼 3F 空调外机低频噪声偏高，优先采取哪种物理降噪措施？"
            ),
            ChatMessageUi(
                id = "init_a",
                isUser = false,
                text = "针对空调外机产生的低频（63–250 Hz）噪声与结构传声，建议按成本收益排序分三步控制：\n\n" +
                    "1. 源头隔振：在机组底座加装固有频率 ≤ 5 Hz 的弹簧减振器，通常可削减 8–12 dB 结构传声；\n" +
                    "2. 传播阻隔：在面向窗户一侧设置 1.5 倍机高的微穿孔板声屏障，实测降噪约 5–8 dB；\n" +
                    "3. 吸声处理：外机井道内壁敷设防潮离心玻璃棉吸声体，削弱混响叠加。"
            )
        )
    }
}
