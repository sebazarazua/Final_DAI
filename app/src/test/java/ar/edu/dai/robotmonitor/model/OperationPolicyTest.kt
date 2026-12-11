package ar.edu.dai.robotmonitor.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationPolicyTest {
    private val robot = Robot("AR-21", "Unidad", "Sector", 20, RobotStatus.IDLE, 100_000)

    @Test
    fun criticalRequiresErrorOrBatteryBelowTwenty() {
        assertTrue(OperationPolicy.isCritical(robot.copy(battery = 19)))
        assertTrue(OperationPolicy.isCritical(robot.copy(status = RobotStatus.ERROR, battery = 90)))
        assertFalse(OperationPolicy.isCritical(robot))
        assertFalse(OperationPolicy.isCritical(robot.copy(status = RobotStatus.WORKING, battery = 21)))
    }

    @Test
    fun batteryAndAgeUseInclusiveLimits() {
        assertEquals(emptyList<OperationBlock>(), OperationPolicy.blockers(robot, 130_000, pending = false))
        assertEquals(
            listOf(OperationBlock.STALE),
            OperationPolicy.blockers(robot.copy(battery = 21), 130_001, pending = false)
        )
        assertEquals(
            listOf(OperationBlock.LOW_BATTERY),
            OperationPolicy.blockers(robot.copy(battery = 19), 129_999, pending = false)
        )
    }

    @Test
    fun workingErrorAndPendingEachBlockOperations() {
        assertEquals(
            listOf(OperationBlock.PENDING),
            OperationPolicy.blockers(robot, 100_000, pending = true)
        )
        assertEquals(
            listOf(OperationBlock.WORKING),
            OperationPolicy.blockers(robot.copy(status = RobotStatus.WORKING), 100_000, pending = false)
        )
        assertEquals(
            listOf(OperationBlock.ERROR),
            OperationPolicy.blockers(robot.copy(status = RobotStatus.ERROR), 100_000, pending = false)
        )
    }
}
