package com.ecosense.app.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.io.FileNotFoundException

private val Context.ecoSenseDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ecosense_settings"
)

const val MAX_CAPTURE_DURATION_SEC = 86_400

data class UserSettings(
    val themeMode: String = "light",
    val activeSiteId: String = "",
    val noiseCalibrationOffsetDb: Double = 90.0,
    val noiseIsCalibrated: Boolean = false,
    val noiseAWeightingEnabled: Boolean = true,
    val defaultSampleRateHz: Int = 44100,
    val defaultMeasureDurationSec: Int = 0,
    val noiseWarningThresholdDb: Double = 55.0,
    val lightWarningThresholdLx: Double = 25.0,
    val idwPowerP: Double = 2.0,
    val idwNoiseEnergyMode: Boolean = true,
    val heatmapAlpha: Float = 0.65f,
    val labDefaultsJson: String = DEFAULT_LAB_DEFAULTS_JSON,
    val policyNightStrict: Boolean = true,
    val policyLowFreqSpectrum: Boolean = true,
    val policyOutdoorGlareAlert: Boolean = false,
    val policyEmfExposureAlert: Boolean = true
) {
    companion object {
        const val DEFAULT_LAB_DEFAULTS_JSON =
            """{"noise":{"l0":85.0,"r0":1.0,"r":10.0,"barrierOn":false,"il":10.0},"light":{"intensity":1200.0,"height":6.0,"shieldOn":false},"vibration":{"m":100.0,"k":40000.0,"c":400.0,"f":10.0},"thermal":{"lambda":0.035,"area":10.0,"deltaT":15.0,"d":0.1},"emf":{"pt":20.0,"gainDbi":6.0,"r":50.0,"se":20.0}}"""
    }
}

