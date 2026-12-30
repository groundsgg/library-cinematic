import gg.grounds.cinematic.actor.ActorProvider;
import gg.grounds.cinematic.npc.NpcActors;
import gg.grounds.cinematic.paper.CameraSession;
import gg.grounds.cinematic.paper.PaperCamera;
import gg.grounds.cinematic.scene.CompiledCinematic;
import java.util.List;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class PaperConsumer {
  // Compile the actual plugin calls with the host API on compileOnly.
  static final class PluginCameras implements AutoCloseable {
    private final PaperCamera camera;

    PluginCameras(Plugin plugin) {
      this.camera = new PaperCamera(plugin);
    }

    CameraSession start(Player player, CompiledCinematic plan) {
      return camera.play(player, plan);
    }

    @Override
    public void close() {
      camera.close();
    }
  }

  public static void main(String[] args) {
    for (var entry :
        List.of(
            "org/bukkit/Bukkit.class",
            "net/minestom/server/MinecraftServer.class",
            "gg/grounds/npc/core/model/NpcModel.class",
            "gg/grounds/cinematic/editor/RouteEditor.class")) {
      if (ClassLoader.getSystemResource(entry) != null) throw new AssertionError(entry);
    }
    if (ClassLoader.getSystemResource("gg/grounds/cinematic/paper/PaperPerspective.class") == null)
      throw new AssertionError("Missing Paper camera");
    ActorProvider privateActors =
        new NpcActors()
            .provider(
                role -> {
                  throw new AssertionError("Unexpected acquisition");
                });
    if (privateActors == null) throw new AssertionError("Missing NPC provider");
  }
}
