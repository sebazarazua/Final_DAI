package ar.edu.dai.robotmonitor.model

enum class RobotStatus { IDLE, WORKING, ERROR }

data class Robot(
    val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: RobotStatus,
    val updatedAt: Long
)
