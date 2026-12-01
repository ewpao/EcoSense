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
import com.ecosense.app.feature.monitor.NoiseLabScreen
import com.ecosense.app.feature.monitor.NoiseLabViewModel
import com.ecosense.app.feature.monitor.RecordAnalysisScreen
import com.ecosense.app.feature.monitor.RecordExportDialog
import com.ecosense.app.ui.shell.EcoSenseShell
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
        viewModelFactory { initializer { NoiseLabViewModel((application as EcoSenseApplication).container.experimentRepository) } }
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
    var aiRecordPicker by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var conversationsOpen by rememberSaveable { mutableStateOf(false) }
    var libraryOpen by rememberSaveable { mutableStateOf(false) }
    var libraryArticle by rememberSaveable { mutableStateOf<String?>(null) }
    var batchDeleteOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var noiseLabOpen by rememberSaveable { mutableStateOf(false) }
    val showNoiseLab = noiseLabOpen && uiState.activeTab == EcoSenseTab.ANALYSIS &&
        uiState.activeFactor == PollutionType.NOISE && noiseLab != null
    LaunchedEffect(uiState.activeTab, uiState.activeFactor) {
        if (uiState.activeTab != EcoSenseTab.ANALYSIS || uiState.activeFactor != PollutionType.NOISE) {
            noiseLabOpen = false
            noiseLab?.closeHistory()
        }
    }
    var pendingExport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var pendingImport by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var pendingPdf by rememberSaveable { mutableStateOf<String?>(null) }
    val showReference: (String) -> Unit = { id -> libraryArticle = id; libraryOpen = true }
    val locationRecords = remember(records, uiState.activePoint?.id, uiState.points) {
        recordsAt(records, uiState.activePoint?.id, uiState.points)
    }
    val factorRecords = remember(locationRecords, uiState.activeFactor) {
        locationRecords.filter { it.pollutionType == uiState.activeFactor }
    }
    val selectedAnalysis = factorRecords.firstOrNull { it.id == uiState.analysisRecordId } ?: factorRecords.firstOrNull()
    LaunchedEffect(uiState.activeTab, selectedAnalysis?.id) {
        if (uiState.activeTab == EcoSenseTab.ANALYSIS) selectedAnalysis?.id?.let(advisor::loadAnalysisNote)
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
        val recordId = pendingPdf
        pendingPdf = null
        if (recordId != null && uri != null) {
            val note = advisor.reportStates.value[recordId]?.note
            val references = note?.sourceIds.orEmpty().mapNotNull { advisor.referenceLibrary[it] }
            viewModel.beginAnalysisPdfExport(context.applicationContext, recordId, note, references) {
                context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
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
        records = records,
        selectedRecordId = uiState.analysisRecordId,
        toastMessage = uiState.toastMessage,
        onSelectTab = viewModel::selectTab,
        onSelectSite = { point -> viewModel.selectPoint(point.id) },
        onSelectFactor = viewModel::selectFactor,
        isManagingLocations = uiState.isManagingLocations,
        onSaveLocation = viewModel::saveLocation,
        onDeleteLocation = viewModel::deleteLocation,
        onSetLocationZone = viewModel::setNoiseZone,
        onAddRecord = viewModel::addRecordAt,
        onSelectRecord = viewModel::selectRecord,
        onRenameRecord = viewModel::renameRecord,
        onDeleteRecord = viewModel::deleteRecord,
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
        analysisExportEnabled = selectedAnalysis != null && !uiState.isTransferringRecords && pendingPdf == null,
        showAnalysisExport = !showNoiseLab,
        onOpenAnalysisExport = {
            selectedAnalysis?.let {
                pendingPdf = it.id
                createPdf.launch(AnalysisPdf.fileName(it.displayTitle()))
            }
        },
        onToggleTheme = viewModel::toggleTheme,
        onShowToast = viewModel::showToast,
        onDismissToast = viewModel::dismissToast,
        isExternalModalOpen = uiState.showManualInputSheet || uiState.showCalibrationSheet ||
            systemSettingsOpen || exportOpen || batchDeleteOpen || aiConnectionOpen ||
            aiRecordPicker != null || aiPreview != null || excelReview != null || conversationsOpen || libraryOpen,
        isExternalActionInFlight = uiState.isSubmittingManual || uiState.isSavingCalibration,
        modalSheetsContent = {
            if (batchDeleteOpen) {
                BatchDeleteRecordsDialog(
                    sessions = records,
                    points = uiState.points,
                    isDeleting = uiState.isManagingLocations,
                    onDismiss = { batchDeleteOpen = false },
                    onDelete = { ids -> viewModel.deleteRecords(ids) { batchDeleteOpen = false } }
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
                    advisor.editDraft(if (it.id.startsWith("calc-")) {
                        "请给出《${it.title}》的计算模板和例题。"
                    } else {
                        "请解释 ${it.code}《${it.title}》的适用范围和测量要点。"
                    })
                    libraryOpen = false
                    viewModel.selectTab(EcoSenseTab.ADVISOR)
                },
                onDismiss = { libraryOpen = false }
            )
            aiRecordPicker?.let { initial ->
                AiRecordPickerDialog(records, uiState.points, initial, onPick = { ids ->
                    advisor.selectRecords(ids)
                    aiRecordPicker = null
                    viewModel.selectTab(EcoSenseTab.ADVISOR)
                }, onDismiss = { aiRecordPicker = null })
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
                onSetNoiseZone = viewModel::setNoiseZone
            )
            EcoSenseTab.ANALYSIS -> if (showNoiseLab) {
                NoiseLabScreen(noiseLab, contentPadding) { noiseLabOpen = false }
            } else RecordAnalysisScreen(
                pointLabel = uiState.activePoint?.name,
                factor = uiState.activeFactor,
                sessions = factorRecords,
                selectedId = uiState.analysisRecordId,
                padding = contentPadding,
                onSelect = viewModel::selectRecord,
                onAskAi = advisor::generateAnalysisNote,
                loadRecord = viewModel::loadRecord,
                reportState = selectedAnalysis?.id?.let(reports::get),
                references = advisor.referenceLibrary,
                onReference = showReference,
                onStopReport = advisor::stopAnalysisNote,
                onOpenNoiseLab = if (noiseLab == null) null else ({ noiseLabOpen = true })
            )
            EcoSenseTab.ADVISOR -> AiAdvisorScreen(
                state = aiState, records = records, padding = contentPadding,
                references = advisor.referenceLibrary,
                onReference = showReference,
                onPickRecords = { aiRecordPicker = ArrayList(aiState.selectedIds) },
                onDetach = { advisor.selectRecords(emptyList()) },
                onEdit = advisor::editDraft,
                onSend = advisor::prepareSend,
                onStop = advisor::stop
            )
        }
    }
}
