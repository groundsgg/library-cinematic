package gg.grounds.cinematic.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ClientApiTest {
  @Test
  void longFlightCrossesViewDistance() {
    var end = new Vec3(512, 80, 0);
    Flight flight = DemoRoutes.longFlight();
    assertEquals(64, flight.getDuration());
    assertEquals(256, flight.sample(32).getPosition().getX(), 1e-8);
    assertEquals(end, flight.polyline(0.05).getLast());
    assertThrows(UnsupportedOperationException.class, () -> flight.getArrivals().clear());
  }
}
