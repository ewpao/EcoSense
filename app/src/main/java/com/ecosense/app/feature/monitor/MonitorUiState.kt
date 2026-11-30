package com.ecosense.app.feature.monitor

import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.sensors.SensorCapability
import com.ecosense.app.ui.shell.EcoSenseTab

enum class ChartMode {
    TREND_24H,
    LIVE_WAVE
}

data class StrategyToggleUi(
    val id: String,
    val title: String,
    val description: String,
    val enabled: Boolean
)

data class ChatMessageUi(
    val id: String,
    val isUser: Boolean,
    val text: String
)

data class MonitorUiState(
    val isReady: Boolean = false,
    val activeTab: EcoSenseTab = EcoSenseTab.MONITOR,
    val isDarkTheme: Boolean = false,
    val points: List<MonitoringPoint> = emptyList(),
    val activePoint: MonitoringPoint? = null,
    val activeFactor: PollutionType = PollutionType.NOISE,
    val dayPeriod: DayPeriod = DayPeriod.DAYTIME,
    val chartMode: ChartMode = ChartMode.TREND_24H,

    // Calibration & Sampling Settings
    val calibrationOffsetDb: Double = 90.0,
    val isCalibrated: Boolean = false,
    val aWeightingEnabled: Boolean = true,
    val sampleRateHz: Int = 44100,
    val targetDurationSec: Int = 0,

    // Active Monitoring Session State
    val isMonitoring: Boolean = false,
    val activeSource: DataSource? = null,
    val activeCapability: SensorCapability = SensorCapability.Available,
    val elapsedSec: Int = 0,
    val currentValue: Double? = null,
    val currentUnit: String = "dB(A)",
    val currentDbfs: Double? = null,
    val currentCalibrated: Boolean = false,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val avgValue: Double? = null,
    val leqValue: Double? = null,
    val waveformPreview: List<Float> = emptyList(),
    val trendSeries: List<Double> = emptyList(),
    val clippingDetected: Boolean = false,
    val agcAnomalyDetected: Boolean = false,
    val anomalyMessage: String? = null,
    val audioSourceInfo: String? = null,

    // Evaluation & Compliance
    val heroEvaluation: EvaluationResult = EvaluationResult(
        status = EvaluationStatus.UNABLE_TO_EVALUATE,
        reason = "等待采集或选择监测记录"
    ),
    val isManagingLocations: Boolean = false,

    // Fallback / Permission / Modal Sheet State
    val requestAudioPermissionSignal: Long = 0L,
    val fallbackBannerMessage: String? = null,
    val showCalibrationSheet: Boolean = false,
    val showManualInputSheet: Boolean = false,
    val manualPointId: String? = null,
    val analysisRecordId: String? = null,
    val isTransferringRecords: Boolean = false,
    val isSubmittingManual: Boolean = false,
    val isSavingCalibration: Boolean = false,
    val toastMessage: String? = null,

    // Tab 2: Control Shell State (computed in ViewModel via NoiseControlModel)
    val noiseWarningThresholdDb: Double = 55.0,
    val lightWarningThresholdLx: Double = 25.0,
    val controlDistanceMeters: Double = 5.0,
    val controlAttenuationDb: Double = -14.0,
    val strategyToggles: List<StrategyToggleUi> = emptyList(),

    // Tab 3: Advisor P0 Shell State
    val askComposerInput: String = "",
    val chatMessages: List<ChatMessageUi> = emptyList()
)
