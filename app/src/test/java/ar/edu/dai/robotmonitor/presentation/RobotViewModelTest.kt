package ar.edu.dai.robotmonitor.presentation

import androidx.lifecycle.viewModelScope
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.model.OperationBlock
import ar.edu.dai.robotmonitor.model.Robot
import ar.edu.dai.robotmonitor.model.RobotStatus
import ar.edu.dai.robotmonitor.repository.GatewayDecision
import ar.edu.dai.robotmonitor.repository.Operator
import ar.edu.dai.robotmonitor.repository.RobotRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.SocketTimeoutException

@OptIn(ExperimentalCoroutinesApi::class)
class RobotViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeRobotRepository()
    private var now = 100_000L
    private lateinit var model: RobotViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        model.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun initialFetchIsUniqueAndFilterCombinesWithRoomAndSearch() = runTest {
        val releaseFetch = CompletableDeferred<Unit>()
        repository.refresh = { releaseFetch.await() }
        repository.fleet.value = listOf(atlas, nexo, orion)
        val observer = startModel()
        model.actualizar()
        model.actualizar()
        runCurrent()
        assertEquals(1, repository.fetchCalls)
        assertEquals(FleetRefresh.Loading, state.refresh)
        assertEquals(3, state.fleetSize)

        releaseFetch.complete(Unit)
        model.selectFilter(FleetFilter.CRITICAL)
        runCurrent()
        assertEquals(listOf("C-20", "Z-30"), state.ids())
        model.search("oRI")
        runCurrent()
        assertEquals(listOf("Z-30"), state.ids())
        model.search("c-20")
        runCurrent()
        assertEquals(listOf("C-20"), state.ids())

        repository.fleet.value = listOf(atlas, nexo.copy(battery = 20), orion)
        runCurrent()
        assertTrue(state.rows.isEmpty())
        assertEquals(3, state.fleetSize)

        observer.cancel()
        runCurrent()
        observe()
        runCurrent()
        assertEquals(FleetFilter.CRITICAL, state.filter)
        assertEquals("c-20", state.search)
        assertEquals(1, repository.fetchCalls)
    }

    @Test
    fun initialEmptyIsLoadingThenErrorAndOnlySuccessConfirmsEmpty() = runTest {
        val refresh = CompletableDeferred<Unit>()
        repository.refresh = { refresh.await() }
        startModel()
        assertEquals(FleetRefresh.Loading, state.refresh)
        refresh.completeExceptionally(SocketTimeoutException())
        runCurrent()
        assertTrue(state.refresh is FleetRefresh.Failed)
        assertEquals(0, state.fleetSize)

        repository.refresh = { repository.fleet.value = listOf(atlas) }
        model.actualizar()
        runCurrent()
        assertEquals(FleetRefresh.Updated, state.refresh)
        assertEquals(listOf(atlas.id), state.ids())
        repository.refresh = { throw SocketTimeoutException() }
        model.actualizar()
        runCurrent()
        assertTrue(state.refresh is FleetRefresh.Failed)
        assertEquals(listOf(atlas.id), state.ids())

        repository.refresh = { repository.fleet.value = emptyList() }
        model.actualizar()
        runCurrent()
        assertEquals(FleetRefresh.Updated, state.refresh)
        assertEquals(0, state.fleetSize)
    }

    @Test
    fun duplicateCallsAreGuardedBeforeReadingRoomAndOtherIdsRunIndependently() = runTest {
        repository.fleet.value = listOf(atlas, nexo.copy(battery = 20))
        val lookup = CompletableDeferred<Unit>()
        val first = CompletableDeferred<GatewayDecision>()
        val second = CompletableDeferred<GatewayDecision>()
        repository.beforeLookup = { lookup.await() }
        repository.operation = { if (it == atlas.id) first.await() else second.await() }
        val observer = startModel()

        repeat(8) { model.solicitar(atlas.id) }
        model.solicitar(nexo.id)
        runCurrent()
        assertEquals(listOf(atlas.id, nexo.id), repository.lookups)
        assertTrue(repository.posts.isEmpty())
        assertEquals(OperationResult.Pending, state.operation(atlas))
        assertEquals(OperationResult.Pending, state.operation(nexo))

        lookup.complete(Unit)
        runCurrent()
        assertEquals(listOf(atlas.id, nexo.id), repository.posts)
        model.selectFilter(FleetFilter.CRITICAL)
        repository.refresh = { repository.fleet.value = listOf(atlas.copy(status = RobotStatus.WORKING)) }
        model.actualizar()
        observer.cancel()
        runCurrent()
        first.complete(GatewayDecision(true, "Aceptada para evaluación"))
        second.complete(GatewayDecision(false, "Rechazo del gateway"))
        runCurrent()

        repository.fleet.value = listOf(nexo, atlas.copy(status = RobotStatus.WORKING))
        model.selectFilter(FleetFilter.ALL)
        observe()
        runCurrent()
        assertEquals(OperationResult.Accepted("Aceptada para evaluación"), state.operation(atlas))
        assertEquals(OperationResult.Rejected("Rechazo del gateway"), state.operation(nexo))
        assertEquals(RobotStatus.WORKING, state.rows.single { it.robot.id == atlas.id }.robot.status)
        assertEquals(listOf(atlas.id, nexo.id), repository.posts)
    }

    @Test
    fun operationRechecksExactClockAndCurrentRobotEvenBeforeNextUiTick() = runTest {
        repository.fleet.value = listOf(atlas)
        now = atlas.updatedAt + 30_000
        startModel()
        assertTrue(state.rows.single().blockers.isEmpty())

        now++
        model.solicitar(atlas.id)
        runCurrent()
        assertTrue(repository.posts.isEmpty())
        assertEquals(OperationBlock.STALE.message(), state.operationNotice?.detail)
        advanceTimeBy(250)
        runCurrent()
        assertEquals(listOf(OperationBlock.STALE), state.rows.single().blockers)

        now = atlas.updatedAt + 1
        repository.fleet.value = listOf(atlas.copy(battery = 19))
        model.solicitar(atlas.id)
        runCurrent()
        assertEquals(OperationBlock.LOW_BATTERY.message(), state.operationNotice?.detail)

        repository.fleet.value = emptyList()
        model.solicitar(atlas.id)
        runCurrent()
        assertEquals("El robot ya no figura en la flota.", state.operationNotice?.detail)
        assertTrue(repository.posts.isEmpty())
        assertEquals(1, repository.fetchCalls)
    }

    @Test
    fun timeoutIsUnknownAndCancellationReleasesReservationWithoutRetry() = runTest {
        repository.fleet.value = listOf(atlas)
        repository.operation = { throw SocketTimeoutException() }
        startModel()
        model.solicitar(atlas.id)
        runCurrent()
        val timeout = state.operation(atlas)
        assertTrue(timeout is OperationResult.Unknown)
        assertTrue(state.rows.single().blockers.isEmpty())
        model.actualizar()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(atlas.id), repository.posts)
        assertEquals(timeout, state.operation(atlas))

        repository.operation = { throw CancellationException("POST cancelado") }
        model.solicitar(atlas.id)
        runCurrent()
        assertEquals(timeout, state.operation(atlas))
        assertTrue(state.rows.single().blockers.isEmpty())
        assertEquals(listOf(atlas.id, atlas.id), repository.posts)
    }

    @Test
    fun operatorFailureReportsPublicSourceAndDoesNotTouchFleetOrFallBack() = runTest {
        repository.fleet.value = listOf(atlas)
        startModel()
        model.consultarOperador()
        runCurrent()
        assertTrue(state.operator is OperatorState.Failed)
        assertEquals(OperatorSource.PUBLIC, (state.operator as OperatorState.Failed).source)
        assertEquals(listOf(OperatorSource.PUBLIC), repository.operatorCalls)
        assertEquals(listOf(atlas.id), state.ids())
        assertEquals(1, repository.fetchCalls)
    }

    private fun TestScope.startModel(): kotlinx.coroutines.Job {
        model = RobotViewModel(repository) { now }
        return observe().also { runCurrent() }
    }

    private fun TestScope.observe() = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        model.uiState.collect {}
    }

    private val state get() = model.uiState.value
    private fun RobotUiState.ids() = rows.map { it.robot.id }
    private fun RobotUiState.operation(robot: Robot) = rows.single { it.robot.id == robot.id }.operation

    private class FakeRobotRepository : RobotRepository {
        val fleet = MutableStateFlow<List<Robot>>(emptyList())
        val lookups = mutableListOf<String>()
        val posts = mutableListOf<String>()
        val operatorCalls = mutableListOf<OperatorSource>()
        var fetchCalls = 0
        var refresh: suspend () -> Unit = {}
        var beforeLookup: suspend () -> Unit = {}
        var operation: suspend (String) -> GatewayDecision = { error("POST inesperado") }

        override fun observeFleet() = fleet

        override suspend fun refreshFleet() {
            fetchCalls++
            refresh()
        }

        override suspend fun findRobot(id: String): Robot? {
            lookups += id
            beforeLookup()
            return fleet.value.firstOrNull { it.id == id }
        }

        override suspend fun requestOperation(id: String): GatewayDecision {
            posts += id
            return operation(id)
        }

        override suspend fun operatorSource() = OperatorSource.PUBLIC

        override suspend fun findOperator(source: OperatorSource): Operator {
            operatorCalls += source
            throw SocketTimeoutException()
        }
    }

    private companion object {
        val atlas = Robot("A-10", "Atlas", "Recepción", 65, RobotStatus.IDLE, 98_000)
        val nexo = Robot("C-20", "Nexo", "Pasillo", 19, RobotStatus.IDLE, 98_000)
        val orion = Robot("Z-30", "Orion", "Depósito", 80, RobotStatus.ERROR, 98_000)
    }
}
