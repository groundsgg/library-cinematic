import gg.grounds.cinematic.actor.ActorBinding;
import gg.grounds.cinematic.actor.ActorSource;
import gg.grounds.cinematic.actor.ClipPose;
import gg.grounds.cinematic.actor.RootPose;
import gg.grounds.cinematic.asset.CinematicFiles;
import gg.grounds.cinematic.asset.SceneDocument;
import gg.grounds.cinematic.asset.SceneStore;
import gg.grounds.cinematic.core.Pose;
import gg.grounds.cinematic.dialogue.DialogueTrack;
import gg.grounds.cinematic.dialogue.LineText;
import gg.grounds.cinematic.dialogue.ReplyKind;
import gg.grounds.cinematic.minestom.playback.CameraView;
import gg.grounds.cinematic.minestom.playback.Playback;
import gg.grounds.cinematic.minestom.playback.Result;
import gg.grounds.cinematic.scene.CompiledCinematic;
import gg.grounds.cinematic.story.DecisionEnd;
import gg.grounds.cinematic.story.DecisionRound;
import gg.grounds.cinematic.template.SceneActor;
import gg.grounds.cinematic.template.TemplateBindings;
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

  private static void bindGuard(Playback playback) {
    playback.bindActors(
        actor ->
            new ActorBinding() {
              public java.util.Map<String, Double> getClips() {
                return java.util.Map.of("wave", 2.0);
              }

              public gg.grounds.cinematic.core.Vec3 anchor(String name, RootPose pose) {
                return null;
              }

              public boolean speaking(double seconds) {
                return false;
              }

              public void render(RootPose root, ClipPose clip, Pose head) {}

              public void close() {}
            });
  }

  private static void verifyDecision(SceneDocument document, String choice) {
    var events = new ArrayList<String>();
    var view = new Consumer();
    var chapter = document.getChapters().get(document.getId());
    try (var playback = new Playback(document.getPlan(), Vec.ZERO, view)) {
      bindGuard(playback);
      playback.bindStory(document.getGraph());
      var vote =
          new DecisionRound(
              chapter.getRule(),
              Set.of("viewer"),
              chapter.getBranches().keySet(),
              Long.MAX_VALUE,
              (end, answer) -> {
                if (end != DecisionEnd.SELECTED || !playback.choose(answer))
                  throw new AssertionError(end);
                events.add(answer);
              });
      playback.bindDialogue(
          new DialogueTrack(
              document.getPlan(),
              chapter.getDialogue(),
              () -> Locale.ENGLISH,
              (locale, id) -> null,
              prompt -> {
                if (!prompt.answer(choice)) throw new AssertionError("Answer rejected");
                return () -> events.add("closed");
              },
              result -> {
                if (result.getKind() != ReplyKind.ANSWER
                    || !vote.vote("viewer", result.getAnswer(), 8_000_000_001L))
                  throw new AssertionError(result);
              }));
      playback.start(0);
      playback.tick(8_000_000_000L);
      playback.tick(8_000_000_001L);
      playback.tick(10_000_000_000L);
      if (!choice.equals(playback.getCurrentScene()))
        throw new AssertionError(playback.getCurrentScene());
      playback.tick(20_000_000_000L);
      if (playback.getResult() != Result.COMPLETED) throw new AssertionError(playback.getResult());
      vote.cancel();
    }
    if (view.closes != 1 || !events.equals(List.of("closed", choice)))
      throw new AssertionError(events);
  }

  public static void main(String[] args) {
    var loaded = new SceneStore(Path.of("../cinematics/scenes")).load("market");
    if (loaded.getProblem() != null) throw new AssertionError(loaded.getProblem());
    var market = loaded.getDocument();
    var pivot = market.getTemplate().getOrigin();
    var bindings =
        new TemplateBindings()
            .actor("host", new SceneActor(ActorSource.MODEL, "smith"))
            .text("question", new LineText("smith", "Where next?"))
            .position("door", pivot);
    var placed = market.instantiate(pivot, 90.0, bindings);
    if (!placed.getChapters().keySet().equals(market.getChapters().keySet()))
      throw new AssertionError();
    verifyDecision(market, "gate");
    verifyDecision(market, "square");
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
          bindGuard(playback);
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
