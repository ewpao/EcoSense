package com.ecosense.app.feature.monitor

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlParams
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class NoiseLabPersistenceTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun savedNoiseLabRestoresResultsAndParametersAfterRoomReopens() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(folder.root, "noise-lab.db")
        fun open() = Room.databaseBuilder(context, EcoSenseDatabase::class.java, file.absolutePath).build()
        val params = NoiseControlParams(barrierOn = true)
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            val writer = open()
            val vm = NoiseLabViewModel(ExperimentRepository(writer, writer.experimentDao(), context))
            try {
                vm.useTeaching(null)
                vm.setParameters(params)
                vm.save()
                vm.save()
                val stored = withTimeout(10_000) { vm.state.first { (it.saved && !it.saving) || it.error != null } }
                assertThat(stored.saved).isTrue()
            } finally {
                vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
                writer.close()
            }
            val reader = open()
            try {
                val repository = ExperimentRepository(reader, reader.experimentDao(), context)
                val saved = withTimeout(10_000) { repository.observeExperiments(PollutionType.NOISE).first().single() }
                assertThat(saved.noiseLabParameters()).isEqualTo(params)
                assertThat(saved.beforeValue).isEqualTo(65.0)
                assertThat(saved.afterValue).isEqualTo(55.0)
                assertThat(saved.deltaValue).isEqualTo(-10.0)
            } finally {
                reader.close()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
