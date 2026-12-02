package com.ecosense.app.feature.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosense.app.core.model.Experiment
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SimulationScope(val lab: TeachingSimulation, val pointId: String?) {
    val key get() = "${lab.factor.name}:${pointId.orEmpty()}"
}

internal data class SimulationLabState(
    val scope: SimulationScope? = null,
    val inputs: Map<String, String>? = null,
    val saved: Experiment? = null,
    val saving: Boolean = false,
    val error: String? = null
)

internal class SimulationLabViewModel(private val persist: suspend (Experiment) -> Unit) : ViewModel() {
    private val _state = MutableStateFlow(SimulationLabState())
    val state = _state.asStateFlow()

    fun changeScope(scope: SimulationScope?) = _state.update {
        if (it.scope == scope) it else SimulationLabState(scope = scope)
    }

    fun start(scope: SimulationScope) = _state.update {
        if (it.scope == scope && it.saving) it else SimulationLabState(scope, scope.lab.defaults())
    }

    fun edit(scope: SimulationScope, key: String, text: String) = _state.update {
        val inputs = it.inputs
        if (it.scope != scope || it.saving || inputs == null || key !in inputs) it
        else it.copy(inputs = inputs + (key to text.take(24)), error = null)
    }

    fun reopen(experiment: Experiment) {
        val lab = TeachingSimulation.forExperiment(experiment) ?: return
        val scope = SimulationScope(lab, experiment.pointId)
        if (lab.restore(experiment) == null) return
        _state.update {
            if (it.scope == scope && it.saving) it else SimulationLabState(scope, saved = experiment)
        }
    }

    fun forget(ids: Set<String>) = _state.update {
        if (it.saved?.id in ids) SimulationLabState(scope = it.scope) else it
    }

    fun save(scope: SimulationScope) {
        val draft = _state.value
        if (draft.scope != scope || draft.saving) return
        val values = draft.inputs?.let(scope.lab::parse) ?: return
        val experiment = scope.lab.createExperiment(UUID.randomUUID().toString(), scope.pointId, System.currentTimeMillis(), values)
            ?: return
        val saving = draft.copy(saving = true, error = null)
        if (!_state.compareAndSet(draft, saving)) return
        viewModelScope.launch {
            try {
                persist(experiment)
                _state.update { if (it === saving) SimulationLabState(scope, saved = experiment) else it }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update { if (it === saving) draft.copy(error = "保存方案失败，参数已保留。请重试。") else it }
            }
        }
    }
}
