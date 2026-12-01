package com.ecosense.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.data.exchange.XLSX_MIME
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.model.recordsAt
import com.ecosense.app.feature.advisor.AiAdvisorScreen
import com.ecosense.app.feature.advisor.AiAdvisorViewModel
import com.ecosense.app.feature.advisor.AiConnectionDialog
import com.ecosense.app.feature.advisor.AiRecordPickerDialog
import com.ecosense.app.feature.advisor.AiSendPreviewDialog
import com.ecosense.app.feature.advisor.ConversationManagerDialog
import com.ecosense.app.feature.advisor.ReferenceLibraryDialog
import com.ecosense.app.feature.monitor.AnalysisPdf
import com.ecosense.app.feature.monitor.BatchDeleteRecordsDialog
import com.ecosense.app.feature.monitor.CalibrationSheet
import com.ecosense.app.feature.monitor.ExcelAiImportDialog
import com.ecosense.app.feature.monitor.ManualInputSheet
import com.ecosense.app.feature.monitor.MonitorScreen
import com.ecosense.app.feature.monitor.MonitorViewModel
import com.ecosense.app.feature.monitor.MonitorExperimentCard
import com.ecosense.app.feature.monitor.NoiseGovernanceRecordDialog
import com.ecosense.app.feature.monitor.NoiseGovernancePlanDialog
import com.ecosense.app.feature.monitor.NoiseGovernancePicker
import com.ecosense.app.feature.monitor.NoiseGovernanceWorkspace
import com.ecosense.app.feature.monitor.NoisePlanPicker
import com.ecosense.app.feature.monitor.MonitorRecordHistory
import com.ecosense.app.feature.monitor.NoiseLabViewModel
import com.ecosense.app.feature.monitor.RecordAnalysisScreen
import com.ecosense.app.feature.monitor.RecordComparisonPicker
import com.ecosense.app.feature.monitor.RecordComparisonPickRequest
import com.ecosense.app.feature.monitor.RecordExportDialog
import com.ecosense.app.ui.shell.EcoSenseShell
import com.ecosense.app.ui.shell.ManagedLocationItem
import com.ecosense.app.ui.shell.EcoSenseTab
import com.ecosense.app.ui.shell.FEEDBACK_EMAIL
import com.ecosense.app.ui.shell.SystemSettingsDialog
import com.ecosense.app.ui.theme.EcoSenseTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MonitorViewModel by viewModels {
        (application as EcoSenseApplication).container.monitorViewModelFactory
    }
    private val advisorViewModel: AiAdvisorViewModel by viewModels {
        (application as EcoSenseApplication).container.advisorViewModelFactory
    }
    private val noiseLabViewModel: NoiseLabViewModel by viewModels {
        viewModelFactory { initializer {
            val container = (application as EcoSenseApplication).container
            NoiseLabViewModel(container.experimentRepository) { id -> container.monitoringRepository.loadRecords(listOf(id)).singleOrNull() }
        } }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.finishActiveMonitoring()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val view = LocalView.current

            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window
                    if (window != null) {
                        if (uiState.isMonitoring) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        val controller = WindowCompat.getInsetsController(window, view)
                        controller.isAppearanceLightStatusBars = !uiState.isDarkTheme
                        controller.isAppearanceLightNavigationBars = !uiState.isDarkTheme
                    }
                }
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                viewModel.onAudioPermissionResult(granted)
            }

            LaunchedEffect(uiState.requestAudioPermissionSignal) {
                if (uiState.requestAudioPermissionSignal > 0L) {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            EcoSenseTheme(darkTheme = uiState.isDarkTheme) {
                EcoSenseRoute(viewModel, advisorViewModel, noiseLabViewModel)
            }
        }
    }
}

