package gg.grounds.cinematic.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class AimTest {
    private val origin = Vec3(0.0, 0.0, 0.0)
    private val target = Vec3(0.0, 1.0, 1.0)
    private val flight =
        Flight(
            listOf(Point(origin, target, 2.0), Point(Vec3(4.0, 0.0, 0.0), target)),
            listOf(Leg(seconds = 2.0, easing = Easing.SMOOTHSTEP)),
        )

    @Test
    fun shortestTurnDuringHoldAndSmoothTravel() {
        val pan = Pan(listOf(PanKey(0.0, 170.0, 0.0), PanKey(2.0, -170.0, 0.0)))
        val mid = flight.sample(1.0, pan)
        assertEquals(origin, mid.position)
        assertEquals(-1.0, mid.lookAt.z, 1e-10)
        assertEquals(
            -kotlin.math.sin(Math.toRadians(173.125)),
            flight.sample(0.5, pan).lookAt.x,
            1e-10,
        )
        assertEquals(0.625, flight.sample(2.5, pan).position.x, 1e-10)
        assertEquals(flight.sample(4.0, pan), flight.sample(10.0, pan))
    }

    @Test
    fun liveFocusClampsAndFallsBack() {
        val moving = Aim { t, _ -> Vec3(t, 2.0, 3.0) }
        assertEquals(Vec3(4.0, 2.0, 3.0), flight.sample(6.0, moving).lookAt)
        assertEquals(Vec3(0.0, 2.0, 3.0), flight.sample(-1.0, moving).lookAt)
        assertEquals(flight.sample(1.0), flight.sample(1.0) { _, _ -> null })
        assertEquals(flight.sample(2.5), flight.sample(2.5) { _, p -> p })
    }

    @Test
    fun invalidKeys() {
        val key = PanKey(1.0, 0.0, 0.0)
        assertThrows<IllegalArgumentException> { Pan(emptyList()) }
        assertThrows<IllegalArgumentException> { Pan(listOf(key, key)) }
        assertThrows<IllegalArgumentException> { key.copy(pitch = 91.0) }
        assertThrows<IllegalArgumentException> { key.copy(yaw = Double.NaN) }
    }
}
