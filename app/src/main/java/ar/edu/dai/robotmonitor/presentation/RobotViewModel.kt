package ar.edu.dai.robotmonitor.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.model.OperationPolicy
import ar.edu.dai.robotmonitor.model.Robot
import ar.edu.dai.robotmonitor.repository.RobotRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.net.SocketTimeoutException

class RobotViewModel(
    private val repository: RobotRepository,
    private val nowMs: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private data class Fleet(
        val robots: List<Robot> = emptyList(),
        val refresh: FleetRefresh = FleetRefresh.Loading
    )

    private data class Selection(val filter: FleetFilter = FleetFilter.ALL, val search: String = "")
    private data class Operations(
        val byId: Map<String, OperationResult> = emptyMap(),
        val notice: OperationNotice? = null
    )

    private val refresh = MutableStateFlow<FleetRefresh>(FleetRefresh.Loading)
    private val fleet = MutableStateFlow(Fleet())
    private val selection = MutableStateFlow(Selection())
    private val operations = MutableStateFlow(Operations())
    private val operator = MutableStateFlow<OperatorState>(OperatorState.Initial)
    private var refreshing = false

    private val visibleFleet = combine(fleet, selection) { snapshot, selected ->
        val rows = snapshot.robots.filter { robot ->
            (selected.filter == FleetFilter.ALL || OperationPolicy.isCritical(robot)) &&
                (robot.name.contains(selected.search, ignoreCase = true) ||
                    robot.id.contains(selected.search, ignoreCase = true))
        }
        Triple(snapshot, selected, rows)
    }

    private val clock = flow {
        while (true) {
            emit(nowMs())
            delay(250)
        }
    }

    val uiState: StateFlow<RobotUiState> = combine(visibleFleet, operations, operator, clock) {
            (snapshot, selected, rows), requests, directory, now ->
        RobotUiState(
            refresh = snapshot.refresh,
            fleetSize = snapshot.robots.size,
            filter = selected.filter,
            search = selected.search,
            rows = rows.map { robot ->
                val result = requests.byId[robot.id] ?: OperationResult.None
                RobotRow(
                    robot = robot,
                    critical = OperationPolicy.isCritical(robot),
                    ageSeconds = OperationPolicy.ageMs(robot, now) / 1_000,
                    blockers = OperationPolicy.blockers(robot, now, result == OperationResult.Pending),
                    operation = result
                )
            },
            operator = directory,
            operationNotice = requests.notice
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), RobotUiState())

    init {
        viewModelScope.launch {
            refresh.collectLatest { phase ->
                if (phase == FleetRefresh.Loading) fleet.update { it.copy(refresh = phase) }
                try {
                    // La primera lectura de cada fase ocurre después de publicar esa fase.
                    // Cuando el GET termina, Room ya confirmó la transacción.
                    repository.observeFleet().collect { robots ->
                        fleet.value = Fleet(robots, phase)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    fleet.update {
                        it.copy(refresh = FleetRefresh.Failed("Error de lectura local. ${error.description()}"))
                    }
                }
            }
        }
        actualizar()
    }

    fun selectFilter(filter: FleetFilter) = selection.update { it.copy(filter = filter) }

    fun search(text: String) = selection.update { it.copy(search = text) }

    fun actualizar() {
        viewModelScope.launch {
            if (refreshing) return@launch
            refreshing = true
            refresh.value = FleetRefresh.Loading
            try {
                repository.refreshFleet()
                refresh.value = FleetRefresh.Updated
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                refresh.value = FleetRefresh.Failed(error.description())
            } finally {
                refreshing = false
            }
        }
    }

    fun solicitar(id: String) {
        viewModelScope.launch {
            val previous = operations.value.byId[id] ?: OperationResult.None
            if (previous == OperationResult.Pending) return@launch
            // La comprobación y la reserva ocurren en Main antes de la primera suspensión.
            setOperation(id, OperationResult.Pending)
            var dispatchStarted = false
            try {
                val robot = repository.findRobot(id)
                val reason = if (robot == null) {
                    "El robot ya no figura en la flota."
                } else {
                    OperationPolicy.blockers(robot, nowMs(), pending = false).firstOrNull()?.message()
                }
                if (reason != null) {
                    setOperation(id, previous, OperationNotice(id, reason))
                    return@launch
                }
                dispatchStarted = true
                val reply = repository.requestOperation(id)
                val result = if (reply.accepted) OperationResult.Accepted(reply.detail)
                else OperationResult.Rejected(reply.detail)
                setOperation(id, result)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (dispatchStarted) {
                    setOperation(id, OperationResult.Unknown(error.description()))
                } else {
                    setOperation(id, previous, OperationNotice(id, "No se pudo validar el robot. ${error.description()}"))
                }
            } finally {
                if (operations.value.byId[id] == OperationResult.Pending) setOperation(id, previous)
            }
        }
    }

    private fun setOperation(id: String, result: OperationResult, notice: OperationNotice? = null) {
        operations.update { current ->
            val results = if (result == OperationResult.None) current.byId - id else current.byId + (id to result)
            val visibleNotice = notice ?: current.notice?.takeUnless { it.robotId == id }
            Operations(results, visibleNotice)
        }
    }

    fun consultarOperador() {
        viewModelScope.launch {
            if (operator.value is OperatorState.Loading) return@launch
            val previous = operator.value
            operator.value = OperatorState.Loading()
            var source: OperatorSource? = null
            try {
                source = repository.operatorSource()
                operator.value = OperatorState.Loading(source)
                operator.value = OperatorState.Loaded(source, repository.findOperator(source))
            } catch (error: CancellationException) {
                operator.value = previous
                throw error
            } catch (error: Exception) {
                operator.value = OperatorState.Failed(source, error.description())
            }
        }
    }

    companion object {
        fun factory(repository: RobotRepository): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == RobotViewModel::class.java)
                return RobotViewModel(repository) as T
            }
        }
    }
}

private fun Exception.description(): String = when (this) {
    is SocketTimeoutException -> "Se agotó el tiempo de espera."
    is HttpException -> "HTTP ${code()} (${message()})."
    else -> localizedMessage?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
