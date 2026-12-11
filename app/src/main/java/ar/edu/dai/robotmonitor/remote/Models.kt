package ar.edu.dai.robotmonitor.remote

data class RobotDto(
    val id: String?,
    val name: String?,
    val sector: String?,
    val battery: Int?,
    val status: String?,
    val updatedAt: Long? // Epoch milliseconds; instante de generación de la muestra.
)

// Los campos anulables permiten distinguir un campo ausente de false o cero al leer con Gson.
data class OperationReply(val accepted: Boolean?, val detail: String?)

