package ar.edu.dai.robotmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.model.OperationBlock
import ar.edu.dai.robotmonitor.presentation.FleetFilter
import ar.edu.dai.robotmonitor.presentation.FleetRefresh
import ar.edu.dai.robotmonitor.presentation.OperationResult
import ar.edu.dai.robotmonitor.presentation.OperatorState
import ar.edu.dai.robotmonitor.presentation.RobotRow
import ar.edu.dai.robotmonitor.presentation.RobotUiState
import ar.edu.dai.robotmonitor.presentation.RobotViewModel
import ar.edu.dai.robotmonitor.presentation.message

@Composable
fun RobotRoute(viewModel: RobotViewModel) {
    // Compose 1.6 publica el propietario aquí. El acceso directo también funciona con R8.
    val state by viewModel.uiState.collectAsStateWithLifecycle(lifecycleOwner = LocalLifecycleOwner.current)
    RobotScreen(
        state = state,
        onRefresh = viewModel::actualizar,
        onFilter = viewModel::selectFilter,
        onSearch = viewModel::search,
        onOperator = viewModel::consultarOperador,
        onOperation = viewModel::solicitar
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RobotScreen(
    state: RobotUiState,
    onRefresh: () -> Unit,
    onFilter: (FleetFilter) -> Unit,
    onSearch: (String) -> Unit,
    onOperator: () -> Unit,
    onOperation: (String) -> Unit
) {
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "Robot Operations Monitor",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )
            }
            item { FleetStatus(state.refresh, state.fleetSize > 0, onRefresh) }
            item { OperatorPanel(state.operator, onOperator) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = state.search,
                        onValueChange = onSearch,
                        label = { Text("Buscar por nombre o ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.filter == FleetFilter.ALL,
                            onClick = { onFilter(FleetFilter.ALL) },
                            label = { Text("Todos") }
                        )
                        FilterChip(
                            selected = state.filter == FleetFilter.CRITICAL,
                            onClick = { onFilter(FleetFilter.CRITICAL) },
                            label = { Text("Críticos") }
                        )
                    }
                    Text(
                        "Robots visibles: ${state.rows.size} de ${state.fleetSize}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    if (state.fleetSize > 0 && state.rows.isEmpty()) {
                        Text("Ningún robot coincide con la búsqueda o el filtro.")
                    }
                }
            }
            state.operationNotice?.let { notice ->
                item {
                    Text(
                        "${notice.robotId}: ${notice.detail}",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
            items(state.rows, key = { "robot:${it.robot.id}" }) { row ->
                RobotCard(row, onOperation = { onOperation(row.robot.id) })
            }
        }
    }
}

@Composable
private fun FleetStatus(refresh: FleetRefresh, hasRobots: Boolean, onRefresh: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Button(
            onClick = onRefresh,
            enabled = refresh != FleetRefresh.Loading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Actualizar")
        }
        if (refresh == FleetRefresh.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val message = when (refresh) {
            FleetRefresh.Loading -> if (hasRobots) "Actualizando. Se muestran los últimos datos guardados."
            else "Cargando la flota…"
            FleetRefresh.Updated -> if (hasRobots) "Flota actualizada." else "Flota vacía confirmada."
            is FleetRefresh.Failed -> {
                val context = if (hasRobots) "Se muestran los últimos datos guardados." else "Sin datos almacenados."
                "No se pudo actualizar la flota. ${refresh.detail} ${context}"
            }
        }
        Text(
            message,
            color = if (refresh is FleetRefresh.Failed) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun OperatorPanel(state: OperatorState, onOperator: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Operador", style = MaterialTheme.typography.titleMedium)
            val message = when (state) {
                OperatorState.Initial -> "Sin consulta."
                is OperatorState.Loading -> state.source?.let { "Consultando. Origen: ${it.label()}." }
                    ?: "Consultando operador…"
                is OperatorState.Loaded -> "${state.operator.name} (@${state.operator.username}) · ${state.source.label()}"
                is OperatorState.Failed -> {
                    val origin = state.source?.label() ?: "Origen sin determinar"
                    "No se pudo consultar el operador. ${origin}. ${state.detail}"
                }
            }
            Text(
                message,
                color = if (state is OperatorState.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (state is OperatorState.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = onOperator, enabled = state !is OperatorState.Loading) {
                Text("Consultar operador")
            }
        }
    }
}

@Composable
private fun RobotCard(row: RobotRow, onOperation: () -> Unit) {
    val robot = row.robot
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${robot.id} · ${robot.name}", style = MaterialTheme.typography.titleMedium)
            if (row.critical) {
                Text(
                    "Crítico",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text("Sector: ${robot.sector}")
            Text("Estado: ${robot.status.name} · Batería: ${robot.battery}%")
            LinearProgressIndicator(progress = { robot.battery / 100f }, modifier = Modifier.fillMaxWidth())
            Text("Antigüedad de telemetría: ${row.ageSeconds} s", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = onOperation,
                enabled = row.blockers.isEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Solicitar operación")
            }
            row.blockers.filterNot { it == OperationBlock.PENDING }.forEach {
                Text(it.message(), style = MaterialTheme.typography.bodySmall)
            }
            OperationStatus(row.operation)
        }
    }
}

@Composable
private fun OperationStatus(result: OperationResult) {
    val text = when (result) {
        OperationResult.None -> "Sin solicitudes."
        OperationResult.Pending -> "Solicitud en curso."
        is OperationResult.Accepted -> "Aceptada por el gateway. ${result.detail}"
        is OperationResult.Rejected -> "Rechazo explícito. ${result.detail}"
        is OperationResult.Unknown -> "Resultado desconocido. ${result.detail}"
    }
    if (result == OperationResult.Pending) LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

private fun OperatorSource.label(): String = when (this) {
    OperatorSource.PUBLIC -> "HTTPS público"
    OperatorSource.MOCK -> "Mock local"
}
