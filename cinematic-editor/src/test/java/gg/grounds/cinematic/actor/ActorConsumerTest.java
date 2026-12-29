package gg.grounds.cinematic.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import gg.grounds.cinematic.core.Vec3;
import gg.grounds.cinematic.scene.Cinematic;
import gg.grounds.cinematic.scene.Shot;
import java.util.List;
import org.junit.jupiter.api.Test;

class ActorConsumerTest {
  @Test
  void assembleAndReadWithoutHost() {
    var point = new Waypoint(new Vec3(1, 2, 3));
    var actor = new Actor("guide", "guard", List.of(point));
    var stage = new Stage(List.of(actor), List.of(new FocusKey(0, "guide")));
    var doc = new Cinematic(List.of(new Shot("intro")), stage).toJson();
    assertEquals(
        ActorSource.MODEL, Cinematic.fromJson(doc).getStage().getActors().getFirst().getSource());
    assertThrows(ClassNotFoundException.class, () -> Class.forName("net.minestom.server.MinecraftServer"));
  }
}
