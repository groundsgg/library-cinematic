import gg.grounds.cinematic.asset.SceneValidator;
import gg.grounds.cinematic.core.*;
import gg.grounds.cinematic.story.DecisionEnd;
import gg.grounds.cinematic.story.DecisionRound;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class CameraDemo {
  public static void main(String[] args) throws java.io.IOException {
    if (ClassLoader.getSystemResource("net/minestom/server/MinecraftServer.class") != null)
      throw new AssertionError("Unexpected server dependency");
    if (ClassLoader.getSystemResource("gg/grounds/cinematic/editor/RouteEditor.class") != null)
      throw new AssertionError("Unexpected authoring dependency");
    var text = Files.readString(Path.of("../cinematics/scenes/market.json"));
    var events = new ArrayList<String>();
    var validator =
        new SceneValidator(
            scene -> {
              events.add(scene.getId());
              return null;
            });
    var loaded = validator.validate("market", text);
    if (loaded.getProblem() != null) throw new AssertionError(loaded.getProblem());
    var market = loaded.getDocument();
    var chapter = market.getChapters().get(market.getId());
    if (chapter.getAudio().isEmpty() || chapter.getVisuals().getLayers().isEmpty())
      throw new AssertionError("Missing market tracks");
    var vote =
        new DecisionRound(
            chapter.getRule(),
            Set.of("viewer"),
            chapter.getBranches().keySet(),
            10,
            (end, answer) -> {
              if (end != DecisionEnd.SELECTED) throw new AssertionError(end);
              events.add(chapter.getBranches().get(answer).getTarget());
            });
    if (!vote.vote("viewer", "gate", 1) || !events.equals(List.of("market", "gate")))
      throw new AssertionError(events);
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
    Pan pan = new Pan(List.of(new PanKey(0, 170, 0), new PanKey(6, -170, 15)));
    Aim moving = (time, camera) -> new Vec3(time, 1, 4);
    if (!flight.sample(3, moving).getLookAt().equals(new Vec3(3, 1, 4))) {
      throw new AssertionError("Unexpected moving target");
    }
    for (int second = 0; second <= 6; second++) {
      System.out.println(second + "s " + flight.sample(second, pan));
    }
    if (!flight.sample(6).getPosition().equals(new Vec3(8, 3, 0))) {
      throw new AssertionError("Unexpected final position");
    }
  }
}
