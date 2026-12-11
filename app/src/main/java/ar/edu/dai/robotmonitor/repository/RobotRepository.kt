package ar.edu.dai.robotmonitor.repository

import androidx.room.withTransaction
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.local.RobotEntity
import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.model.Robot
import ar.edu.dai.robotmonitor.model.RobotStatus
import ar.edu.dai.robotmonitor.remote.ApiClient
import ar.edu.dai.robotmonitor.remote.RobotDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class GatewayDecision(val accepted: Boolean, val detail: String)
data class Operator(val name: String, val username: String)

interface RobotRepository {
    fun observeFleet(): Flow<List<Robot>>
    suspend fun refreshFleet()
    suspend fun findRobot(id: String): Robot?
    suspend fun requestOperation(id: String): GatewayDecision
    suspend fun operatorSource(): OperatorSource
    suspend fun findOperator(source: OperatorSource): Operator
}

class RoomRobotRepository(
    private val database: RobotDatabase,
    private val client: ApiClient
) : RobotRepository {
    private val dao = database.robotDao()

    override fun observeFleet(): Flow<List<Robot>> =
        dao.observarTodos().map { robots -> robots.map(RobotEntity::toRobot) }

    override suspend fun refreshFleet() {
        val incoming = client.api.obtenerRobots().map(RobotDto::toEntity)
        require(incoming.map(RobotEntity::id).toSet().size == incoming.size) {
            "La respuesta de flota contiene IDs duplicados."
        }
        database.withTransaction {
            dao.eliminarTodos()
            dao.insertarTodos(incoming)
        }
    }

    override suspend fun findRobot(id: String): Robot? = dao.buscarPorId(id)?.toRobot()

    override suspend fun requestOperation(id: String): GatewayDecision {
        val reply = client.api.solicitarOperacion(id)
        return GatewayDecision(
            accepted = requireNotNull(reply.accepted) { "La respuesta no indica aceptación ni rechazo." },
            detail = requireNotNull(reply.detail) { "La respuesta no contiene el detalle de la solicitud." }
        )
    }

    override suspend fun operatorSource(): OperatorSource = client.operatorSource()

    override suspend fun findOperator(source: OperatorSource): Operator {
        val api = when (source) {
            OperatorSource.PUBLIC -> client.publicOperator
            OperatorSource.MOCK -> client.mockOperator
        }
        val reply = api.consultarOperador()
        return Operator(
            name = requireNotNull(reply.name) { "La respuesta del directorio no contiene un nombre." },
            username = requireNotNull(reply.username) { "La respuesta del directorio no contiene un usuario." }
        )
    }
}

private fun RobotDto.toEntity(): RobotEntity {
    val id = requireNotNull(id) { "Falta el ID de un robot." }
    require(id.isNotBlank()) { "El ID de un robot está vacío." }
    val battery = requireNotNull(battery) { "Falta la batería de $id." }
    require(battery in 0..100) { "Batería fuera de rango para $id." }
    val status = RobotStatus.entries.firstOrNull { it.name == this.status }
    requireNotNull(status) { "Estado inválido para $id." }
    val timestamp = requireNotNull(updatedAt) { "Falta updatedAt para $id." }
    require(timestamp >= 0) { "updatedAt inválido para $id." }
    return RobotEntity(
        id = id,
        name = requireNotNull(name) { "Falta el nombre de $id." },
        sector = requireNotNull(sector) { "Falta el sector de $id." },
        battery = battery,
        status = status.name,
        updatedAt = timestamp
    )
}

private fun RobotEntity.toRobot() = Robot(id, name, sector, battery, RobotStatus.valueOf(status), updatedAt)
