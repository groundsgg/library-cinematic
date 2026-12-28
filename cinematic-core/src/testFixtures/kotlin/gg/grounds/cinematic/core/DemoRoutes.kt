package gg.grounds.cinematic.core

/** Translate both position and lookAt by the same world anchor in each adapter. */
public object DemoRoutes {
    @JvmStatic
    public fun cornerPoints(): List<Point> {
        val target = Vec3(9.5, 5.0, 9.5)
        return listOf(0 to 0, 14 to 2, 16 to 3, 15 to 8, 28 to 12).map { (x, z) ->
            Point(Vec3(x.toDouble(), 0.0, z.toDouble()), target)
        }
    }

    @JvmStatic
    public fun corner(): Flight = Flight(cornerPoints(), List(4) { Leg() }, totalSeconds = 24.0)

    @JvmStatic
    public fun longFlight(): Flight {
        val target = Vec3(265.5, 76.5, 9.5)
        return Flight(
            listOf(Point(Vec3(0.0, 80.0, 0.0), target), Point(Vec3(512.0, 80.0, 0.0), target)),
            listOf(Leg(8.0)),
        )
    }
}
