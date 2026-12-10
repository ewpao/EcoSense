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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.data.exchange.ExportFormat
import com.ecosense.app.core.data.exchange.XLSX_MIME
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.model.recordsAt
import com.ecosense.app.feature.advisor.LocalModelDialog
import com.ecosense.app.feature.advisor.PocketEngine
import com.ecosense.app.feature.advisor.AiAdvisorScreen
import com.ecosense.app.feature.advisor.AiAdvisorViewModel
import com.ecosense.app.feature.advisor.AiConnectionDialog
import com.ecosense.app.feature.advisor.AiRecordPickerDialog
import com.ecosense.app.feature.advisor.AiSendPreviewDialog
import com.ecosense.app.feature.advisor.ByokConnectionDialog
import com.ecosense.app.feature.advisor.ConversationManagerDialog
import com.ecosense.app.feature.advisor.GovernanceGuideDialog
import com.ecosense.app.feature.advisor.ReferenceLibraryDialog
import com.ecosense.app.feature.advisor.governanceQuestion
import com.ecosense.app.feature.monitor.BatchDeleteRecordsDialog
import com.ecosense.app.feature.monitor.CalibrationSheet
import com.ecosense.app.feature.monitor.ExcelAiImportDialog
import com.ecosense.app.feature.monitor.ExportDestination
import com.ecosense.app.feature.monitor.ExportSubject
import com.ecosense.app.feature.monitor.ManualInputSheet
import com.ecosense.app.feature.monitor.MonitorScreen
import com.ecosense.app.feature.monitor.MonitorViewModel
import com.ecosense.app.feature.monitor.MonitorExperimentCard
import com.ecosense.app.feature.monitor.NoiseGovernanceRecordDialog
import com.ecosense.app.feature.monitor.ExperimentPlanDialog
import com.ecosense.app.feature.monitor.ExperimentPlanPicker
import com.ecosense.app.feature.monitor.NoiseGovernancePicker
import com.ecosense.app.feature.monitor.NoiseGovernanceWorkspace
import com.ecosense.app.feature.monitor.MonitorRecordHistory
import com.ecosense.app.feature.monitor.NoiseLabViewModel
import com.ecosense.app.feature.monitor.RecordAnalysisScreen
import com.ecosense.app.feature.monitor.RecordComparisonPicker
import com.ecosense.app.feature.monitor.RecordComparisonPickRequest
import com.ecosense.app.feature.monitor.RecordExportDialog
import com.ecosense.app.feature.monitor.ReportExportDialog
import com.ecosense.app.feature.monitor.SimulationLabViewModel
import com.ecosense.app.feature.monitor.SimulationLabWorkspace
import com.ecosense.app.feature.monitor.SimulationScope
import com.ecosense.app.feature.monitor.TeachingSimulation
import com.ecosense.app.feature.monitor.exportDocumentIntent
import com.ecosense.app.feature.monitor.fileShareIntent
import com.ecosense.app.ui.shell.EcoSenseShell
import com.ecosense.app.feature.campus.CampusMapDialog
import com.ecosense.app.ui.shell.ManagedLocationItem
import com.ecosense.app.ui.shell.EcoSenseTab
import com.ecosense.app.ui.shell.FEEDBACK_EMAIL
import com.ecosense.app.feature.update.AppUpdates
import com.ecosense.app.feature.update.UpdateDialog
import com.ecosense.app.feature.update.UpdateState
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
    private val simulationLabViewModel: SimulationLabViewModel by viewModels {
        viewModelFactory { initializer {
            val repository = (application as EcoSenseApplication).container.experimentRepository
            SimulationLabViewModel(repository::saveExperiment)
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
                val container = (application as EcoSenseApplication).container as? DefaultAppContainer
                EcoSenseRoute(viewModel, advisorViewModel, noiseLabViewModel, simulationLabViewModel,
                    container?.pocketEngine, container?.appUpdates)
            }
        }
    }
}

