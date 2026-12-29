import gg.grounds.cinematic.core.Pose;
import gg.grounds.cinematic.editor.CinematicFiles;
import gg.grounds.cinematic.editor.CompiledCinematic;
import gg.grounds.cinematic.editor.SceneStore;
import gg.grounds.cinematic.minestom.CameraView;
import gg.grounds.cinematic.minestom.Playback;
import gg.grounds.cinematic.minestom.Result;
import java.nio.file.Path;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;

public final class Consumer implements CameraView {
  private int closes;
  private Pos last;

  public boolean prepare(Pos position) {
    return true;
  }

  public void show(Pos position) {
    last = position;
  }

  public void move(Pos position) {
    last = position;
  }

  public void cut(Pos position) {
    move(position);
  }

  public void advance(double seconds) {}

  public void close() {
    closes++;
  }

  public static void main(String[] args) {
    var loaded = new SceneStore(Path.of("../cinematics/scenes")).load("market");
    if (loaded.getProblem() != null) throw new AssertionError(loaded.getProblem());
    var market = loaded.getDocument();
    var files = new CinematicFiles(Path.of("../cinematics"));
    for (String id : new String[] {"pan", "layers", "reprise", "storm", "market"}) {
      CompiledCinematic plan = id.equals("market") ? market.getPlan() : files.load(id);
      Pose end = plan.sample(plan.getDuration());
      var view = new Consumer();
      try (var playback = new Playback(plan, Vec.ZERO, view)) {
        if (id.equals("market")) {
          playback.bindActors(
              actor ->
                  new gg.grounds.cinematic.editor.ActorBinding() {
                    public java.util.Map<String, Double> getClips() {
                      return java.util.Map.of("wave", 2.0);
                    }

                    public gg.grounds.cinematic.core.Vec3 anchor(
                        String name, gg.grounds.cinematic.editor.RootPose pose) {
                      return null;
                    }

                    public boolean speaking(double seconds) {
                      return false;
                    }

                    public void render(
                        gg.grounds.cinematic.editor.RootPose root,
                        gg.grounds.cinematic.editor.ClipPose clip,
                        Pose head) {}

                    public void close() {}
                  });
        }
        playback.start(0);
        playback.pause();
        playback.resume();
        playback.tick(0);
        playback.setSpeed(2.0);
        playback.tick((long) Math.ceil(plan.getDuration() * 1e9) + 1);
        if (playback.getCompletion().toCompletableFuture().getNow(null) != Result.COMPLETED
            || view.last.x() != end.getPosition().getX()) {
          throw new AssertionError(id);
        }
      }
      if (view.closes != 1) throw new AssertionError("Unexpected cleanup count for " + id);
    }
  }
}
