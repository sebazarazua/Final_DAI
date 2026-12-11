package ar.edu.dai.robotmonitor.model

object OperationPolicy {
    const val MIN_BATTERY = 20
    const val MAX_AGE_MS = 30_000L

    fun isCritical(robot: Robot): Boolean =
        robot.status == RobotStatus.ERROR || robot.battery < MIN_BATTERY

    fun ageMs(robot: Robot, nowMs: Long): Long = (nowMs - robot.updatedAt).coerceAtLeast(0)

    fun blockers(robot: Robot, nowMs: Long, pending: Boolean): List<OperationBlock> = buildList {
        if (pending) add(OperationBlock.PENDING)
        when (robot.status) {
            RobotStatus.IDLE -> Unit
            RobotStatus.WORKING -> add(OperationBlock.WORKING)
            RobotStatus.ERROR -> add(OperationBlock.ERROR)
        }
        if (robot.battery < MIN_BATTERY) add(OperationBlock.LOW_BATTERY)
        if (ageMs(robot, nowMs) > MAX_AGE_MS) add(OperationBlock.STALE)
    }
}

enum class OperationBlock { PENDING, WORKING, ERROR, LOW_BATTERY, STALE }