@Composable
internal fun EcoSenseRoute(
    viewModel: MonitorViewModel,
    advisor: AiAdvisorViewModel,
    noiseLab: NoiseLabViewModel? = null,
    simulationLab: SimulationLabViewModel? = null,
    localEngine: PocketEngine? = null,
    updater: AppUpdates? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val records by viewModel.records.collectAsStateWithLifecycle()
    val aiState by advisor.state.collectAsStateWithLifecycle()
    val reports by advisor.reportStates.collectAsStateWithLifecycle()
    val excelReview by viewModel.excelAiImport.collectAsStateWithLifecycle()
    val aiPreview = aiState.preview.takeIf { uiState.activeTab == EcoSenseTab.ADVISOR }
    val context = LocalContext.current
    var systemSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var campusMapOpen by rememberSaveable { mutableStateOf(false) }
    var aiConnectionOpen by rememberSaveable { mutableStateOf(false) }
    var manualUpdateOpen by rememberSaveable { mutableStateOf(false) }
    val updateState = updater?.state?.collectAsStateWithLifecycle()?.value ?: UpdateState.Idle
    LaunchedEffect(updater) { updater?.check(manual = false) }
    var localModelsOpen by rememberSaveable { mutableStateOf(false) }
    val localModels = localEngine?.models?.state?.collectAsStateWithLifecycle()?.value
    val openLocalModels = localEngine?.let { { localModelsOpen = true } }
    var aiRecordPicker by rememberSaveable { mutableStateOf(false) }
    var conversationsOpen by rememberSaveable { mutableStateOf(false) }
    var libraryOpen by rememberSaveable { mutableStateOf(false) }
    var libraryArticle by rememberSaveable { mutableStateOf<String?>(null) }
    var batchDeleteOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var governanceOpen by rememberSaveable { mutableStateOf(false) }
    var preferExperimentAnalysis by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var selectedExperimentId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteExperimentMode by rememberSaveable { mutableStateOf(false) }
    var openExperiment by rememberSaveable { mutableStateOf(false) }
    var newSimulationTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var pendingImport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var analysisExport by rememberSaveable { mutableStateOf<String?>(null) }
    val showReference: (String) -> Unit = { id -> libraryArticle = id; libraryOpen = true }
    val locationRecords = remember(records, uiState.activePoint?.id, uiState.points) {
        recordsAt(records, uiState.activePoint?.id, uiState.points)
    }
    val factorRecords = remember(locationRecords, uiState.activeFactor) {
        locationRecords.filter { it.pollutionType == uiState.activeFactor }
    }
    val experimentHistory = noiseLab?.history?.collectAsStateWithLifecycle()?.value.orEmpty()
    val noiseFactor = uiState.activeFactor == PollutionType.NOISE
    val simulationScope = TeachingSimulation.forFactor(uiState.activeFactor)?.let { SimulationScope(it, uiState.activePoint?.id) }
    LaunchedEffect(simulationScope, newSimulationTarget, simulationLab) {
        simulationLab?.changeScope(simulationScope)
        if (simulationLab != null && simulationScope != null && newSimulationTarget == simulationScope.key) {
            simulationLab.start(simulationScope)
            newSimulationTarget = null
            openExperiment = true
        }
    }
    val factorExperiments = remember(experimentHistory, uiState.activeFactor, uiState.activePoint?.id) {
        experimentHistory.filter { it.pollutionType == uiState.activeFactor && it.pointId == uiState.activePoint?.id }
    }
    val experimentsAvailable = factorExperiments.isNotEmpty() ||
        (preferExperimentAnalysis == true && (noiseFactor || simulationScope != null))
    val showExperimentAnalysis = experimentsAvailable && (preferExperimentAnalysis ?: factorRecords.isEmpty())
    val selectedExperiment = factorExperiments.firstOrNull { it.id == selectedExperimentId } ?: factorExperiments.firstOrNull()
    val locationItems = remember(records, experimentHistory) {
        experimentHistory.map {
            ManagedLocationItem(it.id, it.title, it.pointId, "${it.pollutionType.labelZh} · 教学模拟", experiment = true)
        } + records.map {
            ManagedLocationItem(it.id, it.displayTitle(), it.pointId, "${it.pollutionType.labelZh} · ${it.sourceLabel()}")
        }
    }
    val deleteExperiments: (Set<String>, () -> Unit) -> Unit = { ids, onDeleted ->
        if (noiseLab != null && ids.isNotEmpty()) viewModel.manageLocations("删除实验失败，请重试") {
            val count = noiseLab.delete(ids)
            simulationLab?.forget(ids)
            if (selectedExperimentId in ids) selectedExperimentId = null
            onDeleted()
            viewModel.showToast("已删除 $count 项实验")
        }
    }
    val reviewExperiment: (String) -> Unit = { id ->
        selectedExperimentId = id
        preferExperimentAnalysis = true
        viewModel.selectTab(EcoSenseTab.ANALYSIS)
    }
    var comparePicker by remember { mutableStateOf<RecordComparisonPickRequest?>(null) }
    var noisePicker by remember { mutableStateOf<NoiseGovernancePicker?>(null) }
    var experimentPlanPicker by remember { mutableStateOf<ExperimentPlanPicker?>(null) }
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
    fun writeExport(format: ExportFormat, subject: ExportSubject, ids: List<String>, destination: ExportDestination) {
        val id = ids.firstOrNull() ?: return
        when (subject) {
            ExportSubject.MONITORING -> viewModel.beginMonitoringExport(format, ids, context.cacheDir, destination)
            ExportSubject.RECORD_REPORT -> {
                val note = advisor.reportStates.value[id]?.note
                val references = note?.sourceIds.orEmpty().mapNotNull { advisor.referenceLibrary[it] }
                viewModel.beginRecordReportExport(context.applicationContext, format, id, note, references, destination)
            }
            ExportSubject.EXPERIMENT -> {
                val experiment = experimentHistory.firstOrNull { it.id == id }
                if (experiment == null) viewModel.showToast("该实验已不可用，请重新选择")
                else viewModel.beginExperimentExport(context.applicationContext, format, experiment, ids.drop(1), destination)
            }
        }
    }
    val createExport = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val request = pendingExport.orEmpty()
        pendingExport = null
        val uri = result.data?.data
        val format = ExportFormat.entries.firstOrNull { it.name == request.getOrNull(0) }
        val subject = ExportSubject.entries.firstOrNull { it.name == request.getOrNull(1) }
        if (result.resultCode == Activity.RESULT_OK && uri != null && format != null && subject != null) {
            writeExport(format, subject, request.drop(2), ExportDestination.Save {
                context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
            })
        }
    }
    fun launchExport(format: ExportFormat, subject: ExportSubject, ids: List<String>, title: String, share: Boolean) {
        val name = format.fileName(title)
        if (share) {
            writeExport(format, subject, ids, ExportDestination.Share { file ->
                context.startActivity(fileShareIntent(context, format, file, name))
            })
        } else {
            pendingExport = ArrayList(listOf(format.name, subject.name) + ids)
            try {
                createExport.launch(exportDocumentIntent(format, name))
            } catch (_: ActivityNotFoundException) {
                pendingExport = null
                viewModel.showToast("设备未找到可保存文件的应用")
            }
        }
    }
    val reportId = analysisExport?.substringAfter(':')
    val experimentReport = analysisExport?.startsWith("${ExportSubject.EXPERIMENT.name}:") == true
    val reportExperiment = if (experimentReport) experimentHistory.firstOrNull { it.id == reportId } else null
    val reportSession = if (experimentReport) null else records.firstOrNull { it.id == reportId }
    val reportTitle = reportExperiment?.title ?: reportSession?.displayTitle()
    val reportBackground = remember(reportExperiment, records) {
        reportExperiment?.let { experiment ->
            records.filter { it.pointId == experiment.pointId && it.pollutionType == experiment.pollutionType }
        }.orEmpty()
    }
    LaunchedEffect(analysisExport, reportTitle) {
        if (analysisExport != null && reportTitle == null) analysisExport = null
    }

    val anotherModal = uiState.showManualInputSheet || uiState.showCalibrationSheet ||
        systemSettingsOpen || exportOpen || analysisExport != null || governanceOpen || batchDeleteOpen ||
        aiConnectionOpen || localModelsOpen || aiRecordPicker || aiPreview != null || excelReview != null ||
        conversationsOpen || libraryOpen || comparePicker != null || noisePicker != null || experimentPlanPicker != null
    val showUpdate = updater?.enabled == true && (manualUpdateOpen || (
        !anotherModal && !uiState.isMonitoring && (updateState is UpdateState.Offer ||
            updateState is UpdateState.Downloading || updateState is UpdateState.Ready)))
    EcoSenseShell(
        activeTab = uiState.activeTab,
        isDarkTheme = uiState.isDarkTheme,
        points = uiState.points,
        activePoint = uiState.activePoint,
        activeFactor = uiState.activeFactor,
        heroStatus = uiState.heroEvaluation.status,
        locationItems = locationItems,
        selectedRecordId = uiState.analysisRecordId,
        selectedExperimentId = selectedExperiment?.id,
        toastMessage = uiState.toastMessage,
        onSelectTab = viewModel::selectTab,
        onSelectSite = { point ->
            newSimulationTarget = null
            viewModel.selectPoint(point.id)
        },
        onSelectFactor = { factor ->
            newSimulationTarget = null
            viewModel.selectFactor(factor)
        },
        isManagingLocations = uiState.isManagingLocations,
        onSaveLocation = viewModel::saveLocation,
        onOpenCampusMap = { campusMapOpen = true },
        onDeleteLocation = viewModel::deleteLocation,
        onAddRecord = { pointId, experimental ->
            if (experimental) {
                if (simulationLab != null && simulationScope != null) {
                    newSimulationTarget = simulationScope.copy(pointId = pointId).key
                } else {
                    noiseLab?.startNew(pointId)
                    openExperiment = true
                    viewModel.selectFactor(PollutionType.NOISE)
                }
                viewModel.selectPoint(pointId)
                viewModel.selectTab(EcoSenseTab.MONITOR)
            } else viewModel.addRecordAt(pointId)
        },
        onSelectRecord = { item ->
            val id = item.id
            newSimulationTarget = null
            if (item.experiment) experimentHistory.firstOrNull { it.id == id }?.let {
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
        onRenameRecord = { item, title, onSaved ->
            val id = item.id
            val name = title.trim()
            if (!item.experiment) viewModel.renameRecord(id, name, onSaved)
            else if (noiseLab != null && name.length in 1..60) viewModel.manageLocations("实验改名失败，请重试") {
                check(noiseLab.rename(id, name))
                onSaved()
                viewModel.showToast("实验已改名")
            }
        },
        onDeleteRecord = { item ->
            if (item.experiment) deleteExperiments(setOf(item.id)) {} else viewModel.deleteRecord(item.id)
        },
        onOpenBatchDelete = { batchDeleteOpen = true },
        onOpenSettings = { systemSettingsOpen = true },
        onOpenSampling = viewModel::openCalibrationSheet,
        onOpenExport = {
            if (uiState.isTransferringRecords || pendingExport != null) viewModel.showToast("正在处理文件，请稍候")
            else exportOpen = true
        },
        onOpenConversationManager = { conversationsOpen = true },
        onOpenAdvisorLibrary = { libraryArticle = null; libraryOpen = true },
        onNewConversation = advisor::newConversation,
        canStartConversation = !aiState.historyLoading,
        analysisExportEnabled = (if (showExperimentAnalysis) selectedExperiment != null else selectedAnalysis != null) &&
            !uiState.isTransferringRecords && pendingExport == null,
        onOpenAnalysisExport = {
            if (showExperimentAnalysis) selectedExperiment?.let {
                analysisExport = "${ExportSubject.EXPERIMENT.name}:${it.id}"
            } else selectedAnalysis?.let {
                analysisExport = "${ExportSubject.RECORD_REPORT.name}:${it.id}"
            }
        },
        onToggleTheme = viewModel::toggleTheme,
        onShowToast = viewModel::showToast,
        onDismissToast = viewModel::dismissToast,
        isExternalModalOpen = anotherModal || showUpdate || campusMapOpen,
        isExternalActionInFlight = uiState.isSubmittingManual || uiState.isSavingCalibration,
        modalSheetsContent = {
            comparePicker?.let { RecordComparisonPicker(it) { comparePicker = null } }
            noisePicker?.let { request ->
                experimentUiState.SaveableStateProvider("noise-picker:${request.retest}:${request.pointId.orEmpty()}") {
                    NoiseGovernanceRecordDialog(request) { noisePicker = null }
                }
            }
            experimentPlanPicker?.let { request -> ExperimentPlanDialog(request) { experimentPlanPicker = null } }
            if (governanceOpen) GovernanceGuideDialog(uiState.activeFactor, advisor.referenceLibrary,
                aiState.onDevice && !aiState.historyLoading && !aiState.busy && aiState.conversationMatchesConnection, onAsk = { draft ->
                    advisor.editDraft(draft)
                    governanceOpen = false
                    viewModel.selectTab(EcoSenseTab.ADVISOR)
                }, onDismiss = { governanceOpen = false })
            if (campusMapOpen) {
                CampusMapDialog(
                    points = uiState.points,
                    records = records,
                    activePointId = uiState.activePoint?.id,
                    busy = uiState.isManagingLocations,
                    onDismiss = { campusMapOpen = false },
                    onSelect = { point ->
                        newSimulationTarget = null
                        viewModel.selectPoint(point.id)
                        viewModel.selectFactor(PollutionType.NOISE)
                        viewModel.selectTab(EcoSenseTab.MONITOR)
                        campusMapOpen = false
                    },
                    onRecord = { record ->
                        newSimulationTarget = null
                        preferExperimentAnalysis = false
                        viewModel.selectRecord(record)
                        campusMapOpen = false
                    },
                    onPlacement = { pointId, name, coordinate, saved ->
                        viewModel.placeCampusLocation(pointId, name, coordinate) {
                            saved()
                            if (pointId == null) {
                                newSimulationTarget = null
                                viewModel.selectFactor(PollutionType.NOISE)
                                viewModel.selectTab(EcoSenseTab.MONITOR)
                                campusMapOpen = false
                            }
                        }
                    }
                )
            }
            if (batchDeleteOpen) {
                BatchDeleteRecordsDialog(
                    sessions = locationItems.filter { it.experiment == deleteExperimentMode },
                    points = uiState.points,
                    experiments = deleteExperimentMode,
                    onChangeMode = { deleteExperimentMode = it },
                    isDeleting = uiState.isManagingLocations,
                    onDismiss = { batchDeleteOpen = false },
                    onDelete = { ids ->
                        val onDeleted = { batchDeleteOpen = false }
                        if (deleteExperimentMode) deleteExperiments(ids, onDeleted)
                        else viewModel.deleteRecords(ids, onDeleted)
                    }
                )
            }
            if (showUpdate && updater != null) {
                UpdateDialog(updater, updateState) {
                    val wasManual = manualUpdateOpen
                    manualUpdateOpen = false
                    if (wasManual) systemSettingsOpen = true
                }
            }
            if (systemSettingsOpen) {
                SystemSettingsDialog(
                    aiOnDevice = aiState.onDevice,
                    aiByokAvailable = aiState.byokAvailable,
                    aiModeLabel = if (aiState.byokAvailable) when {
                        aiState.historyLoading -> "正在读取 AI 设置"
                        aiState.byokActive -> "当前使用自带 API Key"
                        else -> "当前使用端侧 AI"
                    } else null,
                    onDismiss = { systemSettingsOpen = false },
                    onCheckUpdate = if (updater?.enabled == true) ({
                        systemSettingsOpen = false
                        manualUpdateOpen = true
                        updater.check(manual = true)
                    }) else null,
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
            if (localModelsOpen && localEngine != null) {
                LocalModelDialog(localEngine, { localModelsOpen = false },
                    canSwitch = !aiState.busy && !aiState.connectionBusy)
            }
            if (aiConnectionOpen && !localModelsOpen) {
                val dismiss = {
                    aiConnectionOpen = false
                    systemSettingsOpen = true
                }
                if (aiState.byokAvailable) ByokConnectionDialog(
                    aiState, advisor::saveByok, advisor::setByokEnabled,
                    advisor::clearByok, advisor::testConnection, dismiss,
                    onOpenLocalModels = openLocalModels, localModelName = localEngine?.models?.selected?.name,
                    hasLocalModel = localEngine == null || localModels?.selected != null)
                else AiConnectionDialog(aiState, advisor::saveCredential, advisor::clearCredential, advisor::testConnection, dismiss,
                    onOpenLocalModels = openLocalModels, localModelName = localEngine?.models?.selected?.name,
                    hasLocalModel = localEngine == null || localModels?.selected != null)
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
                        it.id.startsWith("kb_") -> governanceQuestion(it.id, it.title)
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
                AiRecordPickerDialog(records, uiState.points, experimentHistory, aiState,
                    onSetWebSearch = advisor::setWebSearch, onPick = { ids, experimental ->
                        if (experimental) advisor.selectExperiments(ids) else advisor.selectRecords(ids)
                        aiRecordPicker = false
                    }, onDismiss = { aiRecordPicker = false })
            }
            aiPreview?.let { AiSendPreviewDialog(it, advisor::confirmSend, advisor::dismissPreview) }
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
                    onExport = { format, ids, share ->
                        exportOpen = false
                        launchExport(format, ExportSubject.MONITORING, ids, "监测记录-${System.currentTimeMillis()}", share)
                    }
                )
            }
            if (reportId != null && reportTitle != null) {
                ReportExportDialog(reportTitle, experimentReport, reportBackground, onDismiss = { analysisExport = null }) { format, ids, share ->
                    analysisExport = null
                    val subject = if (experimentReport) ExportSubject.EXPERIMENT else ExportSubject.RECORD_REPORT
                    val name = if (experimentReport) "实验报告-$reportTitle" else reportTitle
                    launchExport(format, subject, listOf(reportId) + ids, name, share)
                }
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
                onSetLightZone = viewModel::setLightZone,
                vibrationWindow = if (uiState.activeFactor == PollutionType.VIBRATION) {
                    viewModel.vibrationWindow.collectAsStateWithLifecycle().value
                } else null
            ) {
                experimentUiState.SaveableStateProvider("experiment-card") {
                    MonitorExperimentCard(
                        unifiedNoise = noiseFactor && noiseLab != null,
                        point = uiState.activePoint,
                        openRequested = openExperiment,
                        onOpened = { openExperiment = false },
                        onOpenGuide = { governanceOpen = true },
                        title = when {
                            noiseFactor && noiseLab != null -> "噪声治理实验"
                            simulationLab != null && simulationScope != null -> "${uiState.activeFactor.labelZh}治理实验"
                            else -> "实验与记录对比"
                        }
                    ) {
                        val pointId = uiState.activePoint?.id
                        if (noiseFactor && noiseLab != null) NoiseGovernanceWorkspace(
                            viewModel = noiseLab, monitor = viewModel, pointId = pointId, sessions = factorRecords,
                            plans = factorExperiments, monitoring = uiState.isMonitoring,
                            onPick = { noisePicker = it },
                            onPickPlan = { experimentPlanPicker = it },
                            onReview = reviewExperiment
                        ) else experimentUiState.SaveableStateProvider("experiment:${uiState.activeFactor.name}:${pointId.orEmpty()}") {
                            val history: @Composable () -> Unit = {
                                experimentUiState.SaveableStateProvider("history:${uiState.activeFactor.name}:${pointId.orEmpty()}") {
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
                            if (simulationLab != null && simulationScope != null) {
                                SimulationLabWorkspace(simulationScope, simulationLab, factorExperiments,
                                    onPlans = { plans, selected ->
                                        experimentPlanPicker = ExperimentPlanPicker(plans, selected) { id ->
                                            plans.firstOrNull { it.id == id }?.let(simulationLab::reopen)
                                        }
                                    },
                                    onReview = reviewExperiment,
                                    history = history)
                            } else history()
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
                onContinueExperiment = { experiment ->
                    if (experiment.pollutionType == PollutionType.NOISE) noiseLab?.reopen(experiment.id, experiment.pointId)
                    else simulationLab?.reopen(experiment)
                    openExperiment = true
                    viewModel.selectTab(EcoSenseTab.MONITOR)
                }
            )
            EcoSenseTab.ADVISOR -> AiAdvisorScreen(
                state = aiState, padding = contentPadding,
                references = advisor.referenceLibrary,
                onReference = showReference,
                onPickRecords = { aiRecordPicker = true },
                onEdit = advisor::editDraft,
                onSend = advisor::prepareSend,
                onStop = advisor::stop
            )
        }
    }
}
