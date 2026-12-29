package gg.grounds.cinematic.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FlightTest {
    private val target = Vec3(0.0, 5.0, 0.0)

    private fun point(x: Double, z: Double = 0.0, hold: Double = 0.0) =
        Point(Vec3(x, 0.0, z), target, hold)

    @Test
    fun smoothPointsCarryVelocityAcrossUnequalLegs() {
        val points = listOf(point(0.0), point(8.0), point(12.0), point(16.0))
        val flight =
            Flight(
                points,
                listOf(2.0, 4.0, 4.0).map { Leg(seconds = it, easing = Easing.SMOOTHSTEP) },
            )
        assertEquals(listOf(0.0, 2.0, 6.0, 10.0), flight.arrivals)
        for ((time, speed) in listOf(2.0 to 1.6, 6.0 to 1.0)) {
            fun x(t: Double) = flight.sample(t).position.x
            assertEquals(speed, (x(time) - x(time - .001)) / .001, .01)
            assertEquals(speed, (x(time + .001) - x(time)) / .001, .01)
            assertTrue(x(time + .05) - x(time - .05) > .09)
        }
    }

    @Test
    fun smoothRunsStopForHoldsAndCuts() {
        val smooth = Leg(seconds = 1.0, easing = Easing.SMOOTHSTEP)
        val flight =
            Flight(
                listOf(point(0.0), point(1.0, hold = 1.0), point(2.0), point(3.0), point(4.0)),
                listOf(smooth, smooth, smooth.copy(cut = true), smooth),
            )
        for (t in listOf(.999, 1.5, 2.001)) assertEquals(1.0, flight.sample(t).position.x, .00001)
        for (t in listOf(2.999, 3.8)) assertEquals(2.0, flight.sample(t).position.x, .00001)
        assertEquals(3.0, flight.sample(4.001).position.x, .00001)
    }

    @Test
    fun scalesOnlyFlexibleSegments() {
        val flight =
            Flight(
                listOf(point(0.0), point(1.0, hold = 2.0), point(5.0), point(7.0)),
                listOf(Leg(), Leg(seconds = 4.0), Leg()),
                Curve.LINEAR,
                24.0,
            )
        assertEquals(listOf(0.0, 6.0, 12.0, 24.0), flight.arrivals)
        assertEquals(point(1.0).position, flight.sample(7.5).position)
        assertEquals(point(3.0).position, flight.sample(10.0).position)
        assertEquals(point(7.0).position, flight.sample(24.0).position)
    }

    @Test
    fun spacingFollowsSpeedEvenOnStraightSplineWithUnequalKnots() {
        val flight =
            Flight(listOf(point(0.0), point(1.0), point(21.0)), List(2) { Leg(speed = 2.0) })
        for (i in 0..105) assertEquals(i * 0.2, flight.sample(i / 10.0).position.x, 0.001)
    }

    @Test
    fun previewMatchesFlightAroundTightCorner() {
        val points = DemoRoutes.cornerPoints()
        val flight = DemoRoutes.corner()
        val line = flight.polyline(0.02)
        assertTrue(line.size > 5)
        for (i in points.indices) {
            assertEquals(points[i].position, flight.sample(flight.arrivals[i]).position)
            assertEquals(1, line.count { it == points[i].position })
        }
        for (i in 0..2400) {
            val p = flight.sample(i / 100.0).position
            val distance =
                (1 until line.size).minOf { j ->
                    val a = line[j - 1]
                    val v = line[j] - a
                    val w = p - a
                    val t = ((w.x * v.x + w.z * v.z) / (v.x * v.x + v.z * v.z)).coerceIn(0.0, 1.0)
                    p.distance(a + v * t)
                }
            assertTrue(distance <= 0.02, "Distance at $i was $distance")
        }
    }

    @Test
    fun linearReferenceUsesSmoothstepForBothPositionAndTarget() {
        val b = Point(Vec3(8.0, 0.0, 0.0), Vec3(8.0, 5.0, 0.0), 1.0)
        val flight =
            Flight(
                listOf(point(0.0), b),
                listOf(Leg(seconds = 4.0, easing = Easing.SMOOTHSTEP)),
                Curve.LINEAR,
            )
        assertEquals(1.25, flight.sample(1.0).position.x, 1e-9)
        assertEquals(1.25, flight.sample(1.0).lookAt.x, 1e-9)
        assertEquals(5.0, flight.duration)
        assertEquals(flight.sample(4.0), flight.sample(6.0))
        assertEquals(flight.sample(0.0), flight.sample(-1.0))
    }

    @Test
    fun impossibleTimesAndInvalidInputsFail() {
        val points = listOf(point(0.0, hold = 1.0), point(2.0))
        assertThrows<IllegalArgumentException> { Flight(points, listOf(Leg()), totalSeconds = 1.0) }
        assertThrows<IllegalArgumentException> {
            Flight(points, listOf(Leg(seconds = 1.0)), totalSeconds = 3.0)
        }
        assertThrows<IllegalArgumentException> { Flight(points, emptyList()) }
        assertThrows<IllegalArgumentException> {
            Flight(listOf(point(1.0), point(1.0)), listOf(Leg()))
        }
        assertThrows<IllegalArgumentException> { Leg(speed = Double.NaN) }
        assertThrows<IllegalArgumentException> { Point(target, target) }
        val flight = Flight(points, listOf(Leg()))
        assertThrows<IllegalArgumentException> { flight.polyline(0.0) }
        assertThrows<IllegalArgumentException> { flight.sample(Double.POSITIVE_INFINITY) }
    }

    @Test
    fun crossingTargetFailsAtSample() {
        val target = Vec3(0.0, 0.0, 0.0)
        val flight =
            Flight(
                listOf(Point(Vec3(-1.0, 0.0, 0.0), target), Point(Vec3(1.0, 0.0, 0.0), target)),
                listOf(Leg(seconds = 2.0)),
            )
        assertThrows<IllegalArgumentException> { flight.sample(1.0) }
    }

    @Test
    fun shortSegmentsAndFinalHold() {
        val flight =
            Flight(listOf(point(0.0), point(0.00001, hold = 0.25)), listOf(Leg(speed = 1.0)))
        assertEquals(0.25001, flight.duration, 1e-9)
        assertEquals(0.000005, flight.sample(0.000005).position.x, 1e-12)
    }
}
