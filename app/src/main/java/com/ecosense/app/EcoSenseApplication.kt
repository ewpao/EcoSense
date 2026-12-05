package com.ecosense.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.sensors.AndroidAudioCaptureFactory
import com.ecosense.app.core.sensors.LightSensorProvider
import com.ecosense.app.core.sensors.NoiseSensorProvider
import com.ecosense.app.core.sensors.SensorProviderRegistry
import com.ecosense.app.core.sensors.TemperatureSensorProvider
import com.ecosense.app.core.sensors.VibrationSensorProvider
import com.ecosense.app.feature.advisor.AiAdvisorViewModel
import com.ecosense.app.feature.advisor.AdvisorStorage
import com.ecosense.app.feature.advisor.KeystoreByokConfigStore
import com.ecosense.app.feature.advisor.LocalAiGateway
import com.ecosense.app.feature.advisor.MonitoringAiRecordSource
import com.ecosense.app.feature.advisor.RepositoryAiExperimentSource
import com.ecosense.app.feature.advisor.PocketEngine
import com.ecosense.app.feature.advisor.ReferenceLibrary
import com.ecosense.app.feature.monitor.MonitorViewModel
import com.ecosense.app.feature.update.AppUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

interface AppContainer {
    val database: EcoSenseDatabase
    val settingsDataStore: SettingsDataStore
    val standardsEvaluator: StandardsEvaluator
    val monitoringRepository: MonitoringRepository
    val experimentRepository: ExperimentRepository
    val sensorProviderRegistry: SensorProviderRegistry
    val monitorViewModelFactory: ViewModelProvider.Factory
    val advisorViewModelFactory: ViewModelProvider.Factory
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val appUpdates by lazy { AppUpdates(appContext) }
    internal val pocketEngine by lazy { PocketEngine(appContext) }
    private val referenceLibrary by lazy { ReferenceLibrary.fromAssets(appContext) }

    override val database: EcoSenseDatabase by lazy {
        EcoSenseDatabase.getInstance(appContext, appScope)
    }

    override val settingsDataStore: SettingsDataStore by lazy {
        SettingsDataStore(appContext)
    }

    override val standardsEvaluator: StandardsEvaluator by lazy {
        StandardsEvaluator()
    }

    override val monitoringRepository: MonitoringRepository by lazy {
        MonitoringRepository(
            database = database,
            pointDao = database.monitoringPointDao(),
            sessionDao = database.monitoringSessionDao(),
            measurementDao = database.measurementDao(),
            standardDao = database.standardDao(),
            standardsEvaluator = standardsEvaluator,
            appContext = appContext
        )
    }

    override val experimentRepository: ExperimentRepository by lazy {
        ExperimentRepository(
            database = database,
            experimentDao = database.experimentDao(),
            appContext = appContext
        )
    }

    override val sensorProviderRegistry: SensorProviderRegistry by lazy {
        SensorProviderRegistry(
            noiseProvider = NoiseSensorProvider(AndroidAudioCaptureFactory(appContext)),
            lightProvider = LightSensorProvider(appContext),
            vibrationProvider = VibrationSensorProvider(appContext),
            temperatureProvider = TemperatureSensorProvider(appContext)
        )
    }

    override val monitorViewModelFactory: ViewModelProvider.Factory by lazy {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MonitorViewModel::class.java)) {
                    return MonitorViewModel(
                        monitoringRepository = monitoringRepository,
                        settingsDataStore = settingsDataStore,
                        sensorRegistry = sensorProviderRegistry,
                        suggestExcelLayout = pocketEngine::suggestExcelLayout
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    override val advisorViewModelFactory: ViewModelProvider.Factory by lazy {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == AiAdvisorViewModel::class.java)
                return AiAdvisorViewModel(
                    LocalAiGateway(pocketEngine, referenceLibrary, standardsEvaluator) { monitoringRepository.getStandards() }, null,
                    MonitoringAiRecordSource(monitoringRepository),
                    storage = AdvisorStorage(appContext), referenceLibrary = referenceLibrary,
                    experimentSource = RepositoryAiExperimentSource(experimentRepository),
                    byokStore = KeystoreByokConfigStore(appContext)
                ) as T
            }
        }
    }
}

class EcoSenseApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }
}
