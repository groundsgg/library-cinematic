import gg.grounds.cinematic.core.*;
import java.util.List;

public class CameraDemo {
  public static void main(String[] args) {
    Vec3 focus = new Vec3(4, 1, 4);
    Flight flight =
        new Flight(
            List.of(
                new Point(new Vec3(0, 3, 0), focus),
                new Point(new Vec3(4, 5, 1), focus),
                new Point(new Vec3(8, 3, 0), focus)),
            List.of(new Leg(3), new Leg(3)),
            Curve.CENTRIPETAL,
            6.0);
    for (int second = 0; second <= 6; second++) {
      System.out.println(second + "s " + flight.sample(second));
    }
    if (!flight.sample(6).getPosition().equals(new Vec3(8, 3, 0))) {
      throw new AssertionError("Unexpected final position");
    }
  }
}
