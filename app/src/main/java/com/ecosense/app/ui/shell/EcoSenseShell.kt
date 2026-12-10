package com.ecosense.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.frostedBackdrop

private const val MODAL_DISMISS_POINTER_GUARD_NANOS = 250_000_000L

private enum class HeaderMenu { FACTORS, MONITOR_ACTIONS, ADVISOR_ACTIONS }

@Composable
internal fun EcoSenseShell(
    activeTab: EcoSenseTab,
    isDarkTheme: Boolean,
    points: List<MonitoringPoint>,
    activePoint: MonitoringPoint?,
    activeFactor: PollutionType,
    heroStatus: EvaluationStatus,
    locationItems: List<ManagedLocationItem>,
    selectedRecordId: String?,
    selectedExperimentId: String?,
    toastMessage: String?,
    onSelectTab: (EcoSenseTab) -> Unit,
    onSelectSite: (MonitoringPoint) -> Unit,
    onSelectFactor: (PollutionType) -> Unit,
    isManagingLocations: Boolean,
    onSaveLocation: (id: String?, name: String, noiseZone: String, lightZone: String, onSaved: () -> Unit) -> Unit,
    onDeleteLocation: (String) -> Unit,
    onAddRecord: (String, Boolean) -> Unit,
    onSelectRecord: (ManagedLocationItem) -> Unit,
    onRenameRecord: (ManagedLocationItem, String, () -> Unit) -> Unit,
    onDeleteRecord: (ManagedLocationItem) -> Unit,
    onOpenBatchDelete: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSampling: () -> Unit,
    onOpenExport: () -> Unit,
    onToggleTheme: () -> Unit,
    onShowToast: (String) -> Unit,
    onDismissToast: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCampusMap: (() -> Unit)? = null,
    isExternalModalOpen: Boolean = false,
    isExternalActionInFlight: Boolean = false,
    onOpenConversationManager: () -> Unit = {},
    onOpenAdvisorLibrary: () -> Unit = {},
    onNewConversation: () -> Unit = {},
    canStartConversation: Boolean = true,
    onOpenAnalysisExport: () -> Unit = {},
    analysisExportEnabled: Boolean = false,
    showAnalysisExport: Boolean = true,
    modalSheetsContent: @Composable () -> Unit = {},
    tabContent: @Composable (EcoSenseTab, PaddingValues) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var drawerOpen by remember { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf<HeaderMenu?>(null) }
    val anyModalOpen = drawerOpen || isExternalModalOpen
    val prevModalOpenRef = remember { booleanArrayOf(anyModalOpen) }
    val justClosedModal = prevModalOpenRef[0] && !anyModalOpen
    var dismissCooldownActive by remember { mutableStateOf(false) }
    var dismissCooldownSeq by remember { mutableLongStateOf(0L) }

    SideEffect {
        val wasOpen = prevModalOpenRef[0]
        prevModalOpenRef[0] = anyModalOpen
        if (anyModalOpen) {
            dismissCooldownActive = false
        } else if (wasOpen) {
            dismissCooldownActive = true
            dismissCooldownSeq += 1L
        }
    }

    LaunchedEffect(dismissCooldownSeq, anyModalOpen) {
        if (!anyModalOpen && dismissCooldownSeq > 0L && dismissCooldownActive) {
            val startNanos = withFrameNanos { it }
            while (true) {
                val nowNanos = withFrameNanos { it }
                if (nowNanos - startNanos >= MODAL_DISMISS_POINTER_GUARD_NANOS) break
            }
            dismissCooldownActive = false
        }
    }

    val shouldAbsorbModalDismissPointers =
        !anyModalOpen && (justClosedModal || dismissCooldownActive || isExternalActionInFlight)

    val statusColor = when (heroStatus) {
        EvaluationStatus.COMPLIANT -> colors.ok
        EvaluationStatus.WARNING -> colors.warn
        EvaluationStatus.EXCEEDED -> colors.alert
        EvaluationStatus.UNABLE_TO_EVALUATE -> colors.unable
    }

    val focus = LocalFocusManager.current
    val advisorOpen = activeTab == EcoSenseTab.ADVISOR
    val keyboardInset = if (advisorOpen) {
        val ime = WindowInsets.ime
        val navigation = WindowInsets.navigationBars
        with(LocalDensity.current) { (ime.getBottom(this) - navigation.getBottom(this)).coerceAtLeast(0).toDp() }
    } else 0.dp
    val contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 72.dp,
        bottom = if (advisorOpen) (82.dp - keyboardInset).coerceAtLeast(8.dp) else 108.dp
    )

    Box(modifier = modifier.fillMaxSize().background(colors.bg)) {
        Box(Modifier.fillMaxSize().frostedBackdrop(anyModalOpen, 24.dp)) {
            Box(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .frostedBackdrop(headerMenu != null, 14.dp)
            ) {
                tabContent(activeTab, contentPadding)
            }

            TopFloatingHeader(
                activeFactor = activeFactor,
                statusColor = statusColor,
                factorMenuOpen = headerMenu == HeaderMenu.FACTORS,
                onFactorMenuOpenChange = { open -> headerMenu = if (open) HeaderMenu.FACTORS else null },
                onOpenDrawer = {
                    headerMenu = null
                    drawerOpen = true
                },
                onSelectFactor = onSelectFactor,
                showFactorPicker = true,
                showMonitorMenu = activeTab == EcoSenseTab.MONITOR,
                monitorMenuOpen = headerMenu == HeaderMenu.MONITOR_ACTIONS,
                onMonitorMenuOpenChange = { open -> headerMenu = if (open) HeaderMenu.MONITOR_ACTIONS else null },
                onOpenSampling = onOpenSampling,
                onOpenExport = onOpenExport,
                modifier = Modifier.align(Alignment.TopCenter),
                advisorActions = if (advisorOpen) AdvisorHeaderActions(
                    expanded = headerMenu == HeaderMenu.ADVISOR_ACTIONS,
                    onExpandedChange = { headerMenu = if (it) HeaderMenu.ADVISOR_ACTIONS else null },
                    onManage = onOpenConversationManager,
                    onLibrary = onOpenAdvisorLibrary,
                    onNew = {
                        headerMenu = null
                        focus.clearFocus()
                        onNewConversation()
                    },
                    canStart = canStartConversation
                ) else null,
                analysisExport = onOpenAnalysisExport.takeIf { activeTab == EcoSenseTab.ANALYSIS && showAnalysisExport },
                analysisExportEnabled = analysisExportEnabled
            )

            if (keyboardInset == 0.dp) {
                BottomFloatingNav(
                    activeTab = activeTab,
                    onSelectTab = { tab ->
                        headerMenu = null
                        onSelectTab(tab)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        EcoSenseDrawer(
            isOpen = drawerOpen,
            points = points,
            activeSiteId = activePoint?.id,
            isDarkTheme = isDarkTheme,
            isManagingLocations = isManagingLocations,
            onDismiss = { drawerOpen = false },
            onSelectSite = { point ->
                onSelectSite(point)
                drawerOpen = false
            },
            onSaveLocation = onSaveLocation,
            onOpenCampusMap = onOpenCampusMap?.let { open ->
                {
                    drawerOpen = false
                    open()
                }
            },
            onDeleteLocation = onDeleteLocation,
            onToggleTheme = onToggleTheme,
            locationItems = locationItems,
            selectedRecordId = selectedRecordId,
            selectedExperimentId = selectedExperimentId,
            onAddRecord = { id, experimental ->
                drawerOpen = false
                onAddRecord(id, experimental)
            },
            onSelectRecord = { record ->
                drawerOpen = false
                onSelectRecord(record)
            },
            onRenameRecord = onRenameRecord,
            onDeleteRecord = onDeleteRecord,
            onOpenBatchDelete = {
                drawerOpen = false
                onOpenBatchDelete()
            },
            onOpenSettings = {
                drawerOpen = false
                onOpenSettings()
            },
            onAppreciation = { onShowToast("赞赏暂未开放") }
        )

        modalSheetsContent()

        FloatingToast(
            message = toastMessage,
            onDismiss = onDismissToast,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(20.5f)
        )

        if (shouldAbsorbModalDismissPointers) {
            Box(
                Modifier.fillMaxSize().zIndex(21f).pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                }
            )
        }
    }
}