class SettingsDataStore(
    private val context: Context,
    private val customDataStore: DataStore<Preferences>? = null
) {

    private val dataStore: DataStore<Preferences>
        get() = customDataStore ?: context.ecoSenseDataStore

    object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACTIVE_SITE_ID = stringPreferencesKey("active_site_id")
        val NOISE_CALIBRATION_OFFSET_DB = doublePreferencesKey("noise_calibration_offset_db")
        val NOISE_IS_CALIBRATED = booleanPreferencesKey("noise_is_calibrated")
        val NOISE_A_WEIGHTING_ENABLED = booleanPreferencesKey("noise_a_weighting_enabled")
        val DEFAULT_SAMPLE_RATE_HZ = intPreferencesKey("default_sample_rate_hz")
        val DEFAULT_MEASURE_DURATION_SEC = intPreferencesKey("default_measure_duration_sec")
        val NOISE_WARNING_THRESHOLD_DB = doublePreferencesKey("noise_warning_threshold_db")
        val LIGHT_WARNING_THRESHOLD_LX = doublePreferencesKey("light_warning_threshold_lx")
        val IDW_POWER_P = doublePreferencesKey("idw_power_p")
        val IDW_NOISE_ENERGY_MODE = booleanPreferencesKey("idw_noise_energy_mode")
        val HEATMAP_ALPHA = floatPreferencesKey("heatmap_alpha")
        val LAB_DEFAULTS_JSON = stringPreferencesKey("lab_defaults_json")
        val POLICY_NIGHT_STRICT = booleanPreferencesKey("policy_night_strict")
        val POLICY_LOW_FREQ_SPECTRUM = booleanPreferencesKey("policy_low_freq_spectrum")
        val POLICY_OUTDOOR_GLARE_ALERT = booleanPreferencesKey("policy_outdoor_glare_alert")
        val POLICY_EMF_EXPOSURE_ALERT = booleanPreferencesKey("policy_emf_exposure_alert")
    }

    val settingsFlow: Flow<UserSettings> = dataStore.data
        .retryWhen { cause, attempt ->
            if (cause is FileNotFoundException && attempt < 5L) {
                delay(15L)
                true
            } else {
                false
            }
        }
        .map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE] ?: "light",
            activeSiteId = prefs[Keys.ACTIVE_SITE_ID].orEmpty(),
            noiseCalibrationOffsetDb = prefs[Keys.NOISE_CALIBRATION_OFFSET_DB] ?: 90.0,
            noiseIsCalibrated = prefs[Keys.NOISE_IS_CALIBRATED] ?: false,
            noiseAWeightingEnabled = prefs[Keys.NOISE_A_WEIGHTING_ENABLED] ?: true,
            defaultSampleRateHz = prefs[Keys.DEFAULT_SAMPLE_RATE_HZ] ?: 44100,
            defaultMeasureDurationSec = prefs[Keys.DEFAULT_MEASURE_DURATION_SEC]?.coerceIn(0, MAX_CAPTURE_DURATION_SEC) ?: 0,
            noiseWarningThresholdDb = prefs[Keys.NOISE_WARNING_THRESHOLD_DB] ?: 55.0,
            lightWarningThresholdLx = prefs[Keys.LIGHT_WARNING_THRESHOLD_LX] ?: 25.0,
            idwPowerP = prefs[Keys.IDW_POWER_P] ?: 2.0,
            idwNoiseEnergyMode = prefs[Keys.IDW_NOISE_ENERGY_MODE] ?: true,
            heatmapAlpha = prefs[Keys.HEATMAP_ALPHA] ?: 0.65f,
            labDefaultsJson = prefs[Keys.LAB_DEFAULTS_JSON]
                ?: UserSettings.DEFAULT_LAB_DEFAULTS_JSON,
            policyNightStrict = prefs[Keys.POLICY_NIGHT_STRICT] ?: true,
            policyLowFreqSpectrum = prefs[Keys.POLICY_LOW_FREQ_SPECTRUM] ?: true,
            policyOutdoorGlareAlert = prefs[Keys.POLICY_OUTDOOR_GLARE_ALERT] ?: false,
            policyEmfExposureAlert = prefs[Keys.POLICY_EMF_EXPOSURE_ALERT] ?: true
        )
    }

    suspend fun setThemeMode(themeMode: String) {
        dataStore.edit { it[Keys.THEME_MODE] = themeMode }
    }

    suspend fun setActiveSiteId(siteId: String) {
        dataStore.edit { it[Keys.ACTIVE_SITE_ID] = siteId }
    }

    suspend fun setNoiseCalibration(offsetDb: Double, isCalibrated: Boolean) {
        require(offsetDb.isFinite()) { "offsetDb must be finite" }
        dataStore.edit {
            it[Keys.NOISE_CALIBRATION_OFFSET_DB] = offsetDb
            it[Keys.NOISE_IS_CALIBRATED] = isCalibrated
        }
    }

    suspend fun setNoiseAWeighting(enabled: Boolean) {
        dataStore.edit { it[Keys.NOISE_A_WEIGHTING_ENABLED] = enabled }
    }

    suspend fun setSamplingDefaults(sampleRateHz: Int, durationSec: Int) {
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
        require(durationSec in 0..MAX_CAPTURE_DURATION_SEC)
        dataStore.edit {
            it[Keys.DEFAULT_SAMPLE_RATE_HZ] = sampleRateHz
            it[Keys.DEFAULT_MEASURE_DURATION_SEC] = durationSec
        }
    }

    suspend fun saveCalibrationAndSampling(
        offsetDb: Double,
        isCalibrated: Boolean,
        aWeightingEnabled: Boolean,
        sampleRateHz: Int,
        durationSec: Int
    ) {
        require(offsetDb.isFinite()) { "offsetDb must be finite" }
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
        require(durationSec in 0..MAX_CAPTURE_DURATION_SEC)
        dataStore.edit {
            it[Keys.NOISE_CALIBRATION_OFFSET_DB] = offsetDb
            it[Keys.NOISE_IS_CALIBRATED] = isCalibrated
            it[Keys.NOISE_A_WEIGHTING_ENABLED] = aWeightingEnabled
            it[Keys.DEFAULT_SAMPLE_RATE_HZ] = sampleRateHz
            it[Keys.DEFAULT_MEASURE_DURATION_SEC] = durationSec
        }
    }

    suspend fun setThresholds(noiseThresholdDb: Double, lightThresholdLx: Double) {
        require(noiseThresholdDb.isFinite()) { "noiseThresholdDb must be finite" }
        require(lightThresholdLx.isFinite() && lightThresholdLx >= 0.0) {
            "lightThresholdLx must be finite and >= 0"
        }
        dataStore.edit {
            it[Keys.NOISE_WARNING_THRESHOLD_DB] = noiseThresholdDb
            it[Keys.LIGHT_WARNING_THRESHOLD_LX] = lightThresholdLx
        }
    }

    suspend fun setIdwSettings(powerP: Double, noiseEnergyMode: Boolean, heatmapAlpha: Float) {
        require(powerP.isFinite() && powerP > 0.0) { "powerP must be finite and > 0" }
        require(heatmapAlpha.isFinite() && heatmapAlpha in 0.0f..1.0f) {
            "heatmapAlpha must be in [0, 1]"
        }
        dataStore.edit {
            it[Keys.IDW_POWER_P] = powerP
            it[Keys.IDW_NOISE_ENERGY_MODE] = noiseEnergyMode
            it[Keys.HEATMAP_ALPHA] = heatmapAlpha
        }
    }

    suspend fun setLabDefaultsJson(json: String) {
        dataStore.edit { it[Keys.LAB_DEFAULTS_JSON] = json }
    }

    suspend fun setPolicyToggle(policyId: String, enabled: Boolean) {
        val key = when (policyId) {
            "night" -> Keys.POLICY_NIGHT_STRICT
            "spectrum" -> Keys.POLICY_LOW_FREQ_SPECTRUM
            "glare" -> Keys.POLICY_OUTDOOR_GLARE_ALERT
            "emf" -> Keys.POLICY_EMF_EXPOSURE_ALERT
            else -> return
        }
        dataStore.edit { it[key] = enabled }
    }
}
