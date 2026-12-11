package ar.edu.dai.robotmonitor.presentation

import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.model.OperationBlock
import ar.edu.dai.robotmonitor.model.Robot
import ar.edu.dai.robotmonitor.repository.Operator

enum class FleetFilter { ALL, CRITICAL }

sealed interface FleetRefresh {
    data object Loading : FleetRefresh
    data object Updated : FleetRefresh
    data class Failed(val detail: String) : FleetRefresh
}

sealed interface OperationResult {
    data object None : OperationResult
    data object Pending : OperationResult
    data class Accepted(val detail: String) : OperationResult
    data class Rejected(val detail: String) : OperationResult
    data class Unknown(val detail: String) : OperationResult
}

sealed interface OperatorState {
    data object Initial : OperatorState
    data class Loading(val source: OperatorSource? = null) : OperatorState
    data class Loaded(val source: OperatorSource, val operator: Operator) : OperatorState
    data class Failed(val source: OperatorSource?, val detail: String) : OperatorState
}

data class RobotRow(
    val robot: Robot,
    val critical: Boolean,
    val ageSeconds: Long,
    val blockers: List<OperationBlock>,
    val operation: OperationResult
)

data class OperationNotice(val robotId: String, val detail: String)

data class RobotUiState(
    val refresh: FleetRefresh = FleetRefresh.Loading,
    val fleetSize: Int = 0,
    val filter: FleetFilter = FleetFilter.ALL,
    val search: String = "",
    val rows: List<RobotRow> = emptyList(),
    val operator: OperatorState = OperatorState.Initial,
    val operationNotice: OperationNotice? = null
)

internal fun OperationBlock.message(): String = when (this) {
    OperationBlock.PENDING -> "Ya hay una solicitud en curso."
    OperationBlock.WORKING -> "El robot está trabajando."
    OperationBlock.ERROR -> "El robot presenta un error."
    OperationBlock.LOW_BATTERY -> "Batería inferior al 20%."
    OperationBlock.STALE -> "Telemetría desactualizada. Actualizá la información."
}