@Composable
internal fun EcoSenseRoute(viewModel: MonitorViewModel, advisor: AiAdvisorViewModel, noiseLab: NoiseLabViewModel? = null) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val records by viewModel.records.collectAsStateWithLifecycle()
    val aiState by advisor.state.collectAsStateWithLifecycle()
    val reports by advisor.reportStates.collectAsStateWithLifecycle()
    val excelReview by viewModel.excelAiImport.collectAsStateWithLifecycle()
    val aiPreview = aiState.preview.takeIf { uiState.activeTab == EcoSenseTab.ADVISOR }
    val context = LocalContext.current
    var systemSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var aiConnectionOpen by rememberSaveable { mutableStateOf(false) }
    var aiRecordPicker by rememberSaveable { mutableStateOf(false) }
    var conversationsOpen by rememberSaveable { mutableStateOf(false) }
    var libraryOpen by rememberSaveable { mutableStateOf(false) }
    var libraryArticle by rememberSaveable { mutableStateOf<String?>(null) }
    var batchDeleteOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var preferExperimentAnalysis by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var selectedExperimentId by rememberSaveable { mutableStateOf<String?>(null) }
    var manageExperiments by rememberSaveable { mutableStateOf(false) }
    var openExperiment by rememberSaveable { mutableStateOf(false) }
    var pendingExport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var pendingImport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var pendingPdf by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    val showReference: (String) -> Unit = { id -> libraryArticle = id; libraryOpen = true }
    val locationRecords = remember(records, uiState.activePoint?.id, uiState.points) {
        recordsAt(records, uiState.activePoint?.id, uiState.points)
    }
    val factorRecords = remember(locationRecords, uiState.activeFactor) {
        locationRecords.filter { it.pollutionType == uiState.activeFactor }
    }
    val experimentHistory = noiseLab?.history?.collectAsStateWithLifecycle()?.value.orEmpty()
    val noiseFactor = uiState.activeFactor == PollutionType.NOISE
    val factorExperiments = experimentHistory.filter {
        it.pollutionType == uiState.activeFactor && it.pointId == uiState.activePoint?.id
    }
    val experimentsAvailable = factorExperiments.isNotEmpty() || (noiseFactor && preferExperimentAnalysis == true)
    val showExperimentAnalysis = experimentsAvailable && (preferExperimentAnalysis ?: factorRecords.isEmpty())
    val selectedExperiment = factorExperiments.firstOrNull { it.id == selectedExperimentId } ?: factorExperiments.firstOrNull()
    val locationItems = remember(records, experimentHistory, manageExperiments) {
        if (manageExperiments) experimentHistory.map {
            ManagedLocationItem(it.id, it.title, it.pointId, "${it.pollutionType.labelZh} · 教学模拟")
        } else records.map {
            ManagedLocationItem(it.id, it.displayTitle(), it.pointId, "${it.pollutionType.labelZh} · ${it.sourceLabel()}")
        }
    }
    val deleteExperiments: (Set<String>, () -> Unit) -> Unit = { ids, onDeleted ->
        if (noiseLab != null && ids.isNotEmpty()) viewModel.manageLocations("删除实验失败，请重试") {
            val count = noiseLab.delete(ids)
            if (selectedExperimentId in ids) selectedExperimentId = null
            onDeleted()
            viewModel.showToast("已删除 $count 项实验")
        }
    }
    var comparePicker by remember { mutableStateOf<RecordComparisonPickRequest?>(null) }
    var noisePicker by remember { mutableStateOf<NoiseGovernancePicker?>(null) }
    var noisePlanPicker by remember { mutableStateOf<NoisePlanPicker?>(null) }
    val experimentUiState = rememberSaveableStateHolder()
    val selectedAnalysis = factorRecords.firstOrNull { it.id == uiState.analysisRecordId } ?: factorRecords.firstOrNull()
    LaunchedEffect(uiState.activeTab, selectedAnalysis?.id, showExperimentAnalysis) {
        if (uiState.activeTab == EcoSenseTab.ANALYSIS && !showExperimentAnalysis) {
            selectedAnalysis?.id?.let(advisor::loadAnalysisNote)
        }
    }
    val openExcel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val options = pendingImport
        pendingImport = null
        if (options != null && uri != null) {
            val target = ExcelImportTarget(
                options[0].ifEmpty { null }, PollutionType.valueOf(options[1]),
                options[2], options[3], options[4]
            )
            val input = { context.contentResolver.openInputStream(uri) ?: error("无法打开工作簿") }
            if (options.getOrNull(5) == "ai") viewModel.beginAiExcelImport(target, input)
            else viewModel.beginExcelImport(target, input)
        }
    }
    val launchImport: (PollutionType, String, String, String, String) -> Unit = { type, unit, metric, title, mode ->
        pendingImport = arrayListOf(uiState.manualPointId.orEmpty(), type.name, unit, metric, title, mode)
        openExcel.launch(arrayOf(XLSX_MIME, "application/octet-stream"))
    }
    val createExcel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        val selected = pendingExport
        pendingExport = null
        if (selected != null && uri != null) {
            viewModel.beginExcelExport(selected, context.cacheDir) {
                context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
            }
        }
    }
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(AnalysisPdf.MIME)) { uri ->
        val selection = pendingPdf
        pendingPdf = null
        if (selection != null && uri != null) {
            val id = selection[1]
            val output = {
                context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
            }
            if (selection[0] == "experiment") {
                val experiment = experimentHistory.firstOrNull { it.id == id }
                if (experiment == null) viewModel.showToast("该实验已不可用，请重新选择")
                else {
                    val place = uiState.points.firstOrNull { it.id == experiment.pointId }?.name
                    viewModel.beginExperimentPdfExport(context.applicationContext, experiment, place, output)
                }
            } else {
                val note = advisor.reportStates.value[id]?.note
                val references = note?.sourceIds.orEmpty().mapNotNull { advisor.referenceLibrary[it] }
                viewModel.beginAnalysisPdfExport(context.applicationContext, id, note, references, output)
            }
        }
    }

    EcoSenseShell(
        activeTab = uiState.activeTab,
        isDarkTheme = uiState.isDarkTheme,
        points = uiState.points,
        activePoint = uiState.activePoint,
        activeFactor = uiState.activeFactor,
        heroStatus = uiState.heroEvaluation.status,
        locationItems = locationItems,
        manageExperiments = manageExperiments,
        onChangeLocationMode = { manageExperiments = it },
        selectedRecordId = if (manageExperiments) selectedExperiment?.id else uiState.analysisRecordId,
        toastMessage = uiState.toastMessage,
        onSelectTab = viewModel::selectTab,
        onSelectSite = { point ->
            if (uiState.activeTab == EcoSenseTab.ANALYSIS) preferExperimentAnalysis = manageExperiments
            viewModel.selectPoint(point.id)
        },
        onSelectFactor = viewModel::selectFactor,
        isManagingLocations = uiState.isManagingLocations,
        onSaveLocation = viewModel::saveLocation,
        onDeleteLocation = viewModel::deleteLocation,
        onSetLocationZone = viewModel::setNoiseZone,
        onAddRecord = { pointId ->
            if (manageExperiments) {
                noiseLab?.startNew(pointId)
                openExperiment = true
                viewModel.selectFactor(PollutionType.NOISE)
                viewModel.selectPoint(pointId)
                viewModel.selectTab(EcoSenseTab.MONITOR)
            } else viewModel.addRecordAt(pointId)
        },
        onSelectRecord = { id ->
            if (manageExperiments) experimentHistory.firstOrNull { it.id == id }?.let {
                selectedExperimentId = it.id
                preferExperimentAnalysis = true
                viewModel.selectFactor(it.pollutionType)
                viewModel.selectPoint(it.pointId)
                viewModel.selectTab(EcoSenseTab.ANALYSIS)
            } else records.firstOrNull { it.id == id }?.let {
                preferExperimentAnalysis = false
                viewModel.selectRecord(it)
            }
        },
        onRenameRecord = { id, title, onSaved ->
            val name = title.trim()
            if (!manageExperiments) viewModel.renameRecord(id, name, onSaved)
            else if (noiseLab != null && name.length in 1..60) viewModel.manageLocations("实验改名失败，请重试") {
                check(noiseLab.rename(id, name))
                onSaved()
                viewModel.showToast("实验已改名")
            }
        },
        onDeleteRecord = { id ->
            if (manageExperiments) deleteExperiments(setOf(id)) {} else viewModel.deleteRecord(id)
        },
        onOpenBatchDelete = { batchDeleteOpen = true },
        onOpenSettings = { systemSettingsOpen = true },
        onOpenSampling = viewModel::openCalibrationSheet,
        onOpenExport = {
            if (uiState.isTransferringRecords) viewModel.showToast("正在处理 Excel，请稍候")
            else exportOpen = true
        },
        onOpenConversationManager = { conversationsOpen = true },
        onOpenAdvisorLibrary = { libraryArticle = null; libraryOpen = true },
        onNewConversation = advisor::newConversation,
        canStartConversation = !aiState.historyLoading,
        analysisExportEnabled = (if (showExperimentAnalysis) selectedExperiment != null else selectedAnalysis != null) &&
            !uiState.isTransferringRecords && pendingPdf == null,
        onOpenAnalysisExport = {
            if (showExperimentAnalysis) selectedExperiment?.let {
                pendingPdf = arrayListOf("experiment", it.id)
                createPdf.launch(AnalysisPdf.fileName("实验报告-${it.title}"))
            } else selectedAnalysis?.let {
                pendingPdf = arrayListOf("record", it.id)
                createPdf.launch(AnalysisPdf.fileName(it.displayTitle()))
            }
        },
        onToggleTheme = viewModel::toggleTheme,
        onShowToast = viewModel::showToast,
        onDismissToast = viewModel::dismissToast,
        isExternalModalOpen = uiState.showManualInputSheet || uiState.showCalibrationSheet ||
            systemSettingsOpen || exportOpen || batchDeleteOpen || aiConnectionOpen ||
            aiRecordPicker || aiPreview != null || excelReview != null || conversationsOpen || libraryOpen ||
            comparePicker != null || noisePicker != null || noisePlanPicker != null,
        isExternalActionInFlight = uiState.isSubmittingManual || uiState.isSavingCalibration,
        modalSheetsContent = {
            comparePicker?.let { RecordComparisonPicker(it) { comparePicker = null } }
            noisePicker?.let { request ->
                experimentUiState.SaveableStateProvider("noise-picker:${request.retest}:${request.pointId.orEmpty()}") {
                    NoiseGovernanceRecordDialog(request) { noisePicker = null }
                }
            }
            noisePlanPicker?.let { request -> NoiseGovernancePlanDialog(request) { noisePlanPicker = null } }
            if (batchDeleteOpen) {
                BatchDeleteRecordsDialog(
                    sessions = locationItems,
                    points = uiState.points,
                    experiments = manageExperiments,
                    isDeleting = uiState.isManagingLocations,
                    onDismiss = { batchDeleteOpen = false },
                    onDelete = { ids ->
                        val onDeleted = { batchDeleteOpen = false }
                        if (manageExperiments) deleteExperiments(ids, onDeleted)
                        else viewModel.deleteRecords(ids, onDeleted)
                    }
                )
            }
            if (systemSettingsOpen) {
                SystemSettingsDialog(
                    aiOnDevice = aiState.onDevice,
                    onDismiss = { systemSettingsOpen = false },
                    onOpenAiConnection = {
                        systemSettingsOpen = false
                        aiConnectionOpen = true
                    },
                    onFeedback = {
                        context.getSystemService(ClipboardManager::class.java)?.let { clipboard ->
                            clipboard.setPrimaryClip(ClipData.newPlainText("EcoSense 反馈邮箱", FEEDBACK_EMAIL))
                            viewModel.showToast("已复制反馈邮箱")
                        }
                    },
                    onOpenPermissions = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            systemSettingsOpen = false
                            viewModel.showToast("无法打开 Android 应用设置")
                        }
                    }
                )
            }
            if (aiConnectionOpen) {
                AiConnectionDialog(aiState, advisor::saveCredential, advisor::clearCredential, advisor::testConnection) {
                    aiConnectionOpen = false
                    systemSettingsOpen = true
                }
            }
            if (conversationsOpen) ConversationManagerDialog(
                aiState,
                onOpen = { advisor.openConversation(it); conversationsOpen = false },
                onRename = advisor::renameConversation,
                onDelete = advisor::deleteConversation,
                onDismiss = { conversationsOpen = false }
            )
            if (libraryOpen) ReferenceLibraryDialog(
                advisor.referenceLibrary, libraryArticle, onSelect = { libraryArticle = it },
                onOpenOriginal = { url ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: ActivityNotFoundException) {
                        libraryOpen = false
                        viewModel.showToast("设备未找到可打开原文的浏览器")
                    }
                },
                onAsk = {
                    advisor.editDraft(when {
                        it.id.startsWith("lab-") -> "请给出《${it.title}》（${it.code}）的实验方案。"
                        it.id.startsWith("calc-") -> "请给出《${it.title}》的计算模板和例题。"
                        else -> "请解释 ${it.code}《${it.title}》的适用范围和测量要点。"
                    })
                    libraryOpen = false
                    viewModel.selectTab(EcoSenseTab.ADVISOR)
                },
                onDismiss = { libraryOpen = false }
            )
            if (aiRecordPicker) {
                AiRecordPickerDialog(records, uiState.points, aiState.selectedIds, experimentHistory,
                    aiState.selectedExperimentIds, aiState.onDevice, onPick = { ids, experimental ->
                        if (experimental) advisor.selectExperiments(ids) else advisor.selectRecords(ids)
                        aiRecordPicker = false
                    }, onDismiss = { aiRecordPicker = false })
            }
            aiPreview?.let { AiSendPreviewDialog(it, advisor::confirmSend, advisor::dismissPreview, aiState.onDevice) }
            CalibrationSheet(
                isOpen = uiState.showCalibrationSheet,
                includeNoiseSettings = uiState.activeFactor == PollutionType.NOISE,
                initialOffsetDb = uiState.calibrationOffsetDb,
                initialIsCalibrated = uiState.isCalibrated,
                initialAWeighting = uiState.aWeightingEnabled,
                initialSampleRateHz = uiState.sampleRateHz,
                initialDurationSec = uiState.targetDurationSec,
                currentDbfs = uiState.currentDbfs,
                isSaving = uiState.isSavingCalibration,
                onDismiss = viewModel::dismissCalibrationSheet,
                onSave = viewModel::saveCalibrationSettings
            )
            ManualInputSheet(
                isOpen = uiState.showManualInputSheet,
                initialType = uiState.activeFactor,
                initialDayPeriod = uiState.dayPeriod,
                lightZone = uiState.points.firstOrNull { it.id == uiState.manualPointId }?.lightZoneCode,
                isSubmitting = uiState.isSubmittingManual || uiState.isTransferringRecords,
                onDismiss = viewModel::dismissManualInputSheet,
                onImport = { type, unit, metric, title -> launchImport(type, unit, metric, title, "standard") },
                onAiImport = { type, unit, metric, title -> launchImport(type, unit, metric, title, "ai") },
                onSubmit = viewModel::submitManualMeasurement
            )
            excelReview?.let {
                ExcelAiImportDialog(
                    it, uiState.isTransferringRecords, viewModel::selectAiExcelSheet,
                    viewModel::previewAiExcel, viewModel::confirmAiExcelImport, viewModel::dismissAiExcelImport
                )
            }
            if (exportOpen) {
                RecordExportDialog(
                    locationRecords, uiState.activePoint?.name, onDismiss = { exportOpen = false },
                    onExport = { ids ->
                        pendingExport = ArrayList(ids)
                        exportOpen = false
                        createExcel.launch("EcoSense-${System.currentTimeMillis()}.xlsx")
                    }
                )
            }
        }
    ) { tab, contentPadding ->
        when (tab) {
            EcoSenseTab.MONITOR -> MonitorScreen(
                uiState = uiState,
                contentPadding = contentPadding,
                onToggleDayPeriod = viewModel::toggleDayPeriod,
                onSelectChartMode = viewModel::setChartMode,
                onStartOrStop = viewModel::startOrStopMonitoring,
                onOpenManualInput = { viewModel.openManualInputSheet() },
                onOpenCalibration = viewModel::openCalibrationSheet,
                onSetNoiseZone = viewModel::setNoiseZone,
                vibrationWindow = if (uiState.activeFactor == PollutionType.VIBRATION) {
                    viewModel.vibrationWindow.collectAsStateWithLifecycle().value
                } else null
            ) {
                experimentUiState.SaveableStateProvider("experiment-card") {
                    MonitorExperimentCard(
                        unifiedNoise = noiseFactor && noiseLab != null,
                        point = uiState.activePoint,
                        openRequested = openExperiment,
                        onOpened = { openExperiment = false }
                    ) {
                        val pointId = uiState.activePoint?.id
                        if (noiseFactor && noiseLab != null) NoiseGovernanceWorkspace(
                            viewModel = noiseLab, monitor = viewModel, pointId = pointId, sessions = factorRecords,
                            plans = factorExperiments, monitoring = uiState.isMonitoring,
                            onPick = { noisePicker = it },
                            onPickPlan = { noisePlanPicker = it },
                            onReview = { id ->
                                selectedExperimentId = id
                                preferExperimentAnalysis = true
                                viewModel.selectTab(EcoSenseTab.ANALYSIS)
                            }
                        )
                        else experimentUiState.SaveableStateProvider("history:${uiState.activeFactor.name}:${pointId.orEmpty()}") {
                            MonitorRecordHistory(
                                factor = uiState.activeFactor,
                                pointId = pointId,
                                sessions = factorRecords,
                                viewModel = viewModel,
                                onOpenAnalysis = {
                                    preferExperimentAnalysis = false
                                    viewModel.selectRecord(it)
                                },
                                onComparePick = { comparePicker = it }
                            )
                        }
                    }
                }
            }
            EcoSenseTab.ANALYSIS -> RecordAnalysisScreen(
                pointLabel = uiState.activePoint?.name,
                factor = uiState.activeFactor,
                sessions = factorRecords,
                selectedId = selectedAnalysis?.id,
                padding = contentPadding,
                onSelect = viewModel::selectRecord,
                onAskAi = advisor::generateAnalysisNote,
                loadRecord = viewModel::loadRecord,
                loadEvaluation = viewModel::loadRecordEvaluation,
                reportState = selectedAnalysis?.id?.let(reports::get),
                references = advisor.referenceLibrary,
                onReference = showReference,
                onStopReport = advisor::stopAnalysisNote,
                experiments = factorExperiments,
                experimentAnalysisAvailable = experimentsAvailable,
                showExperimentAnalysis = showExperimentAnalysis,
                selectedExperimentId = selectedExperiment?.id,
                onChangeAnalysisMode = { preferExperimentAnalysis = it },
                onSelectExperiment = { selectedExperimentId = it },
                onContinueExperiment = if (noiseLab != null) { experiment ->
                    noiseLab.reopen(experiment.id, experiment.pointId)
                    openExperiment = true
                    viewModel.selectTab(EcoSenseTab.MONITOR)
                } else null
            )
            EcoSenseTab.ADVISOR -> AiAdvisorScreen(
                state = aiState, records = records, padding = contentPadding,
                references = advisor.referenceLibrary,
                onReference = showReference,
                onPickRecords = { aiRecordPicker = true },
                onDetach = { advisor.selectRecords(emptyList()) },
                onEdit = advisor::editDraft,
                onSend = advisor::prepareSend,
                onStop = advisor::stop,
                experiments = experimentHistory
            )
        }
    }
}
