import gg.grounds.cinematic.core.Pose;
import gg.grounds.cinematic.editor.CinematicFiles;
import gg.grounds.cinematic.editor.CompiledCinematic;
import gg.grounds.cinematic.editor.DecisionEnd;
import gg.grounds.cinematic.editor.DecisionRound;
import gg.grounds.cinematic.editor.DecisionRule;
import gg.grounds.cinematic.editor.DialogueLine;
import gg.grounds.cinematic.editor.DialogueMode;
import gg.grounds.cinematic.editor.DialogueTrack;
import gg.grounds.cinematic.editor.LineText;
import gg.grounds.cinematic.editor.ReplyKind;
import gg.grounds.cinematic.editor.SceneStore;
import gg.grounds.cinematic.minestom.CameraView;
import gg.grounds.cinematic.minestom.Playback;
import gg.grounds.cinematic.minestom.Result;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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

  private static void verifyDecision(CompiledCinematic plan) {
    var events = new ArrayList<String>();
    var vote =
        new DecisionRound(
            DecisionRule.INDIVIDUAL,
            Set.of("viewer"),
            Set.of("enter"),
            100L,
            (end, answer) -> {
              if (end != DecisionEnd.SELECTED) throw new AssertionError(end);
              events.add(answer);
            });
    var question =
        new DialogueLine(
            0,
            new LineText("ask", "Enter?"),
            DialogueMode.INTERACTIVE,
            1,
            null,
            List.of(new LineText("enter", "Yes")));
    try (var track =
        new DialogueTrack(
            plan,
            List.of(question),
            () -> Locale.ENGLISH,
            (locale, id) -> null,
            prompt -> {
              if (!prompt.answer("enter")) throw new AssertionError("Answer rejected");
              return () -> events.add("closed");
            },
            result -> {
              if (result.getKind() != ReplyKind.ANSWER
                  || !vote.vote("viewer", result.getAnswer(), 1L)) throw new AssertionError(result);
            })) {
      track.frame(0, 0L, null);
      track.waiting(1L);
    }
    vote.cancel();
    if (!events.equals(List.of("closed", "enter"))) throw new AssertionError(events);
  }

  public static void main(String[] args) {
    var loaded = new SceneStore(Path.of("../cinematics/scenes")).load("market");
    if (loaded.getProblem() != null) throw new AssertionError(loaded.getProblem());
    var market = loaded.getDocument();
    verifyDecision(market.getPlan());
    var files = new CinematicFiles(Path.of("../cinematics"));
    for (String id : new String[] {"pan", "layers", "reprise", "storm", "market"}) {
      CompiledCinematic plan = id.equals("market") ? market.getPlan() : files.load(id);
      Pose end = plan.sample(plan.getDuration());
      var view = new Consumer();
      var arrivals = new ArrayList<Integer>();
      var markers = new ArrayList<String>();
      var media = new ArrayList<String>();
      try (var playback =
          new Playback(plan, Vec.ZERO, view, arrival -> arrivals.add(arrival.getPoint()))) {
        playback.setOnEvent(
            (name, arrival) -> {
              if (arrivals.getLast() != arrival.getPoint()) throw new AssertionError(name);
              markers.add(name);
            });
        playback.bindAudio(
            scene -> {
              media.add("audio");
              return null;
            });
        playback.bindVisuals(
            scene -> {
              media.add("visuals");
              return null;
            });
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
      if (media.size() != 2 || !media.containsAll(List.of("audio", "visuals")))
        throw new AssertionError(media);
      if (id.equals("market")
          && (!markers.equals(List.of("demo:market", "demo:farewell"))
              || !arrivals.equals(List.of(0, 1, 2, 3))))
        throw new AssertionError(markers + " " + arrivals);
      if (view.closes != 1) throw new AssertionError("Unexpected cleanup count for " + id);
    }
  }
}
